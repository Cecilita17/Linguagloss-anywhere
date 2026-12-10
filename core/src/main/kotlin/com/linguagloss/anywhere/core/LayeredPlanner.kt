package com.linguagloss.anywhere.core

enum class LayerKind { TARGET, TARGET_RUBY, SPANISH }

/**
 * Capa de contenido apilada dentro de la burbuja: de arriba abajo, [TARGET_RUBY]/[TARGET] y luego [SPANISH].
 * [TARGET_RUBY] = con fila de pinyin por palabra; [wordGloss] = con fila de traducción por palabra.
 */
data class Layer(val kind: LayerKind, val text: String, val lang: Lang? = null, val wordGloss: Boolean = false) {
    val annotated: Boolean get() = kind == LayerKind.TARGET_RUBY || wordGloss
}

/** Mide capas (en la app con StaticLayout / RubyLayouter; en tests con un medidor simulado). */
interface LayerMeasurer {
    fun height(layer: Layer, sizePx: Float, widthPx: Int): Int
    fun lineHeight(layer: Layer, sizePx: Float): Int
}

data class LayeredPlan(
    val fill: Box,
    val textBox: Box,
    val layers: List<Layer>,
    val sizePx: Float,
    val gapPx: Int,
    val maxLines: Int?,
    /** El texto objetivo se recorta con «…» (la traducción completa está en el modo lector). */
    val truncated: Boolean,
    /** Se quitaron capas pedidas (español/pinyin) por falta de espacio. */
    val droppedLayers: Boolean,
    val clipOut: List<Box>,
) {
    /** ¿Hay más contenido disponible en el modo lector ampliado? */
    val hasMore: Boolean get() = truncated || droppedLayers
}

/**
 * Decide cuántas capas caben dentro de los límites del texto original. Nunca se
 * sale de [ChatMessage.bounds] (no se puede cambiar la altura de la burbuja de
 * WhatsApp ni invadir otros mensajes). Orden de degradación: reducir letra hasta
 * [minRatio]; quitar español; quitar pinyin; recortar con elipsis.
 */
class LayeredPlanner(private val measurer: LayerMeasurer, private val density: Float = 3f) {

    fun plan(
        message: ChatMessage,
        wanted: List<Layer>,
        baseSizePx: Float,
        minRatio: Float = 0.75f,
        minAbsoluteSizePx: Float = 11f * density,
        /** Mensaje ya escrito en el idioma de aprendizaje: la traducción al español es lo último que se quita. */
        preferSpanish: Boolean = false,
    ): LayeredPlan? {
        val bounds = message.bounds
        if (bounds.isEmpty || wanted.isEmpty()) return null
        val textBox = reserveAvoid(bounds, message.avoid) ?: return null
        val width = textBox.width
        val gap = (2 * density).toInt()
        val clip = message.avoid.filter { it.intersects(bounds) }
        val minSize = maxOf(baseSizePx * minRatio, minAbsoluteSizePx).coerceAtMost(baseSizePx)

        val variants = variants(wanted, preferSpanish)

        for (variant in variants) {
            var s = baseSizePx
            while (s >= minSize - 0.01f) {
                if (stackHeight(variant, s, width, gap) <= textBox.height) {
                    return LayeredPlan(bounds, textBox, variant, s, gap, null, false, variant != wanted, clip)
                }
                s *= 0.94f
            }
        }

        // Ni siquiera el texto objetivo solo cabe: versión limitada con elipsis.
        val last = variants.last().take(1)
        val lines = textBox.height / maxOf(1, measurer.lineHeight(last.first(), minSize))
        if (lines < 1) return null
        return LayeredPlan(bounds, textBox, last, minSize, gap, lines, true, last != wanted, clip)
    }

    /** Orden de degradación: normal = quitar español → glosas → pinyin; mensajes en el idioma de aprendizaje = glosas → pinyin → español. */
    fun variants(wanted: List<Layer>, preferSpanish: Boolean = false): List<List<Layer>> {
        val dropSpanish = { l: List<Layer> -> l.filter { it.kind != LayerKind.SPANISH } }
        val dropGloss = { l: List<Layer> -> l.map { if (it.wordGloss) it.copy(wordGloss = false) else it } }
        val dropPinyin = { l: List<Layer> -> l.map { if (it.kind == LayerKind.TARGET_RUBY) it.copy(kind = LayerKind.TARGET) else it } }
        val steps = if (preferSpanish) listOf(dropGloss, dropPinyin, dropSpanish) else listOf(dropSpanish, dropGloss, dropPinyin)
        val out = ArrayList<List<Layer>>()
        var cur = wanted
        out += cur
        for (s in steps) { cur = s(cur); out += cur }
        return out.distinct().filter { it.isNotEmpty() }
    }

    private fun stackHeight(layers: List<Layer>, size: Float, width: Int, gap: Int): Int =
        layers.sumOf { measurer.height(it, size, width) } + gap * (layers.size - 1)

    /** Reserva espacio para hora/ticks: reduce el ancho si están a la derecha o el alto si están debajo. */
    private fun reserveAvoid(bounds: Box, avoid: List<Box>): Box? {
        var right = bounds.right
        var bottom = bounds.bottom
        val gap = (2 * density).toInt()
        for (a in avoid) {
            if (!a.intersects(bounds)) continue
            if (a.left > bounds.left + bounds.width * 0.35f) right = minOf(right, a.left - gap)
            else if (a.top > bounds.top + bounds.height * 0.5f) bottom = minOf(bottom, a.top - gap)
        }
        val box = Box(bounds.left, bounds.top, right, bottom)
        return if (box.isEmpty) null else box
    }
}
