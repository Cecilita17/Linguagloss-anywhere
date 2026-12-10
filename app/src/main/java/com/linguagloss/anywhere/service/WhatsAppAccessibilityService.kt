package com.linguagloss.anywhere.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.linguagloss.anywhere.core.AsyncMemo
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatAdapters
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatAppAdapter
import com.linguagloss.anywhere.core.ConversationChange
import com.linguagloss.anywhere.core.ExtractionResult
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.PinyinConverter
import com.linguagloss.anywhere.core.TouchPolicy
import com.linguagloss.anywhere.core.WordContext
import com.linguagloss.anywhere.core.WordLookup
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
import com.linguagloss.anywhere.overlay.GlossSource
import com.linguagloss.anywhere.overlay.TranslationOverlay
import com.linguagloss.anywhere.overlay.UnitSource
import com.linguagloss.anywhere.overlay.WordHit
import com.linguagloss.anywhere.overlay.WordPopup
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
 * Servicio de accesibilidad que dibuja traducciones sobre las burbujas de WhatsApp y WeChat.
 * (El nombre de la clase se conserva para que la actualización no desactive el servicio.)
 *
 *  - Solo lee nodos de com.whatsapp y com.tencent.mm, si están activadas en Ajustes (y de la
 *    conversación simulada en modo de prueba). Cada app tiene su adaptador de extracción.
 *  - Modo diccionario: la capa solo acepta toques sobre las palabras visibles (Android 14+).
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
    private lateinit var popup: WordPopup
    private lateinit var unitSource: UnitSource
    private lateinit var glossMemo: AsyncMemo<GlossKey, String>
    @Volatile private var wordLookup: WordLookup? = null
    private var lookupJob: Job? = null
    private var lexiconJob: Job? = null
    private val flattener = NodeFlattener()
    private val scrollGate = ScrollGate(SCROLL_SETTLE_MS)
    private val detector = StabilityDetector()

    private var settings = UserSettings()
    private var settingsLoaded = false
    private var modelReady: Boolean? = null          // null = comprobando

    private var foreground = false                   // WhatsApp/WeChat (o chat simulado) al frente
    private var currentApp: ChatApp? = null          // app al frente (null = chat simulado)
    private var activityClass: String? = null        // actividad actual de la app (solo el nombre de clase)
    private var lastTexts: Set<String> = emptySet()  // solo en RAM, para detectar cambio de conversación
    private var lastScrollAt = 0L
    private var hits: List<WordHit> = emptyList()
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
        glossMemo = AsyncMemo(
            scope = CoroutineScope(job + Dispatchers.Default),
            compute = { k -> wordLookupNow().brief(k.word, k.lang, WordContext(k.sentence, k.pinyin)) },
            maxConcurrent = 2,
            onResult = { scheduleRender() },
        )
        unitSource = UnitSource({ linguaApp.lexicon.tools }, GlossSource { word, lang, sentence, pinyin ->
            val key = GlossKey(word, lang, sentence, pinyin)
            glossMemo.get(key) ?: run { if (!glossMemo.isKnown(key)) glossMemo.request(listOf(key)); null }
        })
        builder = OverlayBuilder(this, unitSource)
        overlay = TranslationOverlay(this)
        overlay.onWordTap = { onWordTapped(it, fromReader = false) }
        controls = ControlsOverlay(this, controlCallbacks)
        popup = WordPopup(this)
        popup.onDismiss = { overlay.select(null) }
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
        if (this::popup.isInitialized) popup.dismiss()
        if (this::glossMemo.isInitialized) glossMemo.clear()
        wordLookup?.clear(); wordLookup = null
        linguaApp.lexicon.release()
        if (this::coordinator.isInitialized) coordinator.shutdown()   // borra la caché de traducciones
        if (this::engine.isInitialized) engine.close()
        if (this::languageDetector.isInitialized) languageDetector.close()
        SessionCache.cache.clear()
        lastResult = null
        lastTexts = emptySet()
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
            glossMemo.clear()
            if (this::popup.isInitialized) popup.dismiss()
            modelReady = null
            refreshModelState(new)
            updateLexicon(new.target == Lang.CHINESE)
        }
        if (old.dictionaryMode != new.dictionaryMode && !new.dictionaryMode) popup.dismiss()
        if (first || old.testMode != new.testMode || old.enabled != new.enabled ||
            old.whatsappEnabled != new.whatsappEnabled || old.wechatEnabled != new.wechatEnabled
        ) scheduleForegroundCheck()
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

    /**
     * Carga los diccionarios chinos (en segundo plano) si se necesitan, o los libera.
     * Se necesitan si se aprende chino o si hay mensajes con caracteres chinos en pantalla.
     */
    private fun updateLexicon(needed: Boolean) {
        val lex = linguaApp.lexicon
        if (!needed) {
            if (lex.isLoaded && settings.target != Lang.CHINESE) {
                lexiconJob?.cancel(); lex.release(); wordLookup = null; glossMemo.clear()
            }
            return
        }
        if (lex.isLoaded || lexiconJob?.isActive == true) return
        lexiconJob = scope.launch {
            val changed = withContext(Dispatchers.IO) { runCatching { lex.ensureChinese() }.getOrDefault(false) }
            if (changed) { wordLookup = null; glossMemo.clear(); render() }
        }
    }

    /** Consulta de palabras con los recursos cargados en este momento. */
    private fun wordLookupNow(): WordLookup {
        val res = linguaApp.lexicon.chinese
        val cur = wordLookup
        if (cur != null && cur.resources === res) return cur
        return WordLookup(engine, res).also { wordLookup = it }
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
                val pkg = event.packageName?.toString()
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isActivityWindow(pkg, event.className?.toString())) {
                    activityClass = event.className?.toString()      // solo el nombre de la pantalla, nunca su contenido
                    if (foreground && isTarget(pkg)) onConversationMayHaveChanged()
                }
                scheduleForegroundCheck()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ->
                if (foreground && isTarget(event.packageName?.toString())) scheduleSnapshot(CONTENT_DEBOUNCE_MS)
            AccessibilityEvent.TYPE_VIEW_SCROLLED ->
                if (foreground && isTarget(event.packageName?.toString())) onScrolled()
        }
    }

    private fun isTarget(pkg: String?): Boolean {
        if (pkg == null) return false
        ChatApp.fromPackage(pkg)?.let { return settings.isAppEnabled(it) }
        // Modo de prueba: solo la pantalla de conversación simulada (mensajes ficticios).
        return settings.testMode && pkg == packageName && ServiceStatus.simChatVisible
    }

    private fun isActivityWindow(pkg: String?, className: String?): Boolean {
        if (className == null) return false
        if (className == SimulatedChatActivity::class.java.name) return true
        val app = ChatApp.fromPackage(pkg) ?: return false
        return className.startsWith("${app.packageName}.") || className.startsWith("com.tencent.") && app == ChatApp.WECHAT
    }

    /** Adaptador para el paquete activo (la conversación simulada imita el estilo elegido). */
    private fun adapterFor(pkg: String?): ChatAppAdapter? =
        if (pkg == packageName) ChatAdapters.forApp(ServiceStatus.simStyle) else ChatAdapters.forPackage(pkg)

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
        val pkg = foregroundPackage()
        val target = isTarget(pkg) && settings.enabled
        val app = if (target) ChatApp.fromPackage(pkg) else null
        if (target && foreground && app != currentApp) {
            // Cambio directo de WhatsApp a WeChat (o al revés): limpiar y empezar de cero.
            hideEverything(); foreground = false
        }
        currentApp = app
        if (target == foreground) return
        foreground = target
        if (target) {
            setFullEvents(true)
            resetConversationState()
            scheduleSnapshot(INITIAL_DELAY_MS)
        } else {
            setFullEvents(false)
            hideEverything()                      // salir de la app: quitar todo de inmediato
            activityClass = null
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
        glossMemo.cancelPending()
        lookupJob?.cancel()
        popup.dismiss()
        renderJob?.cancel(); renderDebounce?.cancel(); snapshotJob?.cancel()
        lastResult = null
        lastTexts = emptySet()
        hits = emptyList()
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
        lastScrollAt = SystemClock.uptimeMillis()
        scrollGate.onScroll(lastScrollAt)
        if (!hiddenForScroll) {
            // Con desplazamiento las posiciones dejan de ser válidas: se oculta al instante
            // (y la región táctil del modo diccionario se vacía: el scroll nunca se bloquea).
            hiddenForScroll = true
            lastResult = null
            hits = emptyList()
            epoch++
            renderJob?.cancel()
            popup.dismiss()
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

        val nonChat = activityClass
        val result: ExtractionResult? = withContext(worker) {
            val root = rootInActiveWindow ?: return@withContext null
            try {
                val pkg = root.packageName?.toString()
                val allowed = ChatApp.fromPackage(pkg)?.let { sNow.isAppEnabled(it) }
                    ?: (sNow.testMode && pkg == packageName && ServiceStatus.simChatVisible)
                if (!allowed) return@withContext null
                val adapter = adapterFor(pkg) ?: return@withContext null
                // Pantallas que nunca son chats (Momentos de WeChat, perfil…): no se analizan.
                if (pkg != packageName && adapter.isNonChatScreen(nonChat)) {
                    return@withContext ExtractionResult.NONE.copy(stats = ExtractionResult.NONE.stats.copy(app = adapter.app.displayName))
                }
                val r = adapter.extract(flattener.flatten(root), screen, density)
                if (pkg == packageName) r.copy(stats = r.stats.copy(app = adapter.app.displayName + " (simulado)")) else r
            } finally {
                recycleCompat(root)
            }
        }

        if (!foreground) return
        if (result == null) { overlay.clear(); lastResult = null; hits = emptyList(); return }
        ServiceStatus.setDiagnostics(result.stats)

        // Otra conversación (sin desplazamiento y sin mensajes en común): cancelar lo pendiente.
        val texts = result.messages.mapTo(HashSet()) { it.text }
        val scrolledRecently = SystemClock.uptimeMillis() - lastScrollAt < 1500
        if (ConversationChange.changed(lastTexts, texts, scrolledRecently)) {
            coordinator.cancelPending(); glossMemo.cancelPending(); lookupJob?.cancel(); popup.dismiss()
        }
        if (texts.isNotEmpty()) lastTexts = texts
        if (settings.target != Lang.CHINESE && result.messages.any { PinyinConverter.containsHan(it.text) }) updateLexicon(true)

        if (!result.isConversation) {
            inConversation = false
            lastResult = null
            hits = emptyList()
            popup.dismiss()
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
            hits = emptyList(); overlay.clear(); return
        }
        if (!s.showTranslated && !readerOpen) { hits = emptyList(); overlay.clear(); return }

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
                hits = built.hits
            } else { overlay.clear(); hits = emptyList() }
            applyTouchRegions()
            if (entries != null && readerOpen) controls.showReader(entries, theme, s.fontScale, unitSource)
            updateControls()
        }
    }

    /**
     * Modo diccionario: la capa recibe toques SOLO sobre las palabras visibles, recortadas a la
     * lista de mensajes. Fuera de ellas (scroll, campo de escritura, llamadas, navegación) los
     * toques siguen llegando a la app. Mientras se desplaza o sin palabras: ninguna región.
     */
    private fun applyTouchRegions() {
        val s = settings
        val dictionary = s.dictionaryMode && TranslationOverlay.supportsTouchRegions && !controls.isReaderOpen
        val regions = TouchPolicy.regions(
            dictionaryMode = dictionary,
            overlayVisible = foreground && s.showTranslated && !hiddenForScroll,
            scrolling = !scrollGate.isStable(SystemClock.uptimeMillis()),
            words = hits.map { it.box },
            conversation = lastResult?.region,
            padPx = (2 * resources.displayMetrics.density).toInt(),
        )
        overlay.setTouchRegions(regions)
    }

    /** Toque en una palabra (capa o lector): resaltar, mostrar el panel y consultar el diccionario. */
    private fun onWordTapped(hit: WordHit, fromReader: Boolean) {
        val dark = isDark()
        if (!fromReader) overlay.select(hit.group)
        val reading = hit.pinyinNumeric
        val pinyinMarked = reading?.let { com.linguagloss.anywhere.core.WordPinyin.join(it.split(' ')) }
        popup.showLoading(hit.word, pinyinMarked, hit.box, dark)
        lookupJob?.cancel()
        lookupJob = scope.launch {
            val info = withContext(Dispatchers.Default) {
                runCatching { wordLookupNow().lookup(hit.word, hit.lang, WordContext(hit.sentence, reading, hit.spanishSentence)) }.getOrNull()
            } ?: return@launch
            if (popup.isShown && popup.word == hit.word) popup.showInfo(info, hit.box, dark)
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
        // Sin regiones táctiles (Android < 14) el modo diccionario funciona dentro del lector ampliado: el botón «≡» queda visible.
        val readerFallback = s.dictionaryMode && !TranslationOverlay.supportsTouchRegions
        controls.show(
            label = s.target.buttonCode, state = state, hasMore = hasMore || readerFallback,
            x = s.buttonX, y = s.buttonY, dictionary = s.dictionaryMode,
        )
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
        override fun onReaderClosed() { readerOpen = false; popup.dismiss(); render() }
        override fun onToggleDictionary() {
            val on = !settings.dictionaryMode
            update { it.copy(dictionaryMode = on, showTranslated = if (on) true else it.showTranslated) }
            // Sin regiones táctiles (Android < 14) se usa el lector ampliado para tocar palabras.
            if (on && !TranslationOverlay.supportsTouchRegions) onReaderOpened()
        }
        override fun onReaderWordTap(hit: WordHit) = onWordTapped(hit, fromReader = true)
        override fun menuState() = MenuState(
            target = settings.target,
            translating = settings.showTranslated,
            pronunciationAvailable = settings.target.hasPronunciation,
            pronunciationOn = settings.showPronunciation,
            spanishOn = settings.showSpanish,
            dictionaryMode = settings.dictionaryMode,
            appName = currentApp?.displayName ?: ServiceStatus.simStyle.displayName,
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
        hits = emptyList()
        lastTexts = emptySet()
        snapshotJob?.cancel(); renderJob?.cancel(); renderDebounce?.cancel(); lookupJob?.cancel()
        if (this::glossMemo.isInitialized) glossMemo.cancelPending()
        if (this::popup.isInitialized) popup.dismiss()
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

/** Clave de la glosa breve de una palabra en su frase (solo en RAM). */
data class GlossKey(val word: String, val lang: Lang, val sentence: String, val pinyin: String?)
