package com.linguagloss.anywhere.core

/** Colores ARGB (Int) de una burbuja y del texto que se dibuja encima. */
data class BubblePalette(val fill: Int, val text: Int, val dimText: Int, val pinyin: Int)

/**
 * Lógica pura de colores del overlay: elegir el color de burbuja a partir de unos pocos
 * píxeles muestreados y derivar el color del texto por luminancia. No guarda imágenes.
 */
object BubbleColors {
    private const val LIGHT_TEXT = 0xFFE9EDEF.toInt()
    private const val DARK_TEXT = 0xFF111B21.toInt()

    /** Colores de respaldo (WhatsApp estándar) cuando no hay muestreo. */
    fun fallbackFill(side: Side, dark: Boolean): Int = when {
        dark && side == Side.SENT -> 0xFF005C4B.toInt()
        dark -> 0xFF202C33.toInt()
        side == Side.SENT -> 0xFFD9FDD3.toInt()
        else -> 0xFFFFFFFF.toInt()
    }

    fun luminance(argb: Int): Double {
        fun lin(c: Int): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin((argb shr 16) and 0xFF) + 0.7152 * lin((argb shr 8) and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }

    fun isDarkColor(argb: Int): Boolean = luminance(argb) < 0.30

    fun palette(fill: Int): BubblePalette {
        val dark = isDarkColor(fill)
        return BubblePalette(
            fill = fill or 0xFF000000.toInt(),
            text = if (dark) LIGHT_TEXT else DARK_TEXT,
            dimText = if (dark) 0xFFA9BBC3.toInt() else 0xFF54656F.toInt(),
            pinyin = if (dark) 0xFFB6C5CC.toInt() else 0xFF4A5A63.toInt(),
        )
    }

    /**
     * Color más frecuente (cuantizado) entre las muestras. Se ignoran las transparentes y el
     * negro puro (captura bloqueada por FLAG_SECURE). Exige que al menos el 40 % coincida;
     * si no, devuelve null y se usa el color de respaldo.
     */
    fun pick(samples: IntArray): Int? {
        if (samples.isEmpty()) return null
        val counts = HashMap<Int, Int>()
        val sums = HashMap<Int, LongArray>()
        var valid = 0
        for (c in samples) {
            val a = (c ushr 24) and 0xFF
            val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
            if (a < 200 || (r < 6 && g < 6 && b < 6)) continue
            valid++
            val q = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
            counts[q] = (counts[q] ?: 0) + 1
            val acc = sums.getOrPut(q) { LongArray(3) }
            acc[0] += r.toLong(); acc[1] += g.toLong(); acc[2] += b.toLong()
        }
        if (valid == 0) return null
        val best = counts.maxByOrNull { it.value } ?: return null
        if (best.value < minOf(samples.size, maxOf(2, Math.ceil(samples.size * 0.4).toInt()))) return null
        val acc = sums.getValue(best.key); val n = best.value
        return (0xFF shl 24) or ((acc[0] / n).toInt() shl 16) or ((acc[1] / n).toInt() shl 8) or (acc[2] / n).toInt()
    }
}
