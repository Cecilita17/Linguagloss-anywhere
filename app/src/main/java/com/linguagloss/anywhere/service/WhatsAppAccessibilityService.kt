package com.linguagloss.anywhere.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ExtractionResult
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.MessageExtractor
import com.linguagloss.anywhere.core.OverlayTheme
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.core.TranslationPipeline
import com.linguagloss.anywhere.core.ScrollGate
import com.linguagloss.anywhere.core.StabilityDetector
import com.linguagloss.anywhere.core.TranslationCoordinator
import com.linguagloss.anywhere.core.UserSettings
import com.linguagloss.anywhere.data.ServiceStatus
import com.linguagloss.anywhere.data.SessionCache
import com.linguagloss.anywhere.linguaApp
import com.linguagloss.anywhere.overlay.BubbleColorSampler
import com.linguagloss.anywhere.overlay.BubbleTheme
import com.linguagloss.anywhere.overlay.BuiltOverlay
import com.linguagloss.anywhere.overlay.ButtonState
import com.linguagloss.anywhere.overlay.ControlsOverlay
import com.linguagloss.anywhere.overlay.MenuState
import com.linguagloss.anywhere.overlay.OverlayBuilder
import com.linguagloss.anywhere.overlay.TranslationOverlay
import com.linguagloss.anywhere.sim.SimulatedChatActivity
import com.linguagloss.anywhere.translation.MlKitLanguageDetector
import com.linguagloss.anywhere.translation.MlKitTranslator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Servicio de accesibilidad que dibuja traducciones sobre las burbujas de WhatsApp.
 *
 *  - Solo lee nodos de com.whatsapp (y de la conversación simulada en modo de prueba).
 *  - Sin escaneo continuo: reacciona a eventos con debounce y throttle.
 *  - No realiza acciones (clics, escritura, gestos) ni modifica WhatsApp.
 *  - No escribe logs ni persiste mensajes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WhatsAppAccessibilityService : AccessibilityService() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private val worker = Dispatchers.Default.limitedParallelism(1)

    private lateinit var engine: MlKitTranslator
    private lateinit var languageDetector: MlKitLanguageDetector
    private lateinit var sampler: BubbleColorSampler
    private lateinit var coordinator: TranslationCoordinator
    private lateinit var overlay: TranslationOverlay
    private lateinit var controls: ControlsOverlay
    private lateinit var builder: OverlayBuilder
    private val flattener = NodeFlattener()
    private val scrollGate = ScrollGate(SCROLL_SETTLE_MS)
    private val detector = StabilityDetector()

    private var settings = UserSettings()
    private var settingsLoaded = false
    private var modelReady: Boolean? = null          // null = comprobando

    private var foreground = false                   // WhatsApp (o chat simulado) al frente
    private var inConversation = false
    private var hiddenForScroll = true               // exige posiciones estables antes de mostrar
    private var settleAttempts = 0
    private var lastResult: ExtractionResult? = null
    private var hasMore = false                      // hay contenido recortado → botón "≡"
    private var readerOpen = false
    private var lastSnapshotAt = 0L
    private var epoch = 0                            // se incrementa al invalidar posiciones (scroll/conversación)
    private var sampledColors: Map<Side, Int> = emptyMap()
    private var attemptedSides: Set<Side> = emptySet()

    private var fgJob: Job? = null
    private var snapshotJob: Job? = null
    private var renderJob: Job? = null
    private var renderDebounce: Job? = null

    // ------------------------------------------------------------------ ciclo de vida

    override fun onServiceConnected() {
        super.onServiceConnected()
        engine = MlKitTranslator(linguaApp.modelManager)
        languageDetector = MlKitLanguageDetector()
        sampler = BubbleColorSampler(this)
        val pipeline = TranslationPipeline(engine, languageDetector) { missing ->
            ServiceStatus.reportMissing(missing)
        }
        coordinator = TranslationCoordinator(
            scope = CoroutineScope(job + Dispatchers.Default),
            translator = pipeline,
            cache = SessionCache.cache,
            maxConcurrent = 2,
            onResult = { scheduleRender() },
        )
        builder = OverlayBuilder(this)
        overlay = TranslationOverlay(this)
        controls = ControlsOverlay(this, controlCallbacks)
        ServiceStatus.setConnected(true)

        scope.launch {
            linguaApp.settingsRepository.settings.collect { onSettings(it) }
        }
        scope.launch {
            // Cuando el usuario descarga los modelos que faltaban, se reintenta sin tocar WhatsApp.
            var hadMissing = false
            ServiceStatus.missingModels.collect { missing ->
                if (missing.isEmpty() && hadMissing && foreground) { coordinator.cancelPending(); scheduleSnapshot(0) }
                hadMissing = missing.isNotEmpty()
                if (foreground) updateControls()
            }
        }
        setFullEvents(false)
        scheduleForegroundCheck()
    }

    override fun onInterrupt() {
        hideEverything()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        ServiceStatus.setConnected(false)
        job.cancel()
        if (this::overlay.isInitialized) overlay.detach()
        if (this::controls.isInitialized) controls.hide()
        if (this::coordinator.isInitialized) coordinator.shutdown()   // borra la caché de traducciones
        if (this::engine.isInitialized) engine.close()
        if (this::languageDetector.isInitialized) languageDetector.close()
        SessionCache.cache.clear()
        lastResult = null
        hasMore = false
        readerOpen = false
        sampledColors = emptyMap()
        foreground = false
    }

    // ------------------------------------------------------------------ ajustes

    private fun onSettings(new: UserSettings) {
        val old = settings
        settings = new
        val first = !settingsLoaded
        settingsLoaded = true

        val langChanged = first || old.target != new.target || old.source != new.source || old.autoDetect != new.autoDetect
        if (langChanged) {
            coordinator.cancelPending()          // lo pendiente del idioma anterior ya no sirve
            modelReady = null
            refreshModelState(new)
        }
        if (first || old.testMode != new.testMode || old.enabled != new.enabled) scheduleForegroundCheck()
        if (!new.enabled) {
            coordinator.cancelPending()
            hideEverything()
            return
        }
        if (foreground) {
            updateControls()
            if (!new.showTranslated) overlay.clear() else scheduleSnapshot(0)
        }
    }

    private fun refreshModelState(s: UserSettings) {
        val source = s.source; val target = s.target; val auto = s.autoDetect
        scope.launch {
            // En automático solo el idioma destino es imprescindible; los de origen se avisan al detectarlos.
            val needed = if (auto) listOf(target) else listOf(source, target)
            val ready = try {
                val have = linguaApp.modelManager.downloadedLanguages(); needed.all { it in have }
            } catch (e: Exception) { false }
            if (settings.source == source && settings.target == target && settings.autoDetect == auto) {
                modelReady = ready
                updateControls()
                if (ready) scheduleSnapshot(0)
            }
        }
    }

    // ------------------------------------------------------------------ eventos

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !settingsLoaded) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                    foreground && isTarget(event.packageName?.toString()) && isActivityWindow(event.className?.toString())
                ) onConversationMayHaveChanged()
                scheduleForegroundCheck()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ->
                if (foreground && isTarget(event.packageName?.toString())) scheduleSnapshot(CONTENT_DEBOUNCE_MS)
            AccessibilityEvent.TYPE_VIEW_SCROLLED ->
                if (foreground && isTarget(event.packageName?.toString())) onScrolled()
        }
    }

    private fun isTarget(pkg: String?): Boolean = when {
        pkg == null -> false
        pkg == WHATSAPP -> true
        // Modo de prueba: solo la pantalla de conversación simulada (mensajes ficticios).
        settings.testMode && pkg == packageName -> ServiceStatus.simChatVisible
        else -> false
    }

    private fun isActivityWindow(className: String?): Boolean =
        className != null && (className.startsWith("$WHATSAPP.") || className == SimulatedChatActivity::class.java.name)

    /** Cambios de eventos: más ligeros mientras WhatsApp no está en primer plano. */
    private fun setFullEvents(full: Boolean) {
        val info = serviceInfo ?: return
        val mask = if (full) FULL_EVENTS else IDLE_EVENTS
        if (info.eventTypes != mask) {
            info.eventTypes = mask
            serviceInfo = info
        }
    }

    // ------------------------------------------------------------------ primer plano

    private fun scheduleForegroundCheck() {
        fgJob?.cancel()
        fgJob = scope.launch {
            delay(FOREGROUND_DEBOUNCE_MS)
            evaluateForeground()
        }
    }

    private fun evaluateForeground() {
        val target = isTarget(foregroundPackage()) && settings.enabled
        if (target == foreground) return
        foreground = target
        if (target) {
            setFullEvents(true)
            resetConversationState()
            scheduleSnapshot(INITIAL_DELAY_MS)
        } else {
            setFullEvents(false)
            hideEverything()                      // salir de WhatsApp: quitar todo de inmediato
        }
    }

    /** Solo se lee el nombre de paquete de la ventana de aplicación activa. */
    private fun foregroundPackage(): String? {
        val list = try { windows } catch (e: Exception) { null }
        var best: AccessibilityWindowInfo? = null
        if (!list.isNullOrEmpty()) {
            for (w in list) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                if (w.isActive) { best = w; break }
                if (best == null || w.layer > best.layer) best = w
            }
        }
        val pkg = if (best != null) {
            val r = best.root
            val p = r?.packageName?.toString()
            recycleCompat(r)
            p
        } else {
            val r = rootInActiveWindow
            val p = r?.packageName?.toString()
            recycleCompat(r)
            p
        }
        list?.forEach { recycleCompat(it) }
        return pkg
    }

    // ------------------------------------------------------------------ conversación / scroll

    private fun resetConversationState() {
        coordinator.cancelPending()
        renderJob?.cancel(); renderDebounce?.cancel(); snapshotJob?.cancel()
        lastResult = null
        hasMore = false
        detector.reset()
        hiddenForScroll = true
        settleAttempts = 0
        epoch++
        attemptedSides = emptySet()       // el color de las burbujas se vuelve a leer en cada conversación
        overlay.clear()
    }

    private fun onConversationMayHaveChanged() {
        resetConversationState()
        scheduleSnapshot(INITIAL_DELAY_MS)
    }

    private fun onScrolled() {
        scrollGate.onScroll(SystemClock.uptimeMillis())
        if (!hiddenForScroll) {
            // Con desplazamiento las posiciones dejan de ser válidas: se oculta al instante.
            hiddenForScroll = true
            lastResult = null
            epoch++
            renderJob?.cancel()
            overlay.clear()
            detector.reset()
            settleAttempts = 0
        }
        scheduleSnapshot(SCROLL_SETTLE_MS)
    }

    // ------------------------------------------------------------------ instantánea

    private fun scheduleSnapshot(delayMs: Long) {
        if (!foreground || !settings.enabled) return
        val sinceLast = SystemClock.uptimeMillis() - lastSnapshotAt
        val wait = maxOf(delayMs, MIN_SNAPSHOT_INTERVAL_MS - sinceLast, 0L)   // throttle: cuida la batería
        snapshotJob?.cancel()
        snapshotJob = scope.launch {
            if (wait > 0) delay(wait)
            runSnapshot()
        }
    }

    private suspend fun runSnapshot() {
        if (!foreground || !settings.enabled) return
        lastSnapshotAt = SystemClock.uptimeMillis()
        val screen = screenBox()
        val density = resources.displayMetrics.density
        val sNow = settings

        val result: ExtractionResult? = withContext(worker) {
            val root = rootInActiveWindow ?: return@withContext null
            try {
                val pkg = root.packageName?.toString()
                val allowed = pkg == WHATSAPP || (sNow.testMode && pkg == packageName && ServiceStatus.simChatVisible)
                if (!allowed) return@withContext null
                MessageExtractor(screen, density).extract(flattener.flatten(root))
            } finally {
                recycleCompat(root)
            }
        }

        if (!foreground) return
        if (result == null) { overlay.clear(); lastResult = null; return }
        ServiceStatus.setDiagnostics(result.stats)

        if (!result.isConversation) {
            inConversation = false
            lastResult = null
            overlay.clear()
            controls.hide()
            return
        }
        inConversation = true
        updateControls()

        val stable = detector.update(StabilityDetector.signature(result.messages))
        if (hiddenForScroll && !stable && settleAttempts < MAX_SETTLE_ATTEMPTS) {
            settleAttempts++
            scheduleSnapshot(SETTLE_RETRY_MS)       // esperar a que las posiciones dejen de moverse
            return
        }
        // Color real de las burbujas (una captura puntual con el overlay oculto; se descarta al instante).
        val newSides = result.messages.map { it.side }.toSet() - attemptedSides
        if (newSides.isNotEmpty() && sampler.isSupported && !controls.isPanelOpen) {
            val startEpoch = epoch
            overlay.clear()
            delay(SAMPLE_PREDELAY_MS)
            val got = sampler.sample(result.messages, screen, density)
            if (!foreground || startEpoch != epoch) return       // se desplazó mientras tanto: otra instantánea vendrá
            attemptedSides = attemptedSides + newSides
            if (got.isNotEmpty()) sampledColors = sampledColors + got
        }
        hiddenForScroll = false
        lastResult = result

        ensureTranslations()
        render()
    }

    /** Solicita lo que falte de los mensajes visibles (la capa en español solo si se muestra o está el lector abierto). */
    private fun ensureTranslations() {
        val r = lastResult ?: return
        val s = settings
        if ((s.showTranslated || readerOpen) && modelReady != false) {
            coordinator.submit(r.messages.map { it.text }, s.sourceSpec, s.target, wantSpanish = s.showSpanish || readerOpen)
        }
    }

    // ------------------------------------------------------------------ dibujo

    private fun scheduleRender() {
        scope.launch {
            renderDebounce?.cancel()
            renderDebounce = launch { delay(RENDER_DEBOUNCE_MS); render() }
        }
    }

    private fun render() {
        val r = lastResult
        val s = settings
        if (r == null || !foreground || !s.enabled || !r.isConversation || modelReady == false || hiddenForScroll) {
            overlay.clear(); return
        }
        if (!s.showTranslated && !readerOpen) { overlay.clear(); return }

        val theme = BubbleTheme(sampledColors, isDark())
        val spec = s.sourceSpec
        renderJob?.cancel()
        renderJob = scope.launch {
            val translationOf = { text: String -> coordinator.lookup(text, spec, s.target) }
            val built: BuiltOverlay? = if (s.showTranslated) withContext(worker) { builder.build(r, s, theme, translationOf) } else null
            val entries = if (readerOpen) withContext(worker) { builder.readerEntries(r, s, translationOf) } else null
            // Descarta resultados viejos: si cambió la instantánea o se está desplazando, no se pinta.
            if (r !== lastResult || hiddenForScroll || !foreground) return@launch
            if (built != null) {
                hasMore = built.hasMore
                overlay.show(built.items, r.region)
            } else overlay.clear()
            if (entries != null && readerOpen) controls.showReader(entries, theme, s.fontScale)
            updateControls()
        }
    }

    private fun isDark(): Boolean = when (settings.overlayTheme) {
        OverlayTheme.DARK -> true
        OverlayTheme.LIGHT -> false
        OverlayTheme.AUTO ->
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    // ------------------------------------------------------------------ controles

    private fun updateControls() {
        val s = settings
        if (!foreground || !s.enabled || !inConversation) { controls.hide(); return }
        val state = when {
            modelReady == false || ServiceStatus.missingModels.value.isNotEmpty() -> ButtonState.MODEL_MISSING
            s.showTranslated -> ButtonState.ON
            else -> ButtonState.OFF
        }
        controls.show(label = s.target.buttonCode, state = state, hasMore = hasMore, x = s.buttonX, y = s.buttonY)
    }

    private val controlCallbacks = object : ControlsOverlay.Callbacks {
        override fun onToggle() = update { it.copy(showTranslated = !it.showTranslated) }
        override fun onMoved(x: Int, y: Int) = update { it.copy(buttonX = x, buttonY = y) }
        override fun onLanguageSelected(lang: Lang) = update { it.copy(target = lang, showTranslated = true) }
        override fun onTogglePronunciation() = update { it.copy(showPronunciation = !it.showPronunciation) }
        override fun onToggleSpanish() = update { it.copy(showSpanish = !it.showSpanish) }
        override fun onViewOriginal() = update { it.copy(showTranslated = !it.showTranslated) }
        override fun onDisable() = update { it.copy(enabled = false) }
        override fun onReaderOpened() {
            readerOpen = true
            ensureTranslations()           // pide también la capa en español
            render()
            scheduleSnapshot(0)
        }
        override fun onReaderClosed() { readerOpen = false; render() }
        override fun menuState() = MenuState(
            target = settings.target,
            translating = settings.showTranslated,
            pronunciationAvailable = settings.target.hasPronunciation,
            pronunciationOn = settings.showPronunciation,
            spanishOn = settings.showSpanish,
        )
        override fun isDark(): Boolean = this@WhatsAppAccessibilityService.isDark()

        private fun update(block: (UserSettings) -> UserSettings) {
            scope.launch { linguaApp.settingsRepository.update(block) }
        }
    }

    private fun hideEverything() {
        inConversation = false
        lastResult = null
        hasMore = false
        readerOpen = false
        epoch++
        hiddenForScroll = true
        snapshotJob?.cancel(); renderJob?.cancel(); renderDebounce?.cancel()
        if (this::overlay.isInitialized) overlay.detach()
        if (this::controls.isInitialized) controls.hide()
    }

    @Suppress("DEPRECATION")
    private fun screenBox(): Box {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Box(0, 0, b.width(), b.height())
        } else {
            val m = android.util.DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(m)
            Box(0, 0, m.widthPixels, m.heightPixels)
        }
    }

    private companion object {
        const val WHATSAPP = "com.whatsapp"
        const val IDLE_EVENTS = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOWS_CHANGED
        const val FULL_EVENTS = IDLE_EVENTS or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
            AccessibilityEvent.TYPE_VIEW_SCROLLED

        const val FOREGROUND_DEBOUNCE_MS = 60L
        const val CONTENT_DEBOUNCE_MS = 120L
        const val SCROLL_SETTLE_MS = 150L
        const val SETTLE_RETRY_MS = 90L
        const val MAX_SETTLE_ATTEMPTS = 8
        const val INITIAL_DELAY_MS = 100L
        const val MIN_SNAPSHOT_INTERVAL_MS = 200L
        const val RENDER_DEBOUNCE_MS = 40L
        const val SAMPLE_PREDELAY_MS = 70L
    }
}
