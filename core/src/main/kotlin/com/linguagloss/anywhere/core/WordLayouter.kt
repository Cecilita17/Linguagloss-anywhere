package com.linguagloss.anywhere.core

import kotlin.math.ceil
import kotlin.math.max

/** Unidad a maquetar: [base] en el centro, [top] (pinyin) arriba y [bottom] (glosa) abajo. */
data class InterUnit(
    val base: String,
    val top: String? = null,
    val bottom: String? = null,
    val type: UnitType = UnitType.WORD,
    /** Índice de palabra (−1 si no es palabra): todas las piezas de una palabra comparten índice. */
    val wordIndex: Int = -1,
    val breakBefore: Boolean = true,
) {
    val isNewline: Boolean get() = type == UnitType.NEWLINE
    val isSpace: Boolean get() = type == UnitType.SPACE
}

data class InterStyle(
    val baseSize: Float,
    val topSize: Float,
    val bottomSize: Float,
    /** Reservar fila de pinyin (si alguna unidad de la línea lo tiene). */
    val showTop: Boolean,
    /** Reservar fila de glosa (siempre que esté activada, para que no salte al llegar la glosa). */
    val showBottom: Boolean,
    val rtl: Boolean = false,
)

data class PlacedUnit(
    val unit: InterUnit,
    /** Celda: x y ancho; la celda mide max(palabra, pinyin, glosa) para que nada se solape. */
    val x: Float,
    val width: Float,
    val baseX: Float,
    val topX: Float,
    val bottomX: Float,
)

data class InterLine(
    val units: List<PlacedUnit>,
    val top: Float,
    val height: Float,
    val hasTop: Boolean,
    val hasBottom: Boolean,
    /** Líneas base (desde [top]) de cada fila. */
    val topBaseline: Float,
    val baseBaseline: Float,
    val bottomBaseline: Float,
)

data class InterLayout(val lines: List<InterLine>, val height: Int, val width: Float, val truncated: Boolean) {
    /** Unidad (palabra) en el punto (x, y) relativo al origen del bloque; solo palabras. */
    fun hitTest(x: Float, y: Float, slop: Float = 0f): PlacedUnit? {
        val line = lines.firstOrNull { y >= it.top - slop && y <= it.top + it.height + slop } ?: return null
        return line.units.firstOrNull { it.unit.type == UnitType.WORD && x >= it.x - slop && x <= it.x + it.width + slop }
    }

    /** Rectángulos (relativos al bloque) de todas las piezas de la palabra [wordIndex]. */
    fun rectsOf(wordIndex: Int): List<Box> = lines.flatMap { l ->
        l.units.filter { it.unit.wordIndex == wordIndex && it.unit.type == UnitType.WORD }
            .map { Box(it.x.toInt(), l.top.toInt(), ceil(it.x + it.width).toInt(), ceil(l.top + l.height).toInt()) }
    }

    /** Todas las palabras con sus rectángulos (para las regiones táctiles del modo diccionario). */
    fun wordRects(): List<Pair<Int, Box>> = lines.flatMap { l ->
        l.units.filter { it.unit.type == UnitType.WORD }
            .map { it.unit.wordIndex to Box(it.x.toInt(), l.top.toInt(), ceil(it.x + it.width).toInt(), ceil(l.top + l.height).toInt()) }
    }
}

/**
 * Maquetación interlineal alineada por PALABRAS. Cada unidad es una celda con hasta tres filas
 * (pinyin / palabra / glosa) que se mantienen juntas al saltar de línea. No se insertan espacios
 * entre caracteres de una misma palabra: la palabra se dibuja entera, centrada en su celda.
 * Solo se salta de línea entre unidades ([InterUnit.breakBefore]); una palabra más ancha que la
 * línea se parte en trozos que conservan su índice de palabra (se sigue seleccionando entera).
 * En RTL (árabe) las celdas se colocan de derecha a izquierda.
 */
class WordLayouter(private val metrics: RubyMetrics) {

