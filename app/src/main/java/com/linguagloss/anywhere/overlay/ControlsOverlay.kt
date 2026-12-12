package com.linguagloss.anywhere.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.linguagloss.anywhere.core.Lang
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class ButtonState(val badge: String, val color: Int) {
    AI("AI", 0xFF1F6F5E.toInt()), ML("ML", 0xFF1C527F.toInt()),
    FALLBACK("ML!", 0xFF964800.toInt()), ERROR("ERR", 0xFF9A2424.toInt()),
    WAITING("…", 0xFF52615F.toInt()), MIX("MIX", 0xFF684989.toInt()),
    OFF("", 0xFF52615F.toInt());

    companion object {
        fun resolve(models: Collection<String>, fallback: Boolean, error: Boolean, enabled: Boolean): ButtonState = when {
            !enabled -> OFF
            models.distinct().size > 1 -> MIX
            models.firstOrNull() == "ML Kit" -> if (fallback) FALLBACK else ML
            models.isNotEmpty() -> AI
            error -> ERROR
            else -> WAITING
        }
    }
}

/** Estado que necesita el menú rápido para mostrar sus opciones. */
class MenuState(
    val target: Lang,
    val translating: Boolean,
    val pronunciationAvailable: Boolean,
    val pronunciationOn: Boolean,
    val spanishOn: Boolean,
    val dictionaryMode: Boolean = false,
    val appName: String = "WhatsApp",
)

/**
 * Botón flotante (ventana interactiva INDEPENDIENTE de la capa de traducciones) y
 * paneles auxiliares: menú rápido, selector de idioma y lector ampliado.
 * Toque = alternar, pulsación larga = menú rápido, arrastrar = mover.
 * Todo ocurre sin salir de WhatsApp o WeChat.
 */
