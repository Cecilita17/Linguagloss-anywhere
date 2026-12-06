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

enum class ButtonState { ON, OFF, MODEL_MISSING }

/**
 * Botón flotante (ventana interactiva INDEPENDIENTE de la capa de traducciones) y
 * paneles auxiliares: selector rápido de idioma y traducciones completas.
 * Toque = alternar, pulsación larga = idiomas, arrastrar = mover.
 */
class ControlsOverlay(
    private val service: AccessibilityService,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onToggle()
        fun onMoved(x: Int, y: Int)
        fun onLanguageSelected(lang: Lang)
        fun currentTarget(): Lang
        fun currentSource(): Lang
        fun isDark(): Boolean
    }

    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val metrics = service.resources.displayMetrics
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(v: Float) = (v * metrics.density).toInt()

    private var container: LinearLayout? = null
    private var main: TextView? = null
    private var more: TextView? = null
    private var lp: WindowManager.LayoutParams? = null
    private var panel: View? = null
    private var onShowFull: (() -> Unit)? = null

    val isShown: Boolean get() = container != null

    fun show(label: String, state: ButtonState, hasTruncated: Boolean, x: Int, y: Int, showFull: () -> Unit) {
        onShowFull = showFull
        if (container == null) create(x, y)
        update(label, state, hasTruncated)
    }

    fun update(label: String, state: ButtonState, hasTruncated: Boolean) {
        val m = main ?: return
        m.text = if (state == ButtonState.MODEL_MISSING) "$label!" else label
        m.contentDescription = when (state) {
            ButtonState.ON -> "Traducción activa ($label). Tocar para ver el original"
            ButtonState.OFF -> "Mostrando el original. Tocar para traducir a $label"
            ButtonState.MODEL_MISSING -> "Falta descargar el modelo de $label"
        }
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(
                when (state) {
                    ButtonState.ON -> 0xFF1F6F5E.toInt()
                    ButtonState.OFF -> 0xCC5F6B68.toInt()
                    ButtonState.MODEL_MISSING -> 0xFFB26A00.toInt()
                },
            )
            setStroke(dp(2f), 0xCCFFFFFF.toInt())
        }
        m.background = bg
        more?.visibility = if (hasTruncated) View.VISIBLE else View.GONE
    }

    private fun create(x: Int, y: Int) {
        val size = dp(46f)
        val tv = TextView(service).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(size, size)
            elevation = dp(4f).toFloat()
        }
        val moreBtn = TextView(service).apply {
            text = "≡"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            contentDescription = "Ver traducciones completas de mensajes largos"
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(0xFF2B3A67.toInt()); setStroke(dp(2f), 0xCCFFFFFF.toInt())
            }
            layoutParams = LinearLayout.LayoutParams(dp(32f), dp(32f)).apply {
                topMargin = dp(6f); gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { onShowFull?.invoke() }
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
            this.x = if (x >= 0) x else metrics.widthPixels - size - dp(8f)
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
            if (!dragging) { longFired = true; showLanguagePicker() }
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

    fun showLanguagePicker() {
        val dark = callbacks.isDark()
        val rows = Lang.learningTargets.filter { it != callbacks.currentSource() }
        openPanel("Idioma de traducción", dark) { list, text ->
            for (lang in rows) {
                val selected = lang == callbacks.currentTarget()
                list.addView(row(
                    "${lang.buttonCode}  ·  ${lang.spanishName}  (${lang.nativeName})" + if (selected) "   ✓" else "",
                    text, bold = selected,
                ) {
                    dismissPanel()
                    callbacks.onLanguageSelected(lang)
                })
            }
        }
    }

    fun showFullTranslations(entries: List<TruncatedEntry>) {
        val dark = callbacks.isDark()
        openPanel("Traducciones completas", dark) { list, text ->
            if (entries.isEmpty()) list.addView(row("No hay mensajes largos visibles.", text) {})
            for (e in entries) {
                val tv = TextView(service).apply {
                    this.text = e.translated
                    setTextColor(text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    textDirection = View.TEXT_DIRECTION_FIRST_STRONG_LTR
                    setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
                    setTextIsSelectable(false)
                }
                list.addView(tv)
                list.addView(View(service).apply {
                    setBackgroundColor(if (dark) 0x33FFFFFF else 0x22000000)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                })
            }
        }
    }

    private fun row(label: String, color: Int, bold: Boolean = false, onClick: () -> Unit) = TextView(service).apply {
        text = label
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(dp(16f), dp(13f), dp(16f), dp(13f))
        setOnClickListener { onClick() }
    }

    private fun openPanel(title: String, dark: Boolean, fill: (LinearLayout, Int) -> Unit) {
        dismissPanel()
        val bg = if (dark) 0xFF1F2A30.toInt() else 0xFFFFFFFF.toInt()
        val text = if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val list = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL }
        fill(list, text)
        val header = TextView(service).apply {
            this.text = title
            setTextColor(0xFF1F6F5E.toInt().let { if (dark) 0xFF7CD6BE.toInt() else it })
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(16f), dp(14f), dp(16f), dp(6f))
        }
        val scroll = ScrollView(service).apply {
            addView(list)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = dp(20f).toFloat(); setColor(bg) }
            elevation = dp(12f).toFloat()
            addView(header); addView(scroll)
            setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_OUTSIDE) { dismissPanel(); true } else false }
        }
        val params = WindowManager.LayoutParams(
            min(metrics.widthPixels - dp(32f), dp(380f)),
            (metrics.heightPixels * 0.6f).toInt(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.CENTER; this.title = "LinguaGloss panel" }
        wm.addView(root, params)
        panel = root
    }

    fun dismissPanel() {
        panel?.let { runCatching { wm.removeViewImmediate(it) } }
        panel = null
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        dismissPanel()
        container?.let { runCatching { wm.removeViewImmediate(it) } }
        container = null; main = null; more = null; lp = null
    }
}
