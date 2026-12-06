package com.linguagloss.anywhere.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.linguagloss.anywhere.core.Layer
import com.linguagloss.anywhere.core.BubblePalette
import com.linguagloss.anywhere.core.Side

/** Dibuja una pila de capas (pinyin / caracteres / español) a todo el ancho disponible. */
class LayersView(
    context: Context,
    private val layers: List<Layer>,
    private val palette: BubblePalette,
    private val sizePx: Float,
) : View(context) {
    private val measurer = AndroidLayerMeasurer()
    private val gap = (4 * resources.displayMetrics.density).toInt()
    private var blocks: List<Block> = emptyList()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val inner = maxOf(1, w - paddingLeft - paddingRight)
        blocks = LayerBlocks.build(layers, sizePx, inner, null, palette, measurer)
        val h = blocks.sumOf { it.height } + gap * maxOf(0, blocks.size - 1) + paddingTop + paddingBottom
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(paddingLeft.toFloat(), paddingTop.toFloat())
        for (b in blocks) { b.draw(canvas); canvas.translate(0f, (b.height + gap).toFloat()) }
    }
}

/**
 * Contenido del lector ampliado: todos los mensajes visibles con sus capas completas.
 * [update] reconstruye las tarjetas conservando la posición de desplazamiento.
 */
class ReaderPanel(private val context: Context, private val dark: Boolean) {
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = (v * density).toInt()
    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12f), dp(4f), dp(12f), dp(12f)) }
    val scroll = ScrollView(context).apply { addView(list) }
    private val emptyText = TextView(context)

    fun update(entries: List<ReaderEntry>, theme: BubbleTheme, fontScale: Float) {
        val keep = scroll.scrollY
        list.removeAllViews()
        if (entries.isEmpty()) {
            emptyText.text = "Aún no hay mensajes traducidos en pantalla."
            emptyText.setTextColor(if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt())
            emptyText.setPadding(dp(8f), dp(16f), dp(8f), dp(16f))
            list.addView(emptyText)
            return
        }
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f * fontScale, context.resources.displayMetrics)
        for (e in entries) {
            val palette = theme.palette(e.side)
            val card = LayersView(context, e.layers, palette, size).apply {
                setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                background = GradientDrawable().apply { cornerRadius = dp(14f).toFloat(); setColor(palette.fill) }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8f); if (e.side == Side.SENT) marginStart = dp(24f) else marginEnd = dp(24f) }
            }
            list.addView(card)
        }
        scroll.post { scroll.scrollTo(0, keep) }
    }
}