class ControlsOverlay(
    private val service: AccessibilityService,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onToggle()
        fun onMoved(x: Int, y: Int)
        fun onLanguageSelected(lang: Lang)
        fun onTogglePronunciation()
        fun onToggleSpanish()
        fun onViewOriginal()          // alterna original / traducción
        fun onDisable()               // desactiva la traducción (se reactiva desde la app)
        fun onReaderOpened()
        fun onReaderClosed()
        fun onToggleDictionary()      // modo normal ↔ modo diccionario
        fun onReaderWordTap(hit: WordHit) {}
        fun menuState(): MenuState
        fun isDark(): Boolean
        fun diagnostics(): List<String>
        fun retryGroq()
        fun clearTranslations()
        fun canRetryGroq(): Boolean
    }

    private enum class PanelKind { MENU, LANGUAGE, READER, DIAGNOSTICS }

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val metrics = service.resources.displayMetrics
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(v: Float) = (v * metrics.density).toInt()

    private var container: LinearLayout? = null
    private var main: TextView? = null
    private var more: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var panelKind: PanelKind? = null
    private var reader: ReaderPanel? = null

    val isShown: Boolean get() = container != null
    val isReaderOpen: Boolean get() = panelKind == PanelKind.READER
    val isPanelOpen: Boolean get() = panel != null

    fun show(label: String, state: ButtonState, hasMore: Boolean, x: Int, y: Int, dictionary: Boolean = false) {
        if (container == null) create(x, y)
        update(label, state, hasMore, dictionary)
    }

    fun update(label: String, state: ButtonState, hasMore: Boolean, dictionary: Boolean = false) {
        val m = main ?: return
        val display = if (state.badge.isEmpty()) label else "$label · ${state.badge}"
        m.text = display
        m.contentDescription = "$display. Mantener pulsado para opciones de traducción"
        m.setOnClickListener {
            if (state == ButtonState.ERROR || state == ButtonState.FALLBACK) showDiagnostics()
            else callbacks.onToggle()
        }
        m.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(23f).toFloat()
            setColor(state.color)
            // Modo diccionario: borde ámbar grueso para distinguirlo del modo normal.
            if (dictionary) setStroke(dp(4f), 0xFFFFC145.toInt()) else setStroke(dp(2f), 0xCCFFFFFF.toInt())
        }
        more?.visibility = if (hasMore) View.VISIBLE else View.GONE
    }

    private fun create(x: Int, y: Int) {
        val size = dp(90f)
        val height = dp(46f)
        val tv = TextView(service).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(size, height)
            elevation = dp(4f).toFloat()
        }
        val moreBtn = TextView(service).apply {
            text = "≡"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            contentDescription = "Abrir el lector ampliado: mensajes completos con todas las capas"
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0xFF2B3A67.toInt()); setStroke(dp(2f), 0xCCFFFFFF.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(dp(32f), dp(32f)).apply {
                topMargin = dp(6f); gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { openReaderRequest() }
        }
        val box = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            addView(tv); addView(moreBtn)
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = if (x >= 0) x.coerceAtMost(max(0, metrics.widthPixels - size)) else metrics.widthPixels - size - dp(8f)
            this.y = if (y >= 0) y else (metrics.heightPixels * 0.35f).toInt()
            title = "LinguaGloss button"
        }
        tv.setOnClickListener { callbacks.onToggle() }
        tv.setOnTouchListener(DragTouchListener(params, size))
        wm.addView(box, params)
        container = box; main = tv; more = moreBtn; lp = params
    }

    private inner class DragTouchListener(
        private val params: WindowManager.LayoutParams,
        private val size: Int,
    ) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(service).scaledTouchSlop
        private var downX = 0f; private var downY = 0f
        private var startX = 0; private var startY = 0
        private var dragging = false; private var longFired = false
        private val longPress = Runnable {
            if (!dragging) { longFired = true; showMenu() }
        }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y
                    dragging = false; longFired = false
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true; handler.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        params.x = (startX + dx).toInt().coerceIn(0, max(0, metrics.widthPixels - size))
                        params.y = (startY + dy).toInt().coerceIn(0, max(0, metrics.heightPixels - size))
                        container?.let { runCatching { wm.updateViewLayout(it, params) } }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    when {
                        dragging -> callbacks.onMoved(params.x, params.y)
                        !longFired -> v.performClick()
                    }
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            return true
        }
    }

    // ---- Paneles ----

    private fun colors(dark: Boolean) = Triple(
        if (dark) 0xFF1F2A30.toInt() else 0xFFFFFFFF.toInt(),          // fondo
        if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt(),          // texto
        if (dark) 0xFF7CD6BE.toInt() else 0xFF1F6F5E.toInt(),          // acento
    )

    /** Menú rápido de la pulsación larga. */
    fun showMenu() {
        val st = callbacks.menuState()
        val dark = callbacks.isDark()
        val (_, text, _) = colors(dark)
        openPanel(PanelKind.MENU, "LinguaGloss", dark, anchored = true, wide = false) { list ->
            fun item(label: String, action: () -> Unit) = list.addView(row(label, text) { dismissPanel(); action() })
            item("Cambiar idioma (${st.target.buttonCode})") { showLanguagePicker() }
            if (st.pronunciationAvailable) item(if (st.pronunciationOn) "Ocultar pinyin" else "Mostrar pinyin") { callbacks.onTogglePronunciation() }
            item(if (st.spanishOn) "Ocultar español" else "Mostrar español") { callbacks.onToggleSpanish() }
            item(if (st.dictionaryMode) "Volver al modo normal" else "Activar modo diccionario (tocar palabras)") { callbacks.onToggleDictionary() }
            item(if (st.translating) "Ver original" else "Ver traducción") { callbacks.onViewOriginal() }
            item("Diagnóstico de traducción") { showDiagnostics() }
            item("Abrir lector ampliado") { openReaderRequest() }
            item("Desactivar traducción") { callbacks.onDisable() }
        }
    }

    private fun showDiagnostics() {
        val dark = callbacks.isDark()
        val (_, color, _) = colors(dark)
        openPanel(PanelKind.DIAGNOSTICS, "Diagnóstico de traducción", dark, anchored = false, wide = true) { list ->
            for (line in callbacks.diagnostics()) list.addView(TextView(service).apply {
                text = line
                setTextColor(color)
                setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            })
            if (callbacks.canRetryGroq()) list.addView(row("Volver a traducir mensajes visibles con Groq", color, true) {
                dismissPanel(); callbacks.retryGroq()
            })
            list.addView(row("Limpiar caché en memoria", color, true) { dismissPanel(); callbacks.clearTranslations() })
            list.addView(row("Cerrar", color) { dismissPanel() })
        }
    }

    fun showLanguagePicker() {
        val dark = callbacks.isDark()
        val (_, text, _) = colors(dark)
        val current = callbacks.menuState().target
        openPanel(PanelKind.LANGUAGE, "Idioma de traducción", dark, anchored = false, wide = false) { list ->
            for (lang in Lang.learningTargets) {
                val selected = lang == current
                list.addView(row(
                    "${lang.buttonCode}  ·  ${lang.spanishName}  (${lang.nativeName})" + if (selected) "   ✓" else "",
                    text, bold = selected,
                ) { dismissPanel(); callbacks.onLanguageSelected(lang) })
            }
        }
    }

    private fun openReaderRequest() { dismissPanel(); callbacks.onReaderOpened() }

    /** Abre el lector (la primera vez) y/o actualiza su contenido sin perder el desplazamiento. */
    fun showReader(entries: List<ReaderEntry>, theme: BubbleTheme, fontScale: Float, source: UnitSource) {
        var current = reader
        if (current == null) {
            val dark = callbacks.isDark()
            current = ReaderPanel(service, dark, source) { callbacks.onReaderWordTap(it) }
            openPanel(PanelKind.READER, "Lector ampliado", dark, anchored = false, wide = true, readerPanel = current) { }
        }
        current.update(entries, theme, fontScale)
    }

    private fun row(label: String, color: Int, bold: Boolean = false, onClick: () -> Unit) = TextView(service).apply {
        text = label
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
        setOnClickListener { onClick() }
    }

    private fun openPanel(
        kind: PanelKind, title: String, dark: Boolean, anchored: Boolean, wide: Boolean,
        readerPanel: ReaderPanel? = null, fill: (LinearLayout) -> Unit,
    ) {
        dismissPanel()
        val (bg, _, accent) = colors(dark)
        val body: View = readerPanel?.scroll ?: ScrollView(service).apply {
            addView(LinearLayout(service).apply { orientation = LinearLayout.VERTICAL; fill(this) })
        }
        body.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        val header = TextView(service).apply {
            text = title
            setTextColor(accent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(16f), dp(14f), dp(16f), dp(6f))
        }
        val titleBar = if (readerPanel == null) header else LinearLayout(service).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(header, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(row("Detalles", accent) { readerPanel.toggleDetails() })
            addView(row("Cerrar", accent) { dismissPanel() })
        }
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(bg) }
            elevation = dp(12f).toFloat()
            addView(titleBar); addView(body)
            setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_OUTSIDE) { dismissPanel(); true } else false }
        }
        val width = if (wide) min(metrics.widthPixels - dp(16f), dp(460f)) else min(metrics.widthPixels - dp(32f), dp(320f))
        val height = if (wide) (metrics.heightPixels * 0.72f).toInt() else WindowManager.LayoutParams.WRAP_CONTENT
        // Sin FLAG_NOT_TOUCH_MODAL: un toque fuera cierra el panel y NO llega a WhatsApp.
        val params = WindowManager.LayoutParams(
            width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.title = "LinguaGloss panel"
            if (anchored && lp != null) {
                gravity = Gravity.TOP or Gravity.START
                val bx = lp!!.x; val by = lp!!.y
                x = if (bx > metrics.widthPixels / 2) max(dp(8f), bx - width - dp(8f)) else bx + dp(54f)
                y = by.coerceIn(dp(24f), max(dp(24f), metrics.heightPixels - dp(380f)))
            } else gravity = Gravity.CENTER
        }
        wm.addView(root, params)
        panel = root; panelKind = kind; reader = readerPanel
    }

    fun dismissPanel() {
        val wasReader = panelKind == PanelKind.READER
        panel?.let { runCatching { wm.removeViewImmediate(it) } }
        panel = null; panelKind = null; reader = null
        if (wasReader) callbacks.onReaderClosed()
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        dismissPanel()
        container?.let { runCatching { wm.removeViewImmediate(it) } }
        container = null; main = null; more = null; lp = null
    }
}
