package com.linguagloss.anywhere.overlay

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import com.linguagloss.anywhere.core.BubblePalette
import com.linguagloss.anywhere.core.InterLayout
import com.linguagloss.anywhere.core.InterStyle
import com.linguagloss.anywhere.core.InterUnit
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.LanguageTools
import com.linguagloss.anywhere.core.Layer
import com.linguagloss.anywhere.core.LayerKind
import com.linguagloss.anywhere.core.LayerMeasurer
import com.linguagloss.anywhere.core.RubyMetrics
import com.linguagloss.anywhere.core.TextClassifier
import com.linguagloss.anywhere.core.UnitType
import com.linguagloss.anywhere.core.WordLayouter

/** Proporciones de las capas respecto al tamaño base del texto objetivo. */
object LayerStyle {
    const val SPANISH_RATIO = 0.8f
    const val PINYIN_RATIO = 0.55f
    const val GLOSS_RATIO = 0.58f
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

/** Glosas breves por palabra (fila inferior). Devuelve null si aún no está calculada (y la solicita). */
fun interface GlossSource {
    fun gloss(word: String, lang: Lang, sentence: String, pinyinNumeric: String?): String?
}

/** Palabra tocable: dónde está (pantalla) y con qué contexto se consulta. */
data class WordHit(
    val box: com.linguagloss.anywhere.core.Box,
    /** Identifica la palabra dentro de la capa (todas las piezas de una palabra partida comparten grupo). */
    val group: String,
    val word: String,
    val wordIndex: Int,
    val lang: Lang,
    val sentence: String,
    val pinyinNumeric: String?,
    val spanishSentence: String?,
)

/** Texto analizado: unidades listas para maquetar + datos por palabra (índice = wordIndex). */
class Analyzed(val units: List<InterUnit>, val words: List<String>, val pinyinNumeric: List<String?>)

/**
 * Prepara las unidades de una capa: segmentación por palabras (todas las lenguas), pinyin por
 * palabra (chino) y glosa por palabra. Separado del dibujo y de la consulta de diccionario.
 */
class UnitSource(private val tools: () -> LanguageTools, private val glosses: GlossSource?) {
    fun analyze(text: String, lang: Lang, pinyin: Boolean, gloss: Boolean): Analyzed {
        val t = tools()
        val lex = t.units(text, lang)
        val numeric = if (pinyin || gloss) t.pinyinNumeric(text, lex) else lex.map { null }
        val display = if (pinyin) t.pinyin(text, lex) else lex.map { null }
        val words = ArrayList<String>(); val wordPinyin = ArrayList<String?>()
        val units = lex.mapIndexed { i, u ->
            if (u.isWord) { words += u.text; wordPinyin += numeric[i] }
            val g = if (gloss && u.isWord) glosses?.gloss(u.text, lang, text, numeric[i]) else null
            InterUnit(u.text, display[i], g, u.type, u.wordIndex, u.breakBefore)
        }
        return Analyzed(units, words, wordPinyin)
    }
}

/** Mide capas: interlineal por palabras (texto objetivo) o StaticLayout (traducción al español). Una instancia por hilo. */
class AndroidLayerMeasurer(val source: UnitSource) : LayerMeasurer {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val layouter = WordLayouter(PaintMetrics(paint))

    fun style(layer: Layer, sizePx: Float, text: String) = InterStyle(
        baseSize = sizePx,
        topSize = sizePx * LayerStyle.PINYIN_RATIO,
        bottomSize = sizePx * LayerStyle.GLOSS_RATIO,
        showTop = layer.kind == LayerKind.TARGET_RUBY,
        showBottom = layer.wordGloss,
        rtl = (layer.lang?.rtl == true) || TextClassifier.isRtl(text),
    )

    fun analyze(layer: Layer): Analyzed =
        source.analyze(layer.text, layer.lang ?: Lang.ENGLISH, layer.kind == LayerKind.TARGET_RUBY, layer.wordGloss)

    fun interLayout(layer: Layer, analyzed: Analyzed, sizePx: Float, width: Int, maxLines: Int?): InterLayout =
        layouter.layout(analyzed.units, style(layer, sizePx, layer.text), width.toFloat(), maxLines)

    override fun height(layer: Layer, sizePx: Float, widthPx: Int): Int = when (layer.kind) {
        LayerKind.SPANISH -> staticHeight(layer.text, sizePx * LayerStyle.SPANISH_RATIO, widthPx)
        else -> interLayout(layer, analyze(layer), sizePx, widthPx, null).height
    }

    override fun lineHeight(layer: Layer, sizePx: Float): Int {
        paint.textSize = if (layer.kind == LayerKind.SPANISH) sizePx * LayerStyle.SPANISH_RATIO else sizePx
        var h = paint.fontMetrics.let { it.descent - it.ascent }
        if (layer.kind == LayerKind.TARGET_RUBY) { paint.textSize = sizePx * LayerStyle.PINYIN_RATIO; h += paint.fontMetrics.let { -it.ascent + it.descent * 0.6f } }
        if (layer.wordGloss) { paint.textSize = sizePx * LayerStyle.GLOSS_RATIO; h += paint.fontMetrics.let { it.descent - it.ascent } }
        return h.toInt() + 1
    }

