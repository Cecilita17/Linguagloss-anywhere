package com.linguagloss.anywhere.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.Choreographer
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.linguagloss.anywhere.core.AsyncMemo
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatAdapters
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatAppAdapter
import com.linguagloss.anywhere.core.ExtractionResult
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.Occlusions
import com.linguagloss.anywhere.core.PinyinConverter
import com.linguagloss.anywhere.core.TouchPolicy
import com.linguagloss.anywhere.core.WordContext
import com.linguagloss.anywhere.core.WordLookup
import com.linguagloss.anywhere.core.OverlayTheme
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.core.TranslationPipeline
import com.linguagloss.anywhere.core.ScrollGate
import com.linguagloss.anywhere.core.TranslationCoordinator
import com.linguagloss.anywhere.core.UserSettings
import com.linguagloss.anywhere.data.ServiceStatus
import com.linguagloss.anywhere.data.CacheAddress
import com.linguagloss.anywhere.data.cacheJson
import com.linguagloss.anywhere.data.cachedTranslation
import com.linguagloss.anywhere.data.record
import com.linguagloss.anywhere.data.wordInfo
import org.json.JSONObject
import com.linguagloss.anywhere.data.SessionCache
import com.linguagloss.anywhere.linguaApp
import com.linguagloss.anywhere.overlay.BubbleColorSampler
import com.linguagloss.anywhere.overlay.BubbleTheme
import com.linguagloss.anywhere.overlay.BuiltOverlay
import com.linguagloss.anywhere.overlay.ButtonState
import com.linguagloss.anywhere.overlay.ControlsOverlay
import com.linguagloss.anywhere.overlay.DrawItem
import com.linguagloss.anywhere.overlay.relative
import com.linguagloss.anywhere.overlay.offset
import com.linguagloss.anywhere.core.ViewportTracker
import com.linguagloss.anywhere.overlay.MenuState
import com.linguagloss.anywhere.overlay.OverlayBuilder
import com.linguagloss.anywhere.overlay.GlossSource
import com.linguagloss.anywhere.overlay.TranslationOverlay
import com.linguagloss.anywhere.overlay.UnitSource
import com.linguagloss.anywhere.overlay.WordHit
import com.linguagloss.anywhere.overlay.WordPopup
import com.linguagloss.anywhere.sim.SimulatedChatActivity
import com.linguagloss.anywhere.translation.MlKitLanguageDetector
import com.linguagloss.anywhere.translation.GroqOptions
import com.linguagloss.anywhere.translation.GroqBatch
import com.linguagloss.anywhere.translation.GroqReport
import com.linguagloss.anywhere.translation.GroqError
import com.linguagloss.anywhere.translation.selectTranslation
import com.linguagloss.anywhere.translation.GroqBatchCoordinator
import com.linguagloss.anywhere.translation.LocalTranslationProvider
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
 *  - Sin escaneo continuo: agrupa los eventos de accesibilidad por fotograma.
 *  - No realiza acciones (clics, escritura, gestos) ni modifica WhatsApp.
 *  - No escribe logs ni persiste mensajes.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WhatsAppAccessibilityService : AccessibilityService() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Main.immediate)
    private val worker = Dispatchers.Default.limitedParallelism(1)
    private val geometryWorker = Dispatchers.IO.limitedParallelism(1)
    private val viewport = ViewportTracker()
    private var motionSerial = 0L
    private var predictedDy = 0
    private var geometryAt = 0L
    private var geometryMotion = 0L
    private var localHits = 0L
    private var localVisible = emptySet<String>()
    private val localDiskMisses = android.util.LruCache<com.linguagloss.anywhere.core.TranslationCache.Key, Boolean>(800)
    private val localDiskPending = mutableSetOf<com.linguagloss.anywhere.core.TranslationCache.Key>()
    private var treeMs = 0L
    private var placementMs = 0L
    private var renderMs = 0L
    private var hiddenBlocks = 0L
    private var removedBlocks = 0L
    private var staleResults = 0L
    private var expiry: Job? = null
    private var needsVerification = false
    private var predictionValid = false
    private var retryingMissingRoot = false
    private var missingRootRetries = 0
    private var unreliableRetries = 0
    /** Bloques ocultados por incertidumbre: se vuelven a mostrar sin reconstruir tras la siguiente lectura verificada. */
    private var parkedItems = emptyList<DrawItem>()
    private var geometryVerified = false

    private lateinit var engine: LocalTranslationProvider
    private lateinit var languageDetector: MlKitLanguageDetector
    private lateinit var sampler: BubbleColorSampler
    private lateinit var coordinator: TranslationCoordinator
    private lateinit var groq: GroqBatchCoordinator
    private var groqOptions = GroqOptions()
    private val remoteActive get() = groqOptions.active(currentApp)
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

    private var settings = UserSettings()
    private var settingsLoaded = false
    @Volatile private var modelReady: Boolean? = null          // null = comprobando

    private var foreground = false                   // WhatsApp/WeChat (o chat simulado) al frente
    private var currentApp: ChatApp? = null          // app al frente (null = chat simulado)
    private var activityClass: String? = null        // actividad actual de la app (solo el nombre de clase)
    private var lastScrollAt = 0L
    private var fullReplacements = 0L
    private var drawnItems = emptyList<DrawItem>()
    private var hits: List<WordHit> = emptyList()
    private var inConversation = false
    private var lastResult: ExtractionResult? = null
    private var hasMore = false                      // hay contenido recortado → botón "≡"
    private var readerOpen = false
    private var epoch = 0                            // generación de la conversación, independiente del scroll
    private var sampledColors: Map<Side, Int> = emptyMap()
    private var attemptedSides: Set<Side> = emptySet()

    private var fgJob: Job? = null
    private var snapshotJob: Job? = null
    private var renderAgain = false
    private var renderJob: Job? = null
    private var renderDebounce: Job? = null

    // ------------------------------------------------------------------ ciclo de vida

    override fun onServiceConnected() {
        super.onServiceConnected()
        engine = LocalTranslationProvider(linguaApp.modelManager)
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
            onFailure = { scheduleRender() },
            canTranslate = { modelReady != false },
            save = { key, result ->
                val store = linguaApp.persistentTranslations
                val revision = store.revision
                withContext(Dispatchers.IO) {
                    store.write(CacheAddress("ml", listOf("ml-kit-1", key.source, key.target, key.text)),
                        result.cacheJson(original = key.text), revision)
                }
            },
        )
        groq = GroqBatchCoordinator(scope, { messages, source, target, options, app ->
            if (settings.enabled && isTarget(app.packageName) && foregroundPackage() == app.packageName) {
                linguaApp.groqProvider.translate(messages, source, target, options, app)
            } else GroqBatch(report = GroqReport(options.model, GroqError.DISABLED))
        }, ::scheduleRender, ::submitLocal, storage = linguaApp.persistentTranslations)
        glossMemo = AsyncMemo(
            scope = CoroutineScope(job + Dispatchers.Default),
            compute = { k ->
                val cache = linguaApp.persistentTranslations
                val revision = cache.revision
                val address = CacheAddress("gloss", listOf("dictionary-1", k.lang.code, k.word, k.sentence, k.pinyin.orEmpty()))
                val saved = withContext(Dispatchers.IO) { cache.read(address)?.optString("gloss") }
                saved ?: wordLookupNow().brief(k.word, k.lang, WordContext(k.sentence, k.pinyin))?.also {
                    withContext(Dispatchers.IO) { cache.write(address, JSONObject().put("gloss", it), revision) }
                }
            },
            maxConcurrent = 2,
            onResult = { scheduleRender() },
        )
        unitSource = UnitSource({ linguaApp.lexicon.tools }, GlossSource { word, lang, sentence, pinyin ->
            val key = GlossKey(word, lang, sentence, pinyin)
            glossMemo.get(key) ?: run { if (!glossMemo.isKnown(key)) glossMemo.request(listOf(key)); null }
        })
        builder = OverlayBuilder(this, unitSource)
        overlay = TranslationOverlay(this)
        overlay.onSizeChanged = ::scheduleSnapshot
        overlay.onWordTap = { onWordTapped(it, fromReader = false) }
        controls = ControlsOverlay(this, controlCallbacks)
        popup = WordPopup(this)
        popup.onDismiss = { overlay.select(null) }
        scope.launch {
            linguaApp.groqSettings.state.collect {
                if (groqOptions != it) {
                    if (groqOptions.credentialRevision != it.credentialRevision || !it.enabled) groq.clear()
                    else {
                        groq.cancelWork()
                        groq.resetFailures()
                    }
                    coordinator.cancelPending()
                    groqOptions = it
                    clearOverlay()
                    scheduleSnapshot()
                }
            }
        }
        scope.launch {
            var previous = ServiceStatus.cacheClear.value
            ServiceStatus.cacheClear.collect {
                if (it != previous) {
                    previous = it
                    coordinator.cancelPending()
                    SessionCache.cache.clear()
                    localDiskMisses.evictAll()
                    localDiskPending.clear()
                    groq.clear()
                    glossMemo.clear()
                    wordLookup?.clear()
                    linguaApp.lexicon.tools.clear()
                    builder.clear()
                    clearOverlay()
                    lastResult = null
                }
            }
        }
        scope.launch {
            val disk = linguaApp.persistentTranslations
            var wasEnabled = disk.enabled
            disk.policy.collect { policy ->
                if (policy.enabled != wasEnabled) {
                    wasEnabled = policy.enabled
                    localDiskMisses.evictAll()
                    if (policy.enabled) {
                        groq.persistCurrentTranslations()
                        val revision = disk.revision
                        val entries = SessionCache.cache.snapshot()
                        launch(Dispatchers.IO) {
                            for ((key, value) in entries) {
                                disk.write(CacheAddress("ml", listOf("ml-kit-1", key.source, key.target, key.text)),
                                    value.cacheJson(original = key.text), revision)
                            }
                        }
                    }
                    groq.cancelWork()
                    scheduleSnapshot()
                }
            }
        }
        ServiceStatus.setConnected(true)

        scope.launch {
            linguaApp.settingsRepository.settings.collect { onSettings(it) }
        }
        scope.launch {
            // Cuando el usuario descarga los modelos que faltaban, se reintenta sin tocar WhatsApp.
            var hadMissing = false
            ServiceStatus.missingModels.collect { missing ->
                if (missing.isEmpty() && hadMissing && foreground) { coordinator.cancelPending(); scheduleSnapshot() }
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
        drawnItems = emptyList()
        if (this::overlay.isInitialized) overlay.detach()
        if (this::controls.isInitialized) controls.hide()
        if (this::popup.isInitialized) popup.dismiss()
        if (this::glossMemo.isInitialized) glossMemo.clear()
        wordLookup?.clear(); wordLookup = null
        linguaApp.lexicon.release()
        if (this::groq.isInitialized) groq.clear()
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
            groq.reset()
            clearOverlay()
            coordinator.cancelPending()          // lo pendiente del idioma anterior ya no sirve
            glossMemo.clear()
            if (this::popup.isInitialized) popup.dismiss()
            modelReady = null
            ServiceStatus.clearMissing()
            refreshModelState(new)
            updateLexicon(new.target == Lang.CHINESE)
        }
        if (old.dictionaryMode != new.dictionaryMode && !new.dictionaryMode) popup.dismiss()
        if (first || old.testMode != new.testMode || old.enabled != new.enabled ||
            old.whatsappEnabled != new.whatsappEnabled || old.wechatEnabled != new.wechatEnabled
        ) scheduleForegroundCheck()
        if (old.showTranslated && !new.showTranslated && !readerOpen) groq.reset()
        if (!new.enabled) {
            coordinator.cancelPending()
            hideEverything()
            return
        }
        if (foreground) {
            updateControls()
            if (!new.showTranslated) clearOverlay() else {
                scheduleSnapshot()
                scheduleRender()
            }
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
                if (ready) scheduleSnapshot()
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
                    if (foreground && isTarget(pkg)) scheduleSnapshot()
                }
                scheduleForegroundCheck()
                if (foreground && pkg != packageName) {
                    expireGeometry()
                    scheduleSnapshot()
                }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ->
                // Los cambios de contenido (hora, «en línea», reacciones, la fecha flotante) no mueven las
                // burbujas: no se oculta nada, solo se vuelve a leer. Si algo se movió, la lectura lo corrige.
                if (foreground && isTarget(event.packageName?.toString())) scheduleSnapshot()
            AccessibilityEvent.TYPE_VIEW_SCROLLED ->
                if (foreground && isTarget(event.packageName?.toString())) onScrolled(event)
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
        if (info.eventTypes != mask || info.notificationTimeout != 0L) {
            info.notificationTimeout = 0
            info.eventTypes = mask
            serviceInfo = info
        }
    }

    // ------------------------------------------------------------------ primer plano

    private fun scheduleForegroundCheck() {
        if (fgJob?.isActive == true) return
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
            scheduleSnapshot()
        } else {
            setFullEvents(false)
            hideEverything()                      // salir de la app: quitar todo de inmediato
            activityClass = null
        }
    }

    private fun applicationWindow(list: List<AccessibilityWindowInfo>): AccessibilityWindowInfo? {
        var best: AccessibilityWindowInfo? = null
        for (window in list) {
            if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (window.isActive) return window
            if (best == null || window.layer > best.layer) best = window
        }
        return best
    }

    /** Solo se lee el nombre de paquete de la ventana de aplicación activa. */
    private fun foregroundPackage(): String? {
        val list = runCatching { windows }.getOrNull().orEmpty()
        val window = applicationWindow(list)
        val root = if (window == null) rootInActiveWindow else window.root
        return try {
            root?.packageName?.toString()
        } finally {
            recycleCompat(root)
            list.forEach { recycleCompat(it) }
        }
    }

    // ------------------------------------------------------------------ conversación / scroll

    private fun resetConversationState() {
        groq.reset()
        viewport.clear()
        coordinator.cancelPending()
        glossMemo.cancelPending()
        lookupJob?.cancel()
        popup.dismiss()
        renderJob?.cancel(); renderDebounce?.cancel(); snapshotJob?.cancel()
        lastResult = null
        hits = emptyList()
        hasMore = false
        epoch++
        attemptedSides = emptySet()       // el color de las burbujas se vuelve a leer en cada conversación
        clearOverlay()
    }

    private fun onScrolled(event: AccessibilityEvent) {
        motionSerial++
        val region = lastResult?.region
        val node = event.source
        val reliableSource = try {
            val rect = android.graphics.Rect()
            node?.getBoundsInScreen(rect)
            node?.isScrollable == true && region != null &&
                Box(rect.left, rect.top, rect.right, rect.bottom).intersection(region)?.area == region.area
        } finally { recycleCompat(node) }
        val delta = if (predictionValid && reliableSource && region != null &&
            SystemClock.uptimeMillis() - event.eventTime in 0L..1000L &&
            event.scrollDeltaX in -1..0) ViewportTracker.translationForScroll(event.scrollDeltaY, region) else null
        // Android entrega el desplazamiento a los servicios de accesibilidad como mucho cada ~100 ms
        // (acumulado). Ningún overlay puede seguir el dedo cuadro a cuadro: mientras la lista se mueve
        // las traducciones se ocultan, se desplazan con el delta acumulado y reaparecen en su sitio
        // en cuanto la lista se detiene, sin esperar a otra lectura del árbol.
        if (delta != null && region != null && kotlin.math.abs(predictedDy + delta) < 4 * region.height) {
            predictedDy += delta
            overlay.moving = true
            publishGeometry(drawnItems.map { item ->
                val message = item.message
                item.at(message.copy(bounds = message.bounds.offset(0, delta),
                    avoid = message.avoid.map { it.offset(0, delta) }), item.message.trackingId.toInt())
            }, region, lastResult?.occlusions.orEmpty().map { it.offset(0, predictedDy) })
            needsVerification = true          // se sigue el desplazamiento; la próxima lectura lo confirma
            reveal?.cancel()
            reveal = scope.launch { delay(SCROLL_QUIET_MS); overlay.moving = false }
        } else {
            predictionValid = false
            expireGeometry()                  // movimiento desconocido: ocultar hasta verificar
        }

        val first = scrollGate.isStable(SystemClock.uptimeMillis())
        lastScrollAt = SystemClock.uptimeMillis()
        scrollGate.onScroll(lastScrollAt)
        if (first) popup.dismiss()
        applyTouchRegions()
        touchRestore?.cancel()
        touchRestore = scope.launch { delay(SCROLL_SETTLE_MS); applyTouchRegions() }
        scheduleSnapshot()
    }

    private var reveal: Job? = null

    private fun expireGeometry() {
        needsVerification = true
        if (expiry?.isActive == true || drawnItems.isEmpty()) return
        expiry = scope.launch {
            delay(84)
            if (needsVerification && drawnItems.isNotEmpty()) {
                hiddenBlocks += drawnItems.size
                geometryVerified = false
                predictionValid = false
                val keep = drawnItems
                clearOverlay()
                parkedItems = keep            // se recolocan en cuanto haya posiciones verificadas
            }
        }
    }

    private var touchRestore: Job? = null
    private var snapshotDirty = false
    private val snapshotFrame = Choreographer.FrameCallback {
        if (foreground && settings.enabled && snapshotDirty) {
            snapshotDirty = false
            snapshotJob = scope.launch {
                try { runSnapshot() } finally {
                    snapshotJob = null
                    if (snapshotDirty && foreground) scheduleSnapshot()
                }
            }
        }
    }

    private fun scheduleSnapshot() {
        if (!foreground || !settings.enabled) return
        snapshotDirty = true
        if (snapshotJob?.isActive != true) {
            Choreographer.getInstance().removeFrameCallback(snapshotFrame)
            Choreographer.getInstance().postFrameCallback(snapshotFrame)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        motionSerial++
        expireGeometry()
        scheduleSnapshot()
    }

    private suspend fun runSnapshot() {
        if (!foreground || !settings.enabled) return
        val screen = screenBox()
        val density = resources.displayMetrics.density
        val sNow = settings

        val expected = currentApp?.packageName ?: packageName
        val nonChat = activityClass
        val motion = motionSerial
        val readingAt = SystemClock.uptimeMillis()
        val captured: ExtractionResult? = withContext(geometryWorker) {
            val windowList = runCatching { windows }.getOrNull().orEmpty()
            val rect = android.graphics.Rect()
            var bottom = screen.bottom
            val appWindow = applicationWindow(windowList)
            val root = try {
                for (window in windowList) {
                    if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                        window.getBoundsInScreen(rect)
                        if (rect.bottom >= screen.bottom - (48 * density).toInt() && rect.width() >= screen.width / 2) bottom = minOf(bottom, rect.top)
                    }
                }
                if (appWindow == null) rootInActiveWindow else appWindow.root
            } finally {
                windowList.forEach { recycleCompat(it) }
            } ?: return@withContext null
            try {
                val pkg = root.packageName?.toString()
                if (pkg != expected) return@withContext null
                val allowed = ChatApp.fromPackage(pkg)?.let { sNow.isAppEnabled(it) }
                    ?: (sNow.testMode && pkg == packageName && ServiceStatus.simChatVisible)
                if (!allowed) return@withContext null
                val adapter = adapterFor(pkg) ?: return@withContext null
                // Pantallas que nunca son chats (Momentos de WeChat, perfil…): no se analizan.
                if (pkg != packageName && adapter.isNonChatScreen(nonChat)) {
                    return@withContext ExtractionResult.NONE.copy(stats = ExtractionResult.NONE.stats.copy(app = adapter.app.displayName))
                }
                val nodes = flattener.flatten(root)
                val r = adapter.extract(nodes, screen, density)
                val visible = screen.copy(bottom = bottom)
                val clipped = r.region?.intersection(visible)
                val occlusions = if (clipped == null) emptyList() else Occlusions.select(nodes.mapNotNull { node ->
                    val isMedia = node.className.contains("ImageView") &&
                        node.bounds.width >= 48 * density && node.bounds.height >= 48 * density
                    val isButton = node.className.endsWith("Button")
                    if (isMedia || isButton) node.bounds.intersection(clipped) else null
                }, r.messages.map { it.bounds }, clipped)   // nunca el fondo del chat ni lo que envuelve mensajes
                val filtered = r.copy(region = clipped ?: visible.takeIf { r.region == null },
                    occlusions = occlusions, messages = r.messages.filter {
                        clipped?.intersects(it.bounds) ?: (r.region == null && visible.intersects(it.bounds))
                    })
                if (pkg == packageName) filtered.copy(stats = r.stats.copy(app = adapter.app.displayName + " (simulado)")) else filtered
            } finally {
                recycleCompat(root)
            }
        }

        treeMs = SystemClock.uptimeMillis() - readingAt
        if (!foreground || (currentApp?.packageName ?: packageName) != expected || !isTarget(expected)) return
        if (motion != motionSerial) {
            staleResults++
            scheduleSnapshot()
            return
        }
        if (captured == null) {
            // El árbol no estuvo disponible en este cuadro (ocurre durante animaciones). No se oculta lo
            // dibujado por eso: se reintenta unos cuadros. El cambio de app lo detecta evaluateForeground.
            if (missingRootRetries < 6) {
                missingRootRetries++
                scheduleSnapshot()
            } else {
                groq.hideViewport()
                predictionValid = false
                expireGeometry()
            }
            return
        }
        missingRootRetries = 0
        retryingMissingRoot = false
        // Lectura incompleta: WhatsApp a veces expone el árbol a medio actualizar (sin mensajes o sin
        // ninguno de los que se ven). Sin desplazamiento de por medio, se reintenta antes de borrar nada.
        val onScreen = drawnItems.ifEmpty { parkedItems }
        if (captured.isConversation && motion == geometryMotion && onScreen.isNotEmpty() && unreliableRetries < 4 &&
            com.linguagloss.anywhere.core.SnapshotTrust.looksIncomplete(onScreen.map { it.message.text }, captured.messages.map { it.text })
        ) {
            unreliableRetries++
            scheduleSnapshot()
            return
        }
        unreliableRetries = 0
        val result = captured.copy(messages = viewport.reconcile(captured.messages, predictedDy.takeIf { it != 0 }))
        geometryAt = readingAt
        geometryMotion = motion
        geometryVerified = true
        predictionValid = true
        needsVerification = false
        predictedDy = 0
        expiry?.cancel()
        ServiceStatus.setDiagnostics(result.stats)

        // Un viewport sin texto en común también ocurre durante un salto de
        // scroll o al recibir mensajes. Las coordenadas se invalidan por identidad.
        if (settings.target != Lang.CHINESE && result.messages.any { PinyinConverter.containsHan(it.text) }) updateLexicon(true)

        if (!result.isConversation) {
            viewport.clear()
            groq.reset()
            inConversation = false
            lastResult = null
            hits = emptyList()
            popup.dismiss()
            clearOverlay()
            controls.hide()
            return
        }
        inConversation = true
        updateControls()

        // Sample only before a translated frame has been painted. Keep rendering while
        // the screenshot is in flight and use the fallback palette in the meantime.
        val newSides = result.messages.map { it.side }.toSet() - attemptedSides
        if (lastResult == null && newSides.isNotEmpty() && sampler.isSupported && !controls.isPanelOpen) {
            attemptedSides = attemptedSides + newSides
            val startEpoch = epoch
            scope.launch {
                val got = sampler.sample(result.messages, screen, density)
                if (foreground && startEpoch == epoch && lastResult?.messages == result.messages && got.isNotEmpty()) {
                    sampledColors = sampledColors + got
                    scheduleRender()
                }
            }
        }
        val previous = lastResult
        val reusable = drawnItems.ifEmpty { parkedItems }
        parkedItems = emptyList()
        val hadBlocks = reusable.isNotEmpty()
        lastResult = result
        if (settings.showTranslated && hadBlocks) {
            val start = SystemClock.uptimeMillis()
            publishGeometry(reposition(reusable, result), result.region, result.occlusions)
            placementMs = SystemClock.uptimeMillis() - start
        }

        ensureTranslations()
        val changed = previous?.messages?.map { it.trackingId to it.relative() } !=
            result.messages.map { it.trackingId to it.relative() }
        if (readerOpen || changed || !hadBlocks) scheduleRender() else updateControls()
    }

    private fun publishGeometry(items: List<DrawItem>, region: Box?, occlusions: List<Box>) {
        val retained = items.mapTo(HashSet()) { it.message.trackingId }
        removedBlocks += drawnItems.count { it.message.trackingId !in retained }
        drawnItems = items
        overlay.show(items, region, occlusions)
        hits = items.flatMap { it.hits }.filter { hit -> occlusions.none { it.intersects(hit.box) } }
        applyTouchRegions()
    }

    private fun reposition(items: List<DrawItem>, result: ExtractionResult): List<DrawItem> {
        val reusable = items.associateBy { it.message.trackingId }
        return result.messages.mapIndexedNotNull { index, message ->
            reusable[message.trackingId]?.takeIf { it.message.relative() == message.relative() }?.at(message, index)
        }
    }

    /** Solicita lo que falte de los mensajes visibles (la capa en español solo si se muestra o está el lector abierto). */
    private fun ensureTranslations() {
        val r = lastResult ?: return
        val s = settings
        if (!s.showTranslated && !readerOpen) return
        val app = currentApp
        val texts = r.messages.map { it.text }
        if (!remoteActive) localHits += texts.distinct().count {
            it !in localVisible && coordinator.lookup(it, s.sourceSpec, s.target) != null
        }
        localVisible = texts.toSet()
        if (remoteActive && app != null) {
            groq.submit(r.messages, s.sourceSpec, s.target, groqOptions, app, wantSpanish = s.showSpanish || readerOpen)
        } else submitLocal(texts)
    }

    private fun submitLocal(texts: Collection<String>) {
        val s = settings
        val store = linguaApp.persistentTranslations
        val wantSpanish = s.showSpanish || readerOpen
        if (!store.enabled) {
            coordinator.submit(texts, s.sourceSpec, s.target, wantSpanish)
            return
        }
        val ready = mutableListOf<String>()
        val cold = texts.distinct().mapNotNull { text ->
            val key = coordinator.key(text, s.sourceSpec, s.target)
            if (SessionCache.cache.contains(key) || localDiskMisses.get(key) == true) {
                ready += text
                null
            } else if (localDiskPending.add(key)) key else null
        }
        if (ready.isNotEmpty()) coordinator.submit(ready, s.sourceSpec, s.target, wantSpanish)
        if (cold.isEmpty()) return
        val revision = store.revision
        scope.launch {
            val addresses = cold.associateWith { CacheAddress("ml", listOf("ml-kit-1", it.source, it.target, it.text)) }
            val stored = withContext(Dispatchers.IO) { store.readAll(addresses.values.toList()) }
            if (revision != store.revision) {
                localDiskPending.removeAll(cold.toSet())
                scheduleSnapshot()
                return@launch
            }
            val misses = mutableListOf<String>()
            for ((key, address) in addresses) {
                localDiskPending.remove(key)
                val value = stored[address]?.cachedTranslation(key.text)
                if (value == null || value.model != "ML Kit") {
                    localDiskMisses.put(key, true)
                    misses += key.text
                } else {
                    if (!SessionCache.cache.contains(key)) SessionCache.cache.put(key, value)
                    if (wantSpanish && !value.spanishDone) misses += key.text
                }
            }
            if (foreground && settings.sourceSpec == s.sourceSpec && settings.target == s.target) {
                val visible = lastResult?.messages.orEmpty().mapTo(HashSet()) { it.text }
                val needed = misses.filter { it in visible }
                if (needed.isNotEmpty()) coordinator.submit(needed, s.sourceSpec, s.target, wantSpanish)
                scheduleRender()
            }
        }
    }

    // ------------------------------------------------------------------ dibujo

    private fun scheduleRender() {
        scope.launch {
            if (renderDebounce?.isActive != true) renderDebounce = launch {
                kotlinx.coroutines.android.awaitFrame()
                render()
            }
        }
    }

    private fun render() {
        val r = lastResult
        val s = settings
        if (r == null || !foreground || !s.enabled || !r.isConversation) {
            hits = emptyList(); clearOverlay(); return
        }
        if (!s.showTranslated && !readerOpen) { hits = emptyList(); clearOverlay(); return }

        val theme = BubbleTheme(sampledColors, isDark())
        if (renderJob?.isActive == true) { renderAgain = true; return }
        val renderEpoch = epoch
        val renderMotion = motionSerial
        val renderStarted = SystemClock.uptimeMillis()
        renderJob = scope.launch {
            try {
                val options = groqOptions
                val translations = r.messages.associate { (text) -> text to visibleTranslation(text) }
                val translationOf = { text: String -> translations[text] }
                val built: BuiltOverlay? = if (s.showTranslated) withContext(worker) { builder.build(r, s, theme, translationOf) } else null
                val entries = if (readerOpen) withContext(worker) { builder.readerEntries(r, s, translationOf) } else null
                val latest = lastResult ?: return@launch
                renderMs = SystemClock.uptimeMillis() - renderStarted
                if (s != settings || options != groqOptions || !foreground || renderEpoch != epoch ||
                    (renderMotion != motionSerial && latest === r) || geometryMotion != motionSerial || !geometryVerified || predictedDy != 0) {
                    staleResults++
                    return@launch
                }
                if (built != null) {
                    // Slow layout work can finish after the next scroll event. Commit only blocks
                    // whose source and relative geometry are still verified by the latest scan.
                    val updated = if (r == latest) built.items else reposition(drawnItems + built.items, latest)
                    hasMore = if (r == latest) built.hasMore else updated.any { it.plan.hasMore }
                    if (updated.isNotEmpty() && drawnItems.none { old ->
                            updated.any { it.blocks === old.blocks }
                        }) fullReplacements++
                    publishGeometry(updated, latest.region, latest.occlusions)
                } else { clearOverlay(); hits = emptyList() }
                applyTouchRegions()
                if (entries != null && readerOpen && r == latest) controls.showReader(entries, theme, s.fontScale, unitSource)
                updateControls()
                ServiceStatus.setRenderMetrics(ServiceStatus.RenderMetrics(
                    overlay.canvasCreations, builder.layoutBuilds, fullReplacements, groq.cacheHits, groq.duplicates, localHits,
                ))
            } finally {
                if (renderAgain) { renderAgain = false; scheduleRender() }
            }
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
            overlayVisible = foreground && s.showTranslated,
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
                val cache = linguaApp.persistentTranslations
                val revision = cache.revision
                val address = CacheAddress("definition", listOf("dictionary-1", hit.lang.code, hit.word,
                    hit.sentence, reading.orEmpty(), hit.spanishSentence.orEmpty()))
                val saved = withContext(Dispatchers.IO) { cache.read(address)?.wordInfo(hit.word, hit.lang) }
                saved ?: runCatching {
                    wordLookupNow().lookup(hit.word, hit.lang, WordContext(hit.sentence, reading, hit.spanishSentence))
                }.getOrNull()?.also {
                    if (!it.spanishUnavailable && it.primary != null) withContext(Dispatchers.IO) {
                        cache.write(address, it.record(), revision)
                    }
                }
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

    private fun visibleTranslation(text: String): Translated? {
        val s = settings
        val local = coordinator.lookup(text, s.sourceSpec, s.target)
        if (!remoteActive) return local
        return selectTranslation(true, groqOptions.fallback, local,
            groq.lookup(text, s.sourceSpec, s.target, groqOptions),
            groq.failure(text, s.sourceSpec, s.target, groqOptions))
    }

    private fun updateControls() {
        val s = settings
        if (!foreground || !s.enabled || !inConversation) { controls.hide(); return }
        val messages = lastResult?.messages.orEmpty()
        val actual = drawnItems.map { it.model }.ifEmpty {
            messages.mapNotNull { visibleTranslation(it.text)?.model }
        }
        val error = if (remoteActive) messages.any {
            groq.failure(it.text, s.sourceSpec, s.target, groqOptions) != null &&
                visibleTranslation(it.text) == null &&
                (!groqOptions.fallback || !coordinator.isPending(it.text, s.sourceSpec, s.target))
        } else modelReady == false || messages.any { coordinator.hasFailed(it.text, s.sourceSpec, s.target) }
        val fallback = drawnItems.any { it.fallback != null } || (drawnItems.isEmpty() &&
            messages.any { visibleTranslation(it.text)?.fallbackReason != null })
        val state = ButtonState.resolve(actual, fallback, error, s.showTranslated)
        // Sin regiones táctiles (Android < 14) el modo diccionario funciona dentro del lector ampliado: el botón «≡» queda visible.
        val readerFallback = s.dictionaryMode && !TranslationOverlay.supportsTouchRegions
        controls.show(
            label = s.target.buttonCode, state = state, hasMore = hasMore || readerFallback || lastResult?.messages?.isNotEmpty() == true,
            x = s.buttonX, y = s.buttonY, dictionary = s.dictionaryMode,
        )
    }

    private val controlCallbacks = object : ControlsOverlay.Callbacks {
        override fun onToggle() = update { it.copy(showTranslated = !it.showTranslated) }
        override fun onMoved(x: Int, y: Int) = update { it.copy(buttonX = x, buttonY = y) }
        override fun onLanguageSelected(lang: Lang) = update { it.copy(target = lang) }
        override fun onTogglePronunciation() = update { it.copy(showPronunciation = !it.showPronunciation) }
        override fun onToggleSpanish() = update { it.copy(showSpanish = !it.showSpanish) }
        override fun onViewOriginal() = update { it.copy(showTranslated = !it.showTranslated) }
        override fun onDisable() = update { it.copy(enabled = false) }
        override fun onReaderOpened() {
            readerOpen = true
            controls.showReader(emptyList(), BubbleTheme(sampledColors, isDark()), settings.fontScale, unitSource)
            applyTouchRegions()
            ensureTranslations()           // pide también la capa en español
            render()
            scheduleSnapshot()
        }
        override fun onReaderClosed() {
            readerOpen = false
            popup.dismiss()
            applyTouchRegions()
            render()
        }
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
        override fun canRetryGroq() = remoteActive
        override fun retryGroq() {
            if (!remoteActive) return
            groq.retryVisible(lastResult?.messages.orEmpty().map { it.text }, settings.sourceSpec,
                settings.target, groqOptions)
            clearOverlay()
            if (!settings.showTranslated && !readerOpen) onReaderOpened()
            else { ensureTranslations(); scheduleRender() }
        }
        override fun clearTranslations() { ServiceStatus.clearCaches(); scheduleSnapshot() }
        override fun diagnostics(): List<String> {
            val report = groq.latest
            val error = groq.latestError
            val success = groq.latestSuccess
            val app = currentApp
            val used = lastResult?.messages.orEmpty().mapNotNull { visibleTranslation(it.text) }
            val actual = (drawnItems.map { it.model }.ifEmpty { used.map { it.model } }).distinct()
                .joinToString().ifEmpty { "Sin traducciones visibles" }
            val reasons = used.mapNotNull { it.fallbackReason }.distinct().joinToString().ifEmpty { "Sin respaldo visible" }
            val date = java.text.DateFormat.getDateTimeInstance()
            val configured = if (groqOptions.enabled) groqOptions.model.id +
                if (remoteActive) " · autorizado en este chat" else " · sin autorización para ${app?.displayName ?: "el chat simulado"}"
                else "ML Kit"
            val connection = when {
                !remoteActive -> "Modo local en este chat"
                report == null -> "Sin solicitudes"
                report.http != null -> "Groq respondió por HTTP"
                report.error == GroqError.NETWORK -> "Error de red"
                else -> report.error?.label ?: "Conexión disponible"
            }
            return listOf(
                "Motor configurado · $configured",
                "Motor y modelo utilizados · $actual",
                "Conexión · $connection",
                "Última traducción de Groq · " + (success?.let { date.format(java.util.Date(it.at)) } ?: "Sin respuesta válida"),
                "Último error · " + (error?.let { "${it.error?.label}${it.http?.let { status -> " (HTTP $status)" }.orEmpty()}" }
                    ?: if (!remoteActive && modelReady == false) "Falta descargar un modelo local" else "Sin errores registrados"),
                error?.detail?.let { "Detalle del último error · $it" }.orEmpty(),
                "Respaldo · $reasons",
                "Latencia de la última operación · ${report?.elapsedMs ?: 0} ms",
                "Tokens de la última operación · ${report?.input ?: 0} entrada / ${report?.output ?: 0} salida",
                "Costo estimado de la última operación · USD " +
                    String.format(java.util.Locale.US, "%.6f", (report?.costMicros ?: 0) / 1_000_000.0),
                "Mensajes traducidos en esta sesión · Groq ${groq.translatedCount} / ML Kit ${coordinator.completedCount()}",
                "Traducciones recuperadas de caché de Groq · ${groq.cacheHits}",
                "Lectura del árbol · $treeMs ms · Geometría · $placementMs ms · Renderizado · $renderMs ms",
                "Edad de coordenadas verificadas · ${(SystemClock.uptimeMillis() - geometryAt).coerceAtLeast(0)} ms",
                "Mensajes detectados · ${lastResult?.messages?.size ?: 0} · Bloques dibujados · ${drawnItems.size} · Zonas excluidas · ${lastResult?.occlusions?.size ?: 0}",
                "Bloques retirados · $removedBlocks · Ocultos por incertidumbre · $hiddenBlocks",
                "Reconstrucciones completas · $fullReplacements · Resultados obsoletos · $staleResults",
                "Lotes enviados al proveedor Groq en esta sesión · ${groq.requests}",
                "Solicitudes HTTP de Groq hoy · ${linguaApp.groqSettings.usage.value.today}",
            ).filter { it.isNotEmpty() }
        }
        override fun isDark(): Boolean = this@WhatsAppAccessibilityService.isDark()

        private fun update(block: (UserSettings) -> UserSettings) {
            scope.launch { linguaApp.settingsRepository.update(block) }
        }
    }

    private fun clearOverlay() {
        parkedItems = emptyList()
        hits = emptyList()
        drawnItems = emptyList()
        overlay.clear()
    }

    private fun hideEverything() {
        viewport.clear()
        localVisible = emptySet()
        expiry?.cancel()
        needsVerification = false
        geometryVerified = false
        predictionValid = false
        predictedDy = 0
        motionSerial++
        if (this::groq.isInitialized) groq.reset()
        if (this::coordinator.isInitialized) coordinator.cancelPending()
        inConversation = false
        lastResult = null
        hasMore = false
        readerOpen = false
        epoch++
        hits = emptyList()
        snapshotDirty = false
        Choreographer.getInstance().removeFrameCallback(snapshotFrame)
        touchRestore?.cancel()
        reveal?.cancel()
        if (this::overlay.isInitialized) overlay.moving = false
        snapshotJob?.cancel(); renderJob?.cancel(); renderDebounce?.cancel(); lookupJob?.cancel()
        if (this::glossMemo.isInitialized) glossMemo.cancelPending()
        if (this::popup.isInitialized) popup.dismiss()
        drawnItems = emptyList()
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
        const val SCROLL_SETTLE_MS = 150L
        /** Sin eventos de scroll durante este tiempo la lista se detuvo (los eventos llegan cada ~100 ms). */
        const val SCROLL_QUIET_MS = 130L
    }
}

/** Clave de la glosa breve de una palabra en su frase (solo en RAM). */
data class GlossKey(val word: String, val lang: Lang, val sentence: String, val pinyin: String?)