    fun layout(units: List<InterUnit>, style: InterStyle, maxWidth: Float, maxLines: Int? = null): InterLayout {
        val pad = style.baseSize * 0.18f            // separación visual entre palabras con anotaciones
        val annotated = style.showTop || style.showBottom
        fun baseW(u: InterUnit) = metrics.width(u.base, style.baseSize)
        fun cellW(u: InterUnit): Float {
            if (u.isSpace) return if (annotated) max(baseW(u), pad) else baseW(u)
            val b = baseW(u)
            val t = if (style.showTop) u.top?.let { metrics.width(it, style.topSize) + pad } ?: 0f else 0f
            val g = if (style.showBottom) u.bottom?.let { metrics.width(it, style.bottomSize) + pad } ?: 0f else 0f
            return max(b, max(t, g))
        }

        // 1. Piezas: palabras demasiado anchas se parten por caracteres (conservan el índice).
        val pieces = ArrayList<InterUnit>()
        for (u in units) {
            if (!u.isNewline && !u.isSpace && cellW(u) > maxWidth && u.base.length > 1) pieces += split(u, style, maxWidth)
            else pieces += u
        }

        // 2. Grupos indivisibles: una unidad y las que no admiten salto antes (puntuación de cierre, espacios).
        val rows = ArrayList<MutableList<InterUnit>>()
        var cur = ArrayList<InterUnit>()
        var curW = 0f
        var i = 0
        while (i < pieces.size) {
            val u = pieces[i]
            if (u.isNewline) { rows += cur; cur = ArrayList(); curW = 0f; i++; continue }
            var j = i + 1
            while (j < pieces.size && !pieces[j].breakBefore && !pieces[j].isNewline) j++
            val group = pieces.subList(i, j)
            val visibleW = group.dropLastWhile { it.isSpace }.sumOf { cellW(it).toDouble() }.toFloat()
            val fullW = group.sumOf { cellW(it).toDouble() }.toFloat()
            if (cur.isNotEmpty() && curW + visibleW > maxWidth) {
                while (cur.isNotEmpty() && cur.last().isSpace) cur.removeAt(cur.size - 1)
                rows += cur; cur = ArrayList(); curW = 0f
            }
            for (g in group) if (!(cur.isEmpty() && g.isSpace)) cur += g
            curW += if (cur.isEmpty()) 0f else fullW
            i = j
        }
        while (cur.isNotEmpty() && cur.last().isSpace) cur.removeAt(cur.size - 1)
        if (cur.isNotEmpty() || rows.isEmpty()) rows += cur

        // 3. Límite de líneas con elipsis.
        var truncated = false
        var finalRows: List<MutableList<InterUnit>> = rows
        if (maxLines != null && rows.size > maxLines) {
            truncated = true
            finalRows = rows.take(maxOf(1, maxLines)).map { it.toMutableList() }
            val last = finalRows.last()
            val ell = InterUnit("…", type = UnitType.PUNCT, breakBefore = false)
            while (last.isNotEmpty() && last.sumOf { cellW(it).toDouble() } + cellW(ell) > maxWidth) last.removeAt(last.size - 1)
            last += ell
        }

        // 4. Posiciones.
        val topAsc = metrics.ascent(style.topSize); val topDesc = metrics.descent(style.topSize)
        val baseAsc = metrics.ascent(style.baseSize); val baseDesc = metrics.descent(style.baseSize)
        val botAsc = metrics.ascent(style.bottomSize); val botDesc = metrics.descent(style.bottomSize)
        val lineGap = style.baseSize * if (annotated) 0.22f else 0.08f
        val lines = ArrayList<InterLine>()
        var y = 0f
        var widest = 0f
        for (row in finalRows) {
            val hasTop = style.showTop && row.any { !it.top.isNullOrEmpty() }
            val hasBottom = style.showBottom && row.any { it.type == UnitType.WORD }
            val topBlock = if (hasTop) topAsc + topDesc * 0.6f else 0f
            val bottomBlock = if (hasBottom) botAsc + botDesc else 0f
            val h = topBlock + baseAsc + baseDesc + bottomBlock
            val placed = ArrayList<PlacedUnit>()
            var x = 0f
            for (u in row) {
                val w = cellW(u)
                val bw = baseW(u)
                val tw = if (hasTop) u.top?.let { metrics.width(it, style.topSize) } ?: 0f else 0f
                val gw = if (hasBottom) u.bottom?.let { metrics.width(it, style.bottomSize) } ?: 0f else 0f
                val centered = annotated && !u.isSpace
                placed += PlacedUnit(u, x, w, if (centered) x + (w - bw) / 2f else x, x + (w - tw) / 2f, x + (w - gw) / 2f)
                x += w
            }
            widest = max(widest, x)
            val final = if (style.rtl) placed.map { p ->
                fun m(v: Float, width: Float) = maxWidth - v - width
                p.copy(
                    x = m(p.x, p.width),
                    baseX = m(p.baseX, metrics.width(p.unit.base, style.baseSize)),
                    topX = m(p.topX, if (hasTop) p.unit.top?.let { metrics.width(it, style.topSize) } ?: 0f else 0f),
                    bottomX = m(p.bottomX, if (hasBottom) p.unit.bottom?.let { metrics.width(it, style.bottomSize) } ?: 0f else 0f),
                )
            } else placed
            lines += InterLine(final, y, h, hasTop, hasBottom, topAsc, topBlock + baseAsc, topBlock + baseAsc + baseDesc + botAsc)
            y += h + lineGap
        }
        val total = if (lines.isEmpty()) 0 else ceil(lines.last().top + lines.last().height).toInt()
        return InterLayout(lines, total, if (style.rtl) maxWidth else widest, truncated)
    }

    private fun split(u: InterUnit, style: InterStyle, maxWidth: Float): List<InterUnit> {
        val out = ArrayList<InterUnit>()
        val sb = StringBuilder()
        var first = true
        var k = 0
        while (k < u.base.length) {
            val cp = u.base.codePointAt(k)
            val ch = String(Character.toChars(cp))
            if (sb.isNotEmpty() && metrics.width(sb.toString() + ch, style.baseSize) > maxWidth) {
                out += u.copy(base = sb.toString(), top = if (first) u.top else null, bottom = if (first) u.bottom else null,
                    breakBefore = if (first) u.breakBefore else true)
                sb.clear(); first = false
            }
            sb.append(ch)
            k += ch.length
        }
        if (sb.isNotEmpty()) out += u.copy(base = sb.toString(), top = if (first) u.top else null, bottom = if (first) u.bottom else null,
            breakBefore = if (first) u.breakBefore else true)
        // Las anotaciones de una palabra partida pueden ser más anchas que el trozo: se recortan al dibujar.
        return out
    }
}
