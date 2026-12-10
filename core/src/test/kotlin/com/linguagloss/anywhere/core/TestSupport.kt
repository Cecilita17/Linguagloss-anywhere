package com.linguagloss.anywhere.core

/** Constructores de nodos que imitan la estructura de una conversación de WhatsApp. */
object Fx {
    const val W = 1080
    const val H = 2400
    val screen = Box(0, 0, W, H)
    const val DENSITY = 3f

    fun node(
        text: String?, b: Box, cls: String = "android.widget.TextView",
        editable: Boolean = false, scrollable: Boolean = false, clickable: Boolean = false,
        password: Boolean = false,
    ) = RawNode(cls, text, null, b, editable, scrollable, clickable, password)

    val topBar = node("Contacto Ficticio", Box(150, 80, 700, 190))
    val topButton = node("Llamar", Box(900, 80, 1040, 190), cls = "android.widget.Button", clickable = true)
    fun list(bottom: Int = 2150) = node(null, Box(0, 200, W, bottom), cls = "androidx.recyclerview.widget.RecyclerView", scrollable = true)
    fun composer(top: Int = 2200) = node("Mensaje", Box(150, top, 900, top + 150), cls = "android.widget.EditText", editable = true)

    /** Mensaje recibido (izquierda) con su hora superpuesta abajo a la derecha. */
    fun received(text: String, top: Int, width: Int = 500, height: Int = 60, withTime: Boolean = true): List<RawNode> {
        val b = Box(60, top, 60 + width, top + height)
        return listOfNotNull(
            node(text, b),
            if (withTime) node("10:3${top % 10}", Box(b.right - 120, b.bottom - 40, b.right, b.bottom)) else null,
        )
    }

    fun sent(text: String, top: Int, width: Int = 500, height: Int = 60, withTime: Boolean = true): List<RawNode> {
        val right = W - 60
        val b = Box(right - width, top, right, top + height)
        return listOfNotNull(
            node(text, b),
            if (withTime) node("10:4${top % 10}", Box(b.right - 120, b.bottom - 40, b.right, b.bottom)) else null,
            node(null, Box(b.right - 40, b.bottom - 40, b.right, b.bottom), cls = "android.widget.ImageView"),
        )
    }

    fun extractor() = MessageExtractor(screen, DENSITY)
}

/** Medidor de capas simulado: ~0.5*size por carácter latino, 1.0*size por CJK; el pinyin añade media línea. */
class FakeLayerMeasurer : LayerMeasurer {
    private fun charW(c: Char) = if (c.code in 0x2E80..0x9FFF) 1.0 else 0.5
    override fun height(layer: Layer, sizePx: Float, widthPx: Int): Int {
        val size = if (layer.kind == LayerKind.SPANISH) sizePx * 0.8f else sizePx
        var lines = 0
        for (p in layer.text.split('\n')) {
            val w = p.sumOf { charW(it) } * size
            lines += maxOf(1, kotlin.math.ceil(w / widthPx).toInt())
        }
        return (lines * perLine(layer, size)).toInt()
    }
    private fun perLine(layer: Layer, size: Float) = size * 1.2f +
        (if (layer.kind == LayerKind.TARGET_RUBY) size * 0.55f else 0f) + (if (layer.wordGloss) size * 0.5f else 0f)
    override fun lineHeight(layer: Layer, sizePx: Float): Int = perLine(layer, sizePx).toInt()
}
