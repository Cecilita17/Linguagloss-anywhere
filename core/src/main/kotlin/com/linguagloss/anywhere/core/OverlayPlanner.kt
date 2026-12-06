package com.linguagloss.anywhere.core

/** Mide texto sin depender de Android (en la app se implementa con StaticLayout). */
interface TextMeasurer {
    /** Alto en px que ocupa [text] a [sizePx] dentro de [widthPx]. */
    fun height(text: String, sizePx: Float, widthPx: Int): Int
    /** Alto de una línea a [sizePx]. */
    fun lineHeight(sizePx: Float): Int
}

data class OverlayPlan(
    /** Área que se pinta con el color de la burbuja (el texto original). */
    val fill: Box,
    /** Área donde se dibuja el texto traducido (dentro de [fill]). */
    val textBox: Box,
    val sizePx: Float,
    val showOriginal: Boolean,
    val originalSizePx: Float,
    /** Líneas máximas permitidas; null = sin límite. Si no es null, el texto se recorta con "…". */
    val maxLines: Int?,
    val truncated: Boolean,
    /** Zonas que no se deben pintar (hora, ticks). */
    val clipOut: List<Box>,
)

/**
 * Decide cómo caben una traducción (y opcionalmente el original) dentro de los
 * límites del texto original. Nunca excede [ChatMessage.bounds]: si no cabe ni
 * una línea, devuelve null y el mensaje queda en su estado original.
 */
class OverlayPlanner(private val measurer: TextMeasurer, private val density: Float = 3f) {

    fun plan(
        message: ChatMessage,
        translated: String,
        baseSizePx: Float,
        bilingual: Boolean,
        minRatio: Float = 0.65f,
        minAbsoluteSizePx: Float = 10f * density,
    ): OverlayPlan? {
        val bounds = message.bounds
        if (bounds.isEmpty || translated.isBlank()) return null

        val textBox = reserveAvoid(bounds, message.avoid) ?: return null
        val width = textBox.width
        if (width <= 0) return null

        val minSize = maxOf(baseSizePx * minRatio, minAbsoluteSizePx).coerceAtMost(baseSizePx)
        val clip = message.avoid.filter { it.intersects(bounds) }

        // Bilingüe: traducción + original reducido, solo si caben sin recortar.
        if (bilingual) {
            val bilingualMin = maxOf(baseSizePx * 0.8f, minSize).coerceAtMost(baseSizePx)
            var s = baseSizePx
            while (s >= bilingualMin - 0.01f) {
                val os = s * 0.75f
                val h = measurer.height(translated, s, width) +
                    measurer.height(message.text, os, width)
                if (h <= textBox.height) {
                    return OverlayPlan(bounds, textBox, s, true, os, null, false, clip)
                }
                s *= 0.94f
            }
        }

        var s = baseSizePx
        while (s >= minSize - 0.01f) {
            if (measurer.height(translated, s, width) <= textBox.height) {
                return OverlayPlan(bounds, textBox, s, false, 0f, null, false, clip)
            }
            s *= 0.94f
        }

        // No cabe ni al tamaño mínimo: versión limitada con elipsis.
        val lines = textBox.height / maxOf(1, measurer.lineHeight(minSize))
        if (lines < 1) return null
        return OverlayPlan(bounds, textBox, minSize, false, 0f, lines, true, clip)
    }

    /**
     * Si la hora/ticks se solapan con el área del texto, reduce el ancho (si están
     * a la derecha) o el alto (si están debajo) para no taparlos.
     */
    private fun reserveAvoid(bounds: Box, avoid: List<Box>): Box? {
        var right = bounds.right
        var bottom = bounds.bottom
        val gap = (2 * density).toInt()
        for (a in avoid) {
            if (!a.intersects(bounds)) continue
            if (a.left > bounds.left + bounds.width * 0.35f) {
                right = minOf(right, a.left - gap)
            } else if (a.top > bounds.top + bounds.height * 0.5f) {
                bottom = minOf(bottom, a.top - gap)
            }
        }
        val box = Box(bounds.left, bounds.top, right, bottom)
        return if (box.isEmpty) null else box
    }
}
