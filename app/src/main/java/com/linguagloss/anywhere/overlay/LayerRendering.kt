package com.linguagloss.anywhere.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import com.linguagloss.anywhere.core.BubblePalette
import com.linguagloss.anywhere.core.Layer
import com.linguagloss.anywhere.core.LayerKind
import com.linguagloss.anywhere.core.LayerMeasurer
import com.linguagloss.anywhere.core.PinyinConverter
import com.linguagloss.anywhere.core.RubyLayout
import com.linguagloss.anywhere.core.RubyLayouter
import com.linguagloss.anywhere.core.RubyMetrics
import com.linguagloss.anywhere.core.RubyToken

/** Proporciones de las capas respecto al tamaño base del texto objetivo. */
object LayerStyle {
    const val SPANISH_RATIO = 0.8f
    const val PINYIN_RATIO = 0.55f
}

internal fun buildLayout(text: String, paint: TextPaint, width: Int, maxLines: Int?): StaticLayout {
    val b = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxOf(1, width))
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)       // respeta RTL: se alinea al inicio del párrafo
        .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .setIncludePad(false)
        .setLineSpacing(0f, 1f)
    if (maxLines != null) b.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
    return b.build()
}

private class PaintMetrics(private val paint: TextPaint) : RubyMetrics {
    override fun width(text: String, sizePx: Float): Float { paint.textSize = sizePx; return paint.measureText(text) }
    override fun ascent(sizePx: Float): Float { paint.textSize = sizePx; return -paint.fontMetrics.ascent }
    override fun descent(sizePx: Float): Float { paint.textSize = sizePx; return paint.fontMetrics.descent }
}

/**
 * Mide capas con StaticLayout (texto normal / español) o con RubyLayouter (pinyin).
 * No es seguro entre hilos: usar una instancia por hilo.
 */
class AndroidLayerMeasurer : LayerMeasurer {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val ruby = RubyLayouter(PaintMetrics(paint))
    private var tokenText: String? = null
    private var tokens: List<RubyToken> = emptyList()

    fun tokens(text: String): List<RubyToken> {
        if (text != tokenText) { tokens = PinyinConverter.tokens(text); tokenText = text }
        return tokens
    }

    fun rubyLayout(text: String, sizePx: Float, width: Int, maxLines: Int?): RubyLayout =
        ruby.layout(tokens(text), sizePx, sizePx * LayerStyle.PINYIN_RATIO, width.toFloat(), maxLines)

    override fun height(layer: Layer, sizePx: Float, widthPx: Int): Int = when (layer.kind) {
        LayerKind.TARGET_RUBY -> rubyLayout(layer.text, sizePx, widthPx, null).height
        LayerKind.SPANISH -> staticHeight(layer.text, sizePx * LayerStyle.SPANISH_RATIO, widthPx)
        LayerKind.TARGET -> staticHeight(layer.text, sizePx, widthPx)
    }

    override fun lineHeight(layer: Layer, sizePx: Float): Int {
        paint.textSize = if (layer.kind == LayerKind.SPANISH) sizePx * LayerStyle.SPANISH_RATIO else sizePx
        val fm = paint.fontMetricsInt
        var h = fm.descent - fm.ascent
        if (layer.kind == LayerKind.TARGET_RUBY) {
            paint.textSize = sizePx * LayerStyle.PINYIN_RATIO
            h += (-paint.fontMetrics.ascent + paint.fontMetrics.descent * 0.5f).toInt()
        }
        return h
    }

    private fun staticHeight(text: String, sizePx: Float, width: Int): Int {
        paint.textSize = sizePx
        return buildLayout(text, paint, width, null).height
    }
}

/** Una capa ya medida y lista para pintar. */
sealed class Block(val height: Int) {
    abstract fun draw(canvas: Canvas)
}

class TextBlock(private val layout: StaticLayout) : Block(layout.height) {
    override fun draw(canvas: Canvas) = layout.draw(canvas)
}

class RubyBlock(
    private val layout: RubyLayout,
    private val basePaint: TextPaint,
    private val rubyPaint: TextPaint,
) : Block(layout.height) {
    override fun draw(canvas: Canvas) {
        for (line in layout.lines) {
            for (p in line.tokens) {
                val ruby = p.token.ruby
                if (ruby != null) canvas.drawText(ruby, p.rubyX, line.top + line.rubyBaseline, rubyPaint)
                canvas.drawText(p.token.base, p.baseX, line.top + line.baseBaseline, basePaint)
            }
        }
    }
}

/** Crea los bloques de una pila de capas con un tamaño y ancho concretos. */
object LayerBlocks {
    fun build(
        layers: List<Layer>, sizePx: Float, width: Int, maxLines: Int?,
        palette: BubblePalette, measurer: AndroidLayerMeasurer,
    ): List<Block> = layers.mapIndexed { i, layer ->
        val lines = if (i == 0) maxLines else null
        when (layer.kind) {
            LayerKind.TARGET_RUBY -> {
                val base = textPaint(sizePx, palette.text)
                val ruby = textPaint(sizePx * LayerStyle.PINYIN_RATIO, palette.pinyin)
                RubyBlock(measurer.rubyLayout(layer.text, sizePx, width, lines), base, ruby)
            }
            LayerKind.SPANISH ->
                TextBlock(buildLayout(layer.text, textPaint(sizePx * LayerStyle.SPANISH_RATIO, palette.dimText), width, lines))
            LayerKind.TARGET -> TextBlock(buildLayout(layer.text, textPaint(sizePx, palette.text), width, lines))
        }
    }

    private fun textPaint(size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color }
}
