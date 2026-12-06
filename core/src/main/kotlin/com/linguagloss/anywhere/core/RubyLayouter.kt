package com.linguagloss.anywhere.core

import kotlin.math.ceil
import kotlin.math.max

/** Métricas de texto (en la app: Paint). */
interface RubyMetrics {
    fun width(text: String, sizePx: Float): Float
    fun ascent(sizePx: Float): Float
    fun descent(sizePx: Float): Float
}

data class PlacedToken(
    val token: RubyToken,
    /** Origen X de la celda; la celda mide max(ancho del carácter, ancho del pinyin). */
    val cellX: Float,
    val cellWidth: Float,
    val baseX: Float,
    val rubyX: Float,
)

data class RubyLine(
    val tokens: List<PlacedToken>,
    val top: Float,
    val height: Float,
    val hasRuby: Boolean,
    /** Línea base (desde top) del pinyin y de los caracteres. */
    val rubyBaseline: Float,
    val baseBaseline: Float,
)

data class RubyLayout(val lines: List<RubyLine>, val height: Int, val truncated: Boolean)

/**
 * Coloca fichas con pinyin encima, ajustando líneas a un ancho. Cada celda mide el
 * máximo entre carácter y pinyin para que nunca se solapen; el carácter se centra
 * bajo su pinyin. La puntuación de cierre no abre línea.
 */
class RubyLayouter(private val metrics: RubyMetrics) {

    fun layout(
        tokens: List<RubyToken>,
        baseSizePx: Float,
        rubySizePx: Float,
        maxWidth: Float,
        maxLines: Int? = null,
    ): RubyLayout {
        val lineGap = baseSizePx * 0.08f
        val rows = ArrayList<MutableList<RubyToken>>()
        var cur = ArrayList<RubyToken>()
        var curW = 0f
        val queue = ArrayDeque(tokens)
        while (queue.isNotEmpty()) {
            val t = queue.removeFirst()
            if (t.isNewline) { rows += cur; cur = ArrayList(); curW = 0f; continue }
            val w = cellWidth(t, baseSizePx, rubySizePx, trimTrailing = true)
            if (cur.isNotEmpty() && curW + w > maxWidth) {
                // Kinsoku: la puntuación de cierre arrastra la ficha anterior a la nueva línea.
                var carry: RubyToken? = null
                if (PinyinConverter.isClosingPunctuation(t.base) && cur.size >= 2 &&
                    !PinyinConverter.isClosingPunctuation(cur.last().base)
                ) carry = cur.removeAt(cur.size - 1)
                rows += cur
                cur = ArrayList(); curW = 0f
                if (carry != null) { cur += carry; curW += cellWidth(carry, baseSizePx, rubySizePx, false) }
            }
            cur += t
            curW += cellWidth(t, baseSizePx, rubySizePx, trimTrailing = false)
        }
        if (cur.isNotEmpty() || rows.isEmpty()) rows += cur

        var truncated = false
        var finalRows: List<MutableList<RubyToken>> = rows
        if (maxLines != null && rows.size > maxLines) {
            truncated = true
            finalRows = rows.take(maxLines).map { it.toMutableList() }
            val last = finalRows.last()
            val ell = RubyToken("…", null)
            val ellW = cellWidth(ell, baseSizePx, rubySizePx, false)
            while (last.isNotEmpty() && last.sumOf { cellWidth(it, baseSizePx, rubySizePx, false).toDouble() } + ellW > maxWidth) {
                last.removeAt(last.size - 1)
            }
            last += ell
        }

        val rubyAscent = metrics.ascent(rubySizePx)
        val rubyDescent = metrics.descent(rubySizePx)
        val baseAscent = metrics.ascent(baseSizePx)
        val baseDescent = metrics.descent(baseSizePx)
        val lines = ArrayList<RubyLine>()
        var y = 0f
        for (row in finalRows) {
            val hasRuby = row.any { it.ruby != null }
            val rubyBlock = if (hasRuby) rubyAscent + rubyDescent * 0.5f else 0f
            val h = rubyBlock + baseAscent + baseDescent
            val placed = ArrayList<PlacedToken>()
            var x = 0f
            for (t in row) {
                val cw = cellWidth(t, baseSizePx, rubySizePx, false)
                val bw = metrics.width(t.base, baseSizePx)
                val rw = t.ruby?.let { metrics.width(it, rubySizePx) } ?: 0f
                val baseX = if (t.ruby != null) x + (cw - bw) / 2f else x
                val rubyX = x + (cw - rw) / 2f
                placed += PlacedToken(t, x, cw, baseX, rubyX)
                x += cw
            }
            lines += RubyLine(placed, y, h, hasRuby, rubyAscent, rubyBlock + baseAscent)
            y += h + lineGap
        }
        val total = if (lines.isEmpty()) 0 else ceil(lines.last().top + lines.last().height).toInt()
        return RubyLayout(lines, total, truncated)
    }

    private fun cellWidth(t: RubyToken, base: Float, ruby: Float, trimTrailing: Boolean): Float {
        val text = if (trimTrailing) t.base.trimEnd() else t.base
        val bw = metrics.width(text, base)
        val rw = t.ruby?.let { metrics.width(it, ruby) + base * 0.06f } ?: 0f
        return max(bw, rw)
    }
}
