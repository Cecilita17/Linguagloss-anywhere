package com.linguagloss.anywhere.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.LookupSource
import com.linguagloss.anywhere.core.PanelColors
import com.linguagloss.anywhere.core.WordInfo
import kotlin.math.max
import kotlin.math.min

/**
 * Panel flotante pequeño junto a la palabra seleccionada: palabra, pinyin, significado en
 * español (el del contexto primero), otros significados plegables y botón de cierre.
 * No abre pantallas ni saca al usuario de WhatsApp/WeChat. No es enfocable (no abre el
 * teclado) y los toques fuera de él siguen llegando a la app; además la cierran.
 */
class WordPopup(private val service: AccessibilityService) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val metrics = service.resources.displayMetrics
    private fun dp(v: Float) = (v * metrics.density).toInt()

    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var anchor: Box? = null
    private var showingWord: String? = null
    var onDismiss: (() -> Unit)? = null

    val isShown: Boolean get() = root != null
    val word: String? get() = showingWord

    /** Muestra el panel en estado «buscando…» y lo coloca junto a [anchor] (pantalla). */
    fun showLoading(word: String, pinyin: String?, anchor: Box, dark: Boolean) {
        render(word, pinyin, null, anchor, dark)
    }

    /** Rellena el panel con el resultado (si sigue abierto para la misma palabra). */
    fun showInfo(info: WordInfo, anchor: Box, dark: Boolean) {
        render(info.word, info.pinyin, info, anchor, dark)
    }

    private fun render(word: String, pinyin: String?, info: WordInfo?, anchor: Box, dark: Boolean) {
        val c = PanelColors.of(dark)
        val content = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(8f), dp(12f))
            background = GradientDrawable().apply {
                cornerRadius = dp(16f).toFloat(); setColor(c.background); setStroke(dp(1f), c.divider)
            }
            elevation = dp(10f).toFloat()
        }
        // Cabecera: palabra + pinyin + cerrar.
        val header = LinearLayout(service).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val titles = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        if (!pinyin.isNullOrBlank()) titles.addView(text(pinyin, c.accent, 14f))
        titles.addView(text(word, c.text, 24f, bold = true).apply { textDirection = View.TEXT_DIRECTION_FIRST_STRONG })
        header.addView(titles)
        header.addView(text("✕", c.secondary, 18f).apply {
            setPadding(dp(12f), dp(6f), dp(10f), dp(6f))
            contentDescription = "Cerrar"
            setOnClickListener { dismiss() }
        })
        content.addView(header)

        if (info == null) {
            content.addView(text("Buscando…", c.secondary, 14f).apply { setPadding(0, dp(6f), 0, 0) })
        } else {
            val primary = info.meanings.firstOrNull()
            when {
                primary != null -> content.addView(text(primary, c.text, 17f).apply { setPadding(0, dp(6f), dp(6f), 0) })
                info.untranslated.isNotEmpty() -> content.addView(text(info.untranslated.first(), c.text, 16f).apply { setPadding(0, dp(6f), dp(6f), 0) })
                else -> content.addView(text("Sin significado disponible sin conexión.", c.secondary, 14f).apply { setPadding(0, dp(6f), 0, 0) })
            }
            val alts = info.alternatives
            if (alts.isNotEmpty()) {
                val altBox = LinearLayout(service).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
                for (a in alts.take(8)) altBox.addView(text("• $a", c.text, 15f).apply { setPadding(0, dp(3f), dp(6f), 0) })
                val toggle = text("Otros significados (${min(alts.size, 8)}) ▾", c.accent, 14f, bold = true).apply {
                    setPadding(0, dp(10f), 0, dp(2f))
                }
                toggle.setOnClickListener {
                    val open = altBox.visibility != View.VISIBLE
                    altBox.visibility = if (open) View.VISIBLE else View.GONE
                    toggle.text = "Otros significados (${min(alts.size, 8)}) " + if (open) "▴" else "▾"
                    reposition()
                }
                content.addView(toggle); content.addView(altBox)
            }
            val note = when {
                info.spanishUnavailable -> "Descarga el modelo de español para ver los significados en español."
                info.meanings.isEmpty() && info.untranslated.isNotEmpty() -> "Definición original en inglés (falta traducirla)."
                info.source == LookupSource.CURATED -> "Glosario chino-español"
                info.source == LookupSource.DICTIONARY -> "CC-CEDICT · traducido en el dispositivo"
                info.source == LookupSource.MACHINE -> "Traducción automática local"
                else -> null
            }
            if (note != null) content.addView(text(note, c.secondary, 12f).apply { setPadding(0, dp(8f), dp(6f), 0) })
        }

        val width = min(metrics.widthPixels - dp(24f), dp(300f))
        content.setOnTouchListener { _, ev -> if (ev.action == MotionEvent.ACTION_OUTSIDE) { dismiss(); true } else false }
        val existing = root
        if (existing != null && params != null) runCatching { wm.removeViewImmediate(existing) }
        val p = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // No enfocable (no roba el teclado) y no modal: lo de fuera sigue llegando a la app.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; title = "LinguaGloss word" }
        root = content; params = p; this.anchor = anchor; showingWord = word
        place(p, content, width)
        runCatching { wm.addView(content, p) }.onFailure { root = null; params = null }
    }

    private fun place(p: WindowManager.LayoutParams, content: View, width: Int) {
        val a = anchor ?: return
        content.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(metrics.heightPixels, View.MeasureSpec.AT_MOST),
        )
        val h = content.measuredHeight
        val gap = dp(6f)
        p.x = (a.centerX - width / 2).coerceIn(dp(8f), max(dp(8f), metrics.widthPixels - width - dp(8f)))
        // Encima de la palabra si cabe; si no, debajo.
        p.y = if (a.top - h - gap > dp(32f)) a.top - h - gap else min(a.bottom + gap, max(0, metrics.heightPixels - h - dp(8f)))
    }

    private fun reposition() {
        val r = root ?: return; val p = params ?: return
        place(p, r, p.width)
        runCatching { wm.updateViewLayout(r, p) }
    }

    private fun text(s: String, color: Int, sp: Float, bold: Boolean = false) = TextView(service).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun dismiss() {
        val r = root ?: return
        runCatching { wm.removeViewImmediate(r) }
        root = null; params = null; anchor = null; showingWord = null
        onDismiss?.invoke()
    }
}