    private fun staticHeight(text: String, sizePx: Float, width: Int): Int {
        paint.textSize = sizePx
        return buildLayout(text, paint, width, null).height
    }
}

/** Una capa ya medida y lista para pintar. */
sealed class Block(val height: Int) {
    abstract val contentWidth: Float
    abstract fun draw(canvas: Canvas)
    /** Resalta la palabra [wordIndex] (solo bloques interlineales). */
    open fun drawHighlight(canvas: Canvas, wordIndex: Int, paint: Paint) {}
}

class TextBlock(private val layout: StaticLayout) : Block(layout.height) {
    override val contentWidth: Float
        get() = (0 until layout.lineCount).maxOfOrNull {
            if (layout.getParagraphDirection(it) < 0) layout.width.toFloat() else layout.getLineRight(it)
        } ?: 0f
    override fun draw(canvas: Canvas) = layout.draw(canvas)
}

/** Texto objetivo palabra por palabra: pinyin arriba, palabra, glosa abajo. */
class InterBlock(
    val layout: InterLayout,
    val analyzed: Analyzed,
    val layer: Layer,
    private val basePaint: TextPaint,
    private val topPaint: TextPaint,
    private val bottomPaint: TextPaint,
) : Block(layout.height) {
    override val contentWidth get() = layout.width
    private val rect = RectF()

    override fun draw(canvas: Canvas) {
        for (line in layout.lines) {
            for (p in line.units) {
                val u = p.unit
                if (u.type == UnitType.SPACE || u.type == UnitType.NEWLINE) continue
                if (line.hasTop && !u.top.isNullOrEmpty()) canvas.drawText(u.top!!, p.topX, line.top + line.topBaseline, topPaint)
                canvas.drawText(u.base, p.baseX, line.top + line.baseBaseline, basePaint)
                if (line.hasBottom && !u.bottom.isNullOrEmpty()) canvas.drawText(u.bottom!!, p.bottomX, line.top + line.bottomBaseline, bottomPaint)
            }
        }
    }

    override fun drawHighlight(canvas: Canvas, wordIndex: Int, paint: Paint) {
        val r = basePaint.textSize * 0.18f
        for (b in layout.rectsOf(wordIndex)) {
            rect.set(b.left.toFloat() - r * 0.5f, b.top.toFloat(), b.right.toFloat() + r * 0.5f, b.bottom.toFloat())
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }

    /** Palabras con su rectángulo relativo al bloque. */
    fun wordRects() = layout.wordRects()
}

/** Crea los bloques de una pila de capas con un tamaño y ancho concretos. */
object LayerBlocks {
    fun build(
        layers: List<Layer>, sizePx: Float, width: Int, maxLines: Int?,
        palette: BubblePalette, measurer: AndroidLayerMeasurer,
    ): List<Block> = layers.mapIndexed { i, layer ->
        val lines = if (i == 0) maxLines else null
        when (layer.kind) {
            LayerKind.SPANISH ->
                TextBlock(buildLayout(layer.text, textPaint(sizePx * LayerStyle.SPANISH_RATIO, palette.dimText), width, lines))
            else -> {
                val analyzed = measurer.analyze(layer)
                InterBlock(
                    measurer.interLayout(layer, analyzed, sizePx, width, lines), analyzed, layer,
                    textPaint(sizePx, palette.text),
                    textPaint(sizePx * LayerStyle.PINYIN_RATIO, palette.pinyin),
                    textPaint(sizePx * LayerStyle.GLOSS_RATIO, palette.dimText),
                )
            }
        }
    }

    /** Palabras tocables de una pila de bloques dibujada en (left, top) de pantalla. */
    fun hits(blocks: List<Block>, left: Int, top: Int, gap: Int, spanishSentence: String?, prefix: String = ""): List<WordHit> {
        val out = ArrayList<WordHit>()
        var y = top
        for ((bi, b) in blocks.withIndex()) {
            if (b is InterBlock) {
                val lang = b.layer.lang ?: Lang.ENGLISH
                for ((wi, r) in b.wordRects()) {
                    val word = b.analyzed.words.getOrNull(wi) ?: continue
                    out += WordHit(
                        com.linguagloss.anywhere.core.Box(r.left + left, r.top + y, r.right + left, r.bottom + y),
                        "$prefix:$bi:$wi", word, wi, lang, b.layer.text, b.analyzed.pinyinNumeric.getOrNull(wi), spanishSentence,
                    )
                }
            }
            y += b.height + gap
        }
        return out
    }

    private fun textPaint(size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color }
}
