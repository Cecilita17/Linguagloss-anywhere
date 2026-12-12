package com.linguagloss.anywhere.core

import kotlin.math.abs

/**
 * Extrae mensajes de chat a partir de una lista plana de nodos, SIN depender de
 * identificadores internos de WhatsApp (que cambian entre versiones). Usa:
 *  - estructura: lista desplazable grande + campo editable inferior = conversación;
 *  - posición: solo nodos de texto dentro de la lista; lado según márgenes;
 *  - características: clase, texto (hora, fecha, URL...) y adyacencia (cabeceras).
 * Lo que no se reconoce con seguridad se deja sin tocar (nunca se inventa texto).
 */
class MessageExtractor(
    private val screen: Box,
    private val density: Float = 3f,
) {
    private fun dp(v: Float) = (v * density).toInt()

    fun extract(nodes: List<RawNode>): ExtractionResult {
        val visible = nodes.filter { !it.bounds.isEmpty && !it.password }
        val editables = visible.filter { it.editable || it.className.contains("EditText") }
        // El campo de escritura de una conversación está en la mitad inferior; los
        // buscadores y otros campos de texto suelen estar arriba.
        val composer = editables
            .filter { it.bounds.centerY > screen.top + (screen.height * 0.35f) }
            .maxByOrNull { it.bounds.top }

        var stats = ExtractionStats(
            nodes = nodes.size,
            textNodes = visible.count { !it.text.isNullOrBlank() },
            editableFound = composer != null,
        )
        if (composer == null) return ExtractionResult(false, emptyList(), null, false, stats)

        val list = visible
            .filter { it.scrollable && !it.editable }
            .filter { it.bounds.area >= screen.area * 0.25 && it.bounds.top < composer.bounds.top }
            .maxByOrNull { it.bounds.area }

        val usedFallback = list == null
        val region: Box = if (list != null) {
            Box(
                list.bounds.left, maxOf(list.bounds.top, screen.top),
                list.bounds.right, minOf(list.bounds.bottom, composer.bounds.top),
            )
        } else {
            Box(screen.left, screen.top + (screen.height * 0.10f).toInt(), screen.right, composer.bounds.top)
        }
        stats = stats.copy(listFound = list != null)
        if (region.isEmpty) return ExtractionResult(false, emptyList(), null, usedFallback, stats)

        val times = ArrayList<RawNode>()
        val smallIcons = ArrayList<Box>()
        val candidates = ArrayList<RawNode>()

        for (n in visible) {
            if (n.editable) continue
            val b = n.bounds
            if (!b.intersects(region)) continue
            val text = n.text?.trim().orEmpty()
            if (text.isEmpty()) {
                if (n.className.contains("ImageView") &&
                    b.width <= dp(36f) && b.height <= dp(36f)
                ) smallIcons += b
                continue
            }
            if (TextClassifier.isTimeLike(text)) { times += n; continue }
            if (isInteractiveWidget(n)) continue
            if (!TextClassifier.isTranslatable(text)) continue
            // El nodo debe estar sustancialmente dentro de la región (no en la barra superior).
            val inter = b.intersection(region) ?: continue
            if (inter.area * 2 < b.area) continue
            candidates += n
        }

        // Cabeceras pegadas al texto siguiente (nombre del remitente en grupos, cita...).
        val sorted = candidates.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
        val headerGap = dp(6f)
        val leftTol = dp(4f)
        val drop = HashSet<RawNode>()
        // Adjacent bubbles often have nearly aligned text. Use the scroll-list
        // hierarchy when it is available, and use a nearby timestamp as extra
        // evidence of a separate bubble in a flattened tree.
        fun timeFor(node: RawNode): RawNode? = times.firstOrNull { time ->
            val b = node.bounds
            val t = time.bounds
            (node.rowId == null || time.rowId == null || node.rowId == time.rowId) &&
                t.centerY in b.top..(b.bottom + dp(2f)) && t.left >= b.centerX &&
                t.left <= b.right + dp(24f)
        }
        fun couldShareBubble(first: RawNode, second: RawNode): Boolean =
            (first.rowId == null || second.rowId == null || first.rowId == second.rowId) &&
                timeFor(first) == null
        for (i in 0 until sorted.size - 1) {
            val c = sorted[i].bounds
            val nxt = sorted[i + 1].bounds
            val gap = nxt.top - c.bottom
            if (couldShareBubble(sorted[i], sorted[i + 1]) && gap in -dp(2f)..headerGap && abs(nxt.left - c.left) <= leftTol &&
                c.height <= dp(30f)
            ) drop += sorted[i]
        }

        // Citas de respuestas: el texto citado va encima del texto de la respuesta, ligeramente
        // sangrado (barra + margen interior) y del mismo lado. Se deja sin traducir para no duplicarlo.
        val quoteGapMax = dp(20f)
        val indentMin = dp(6f)
        val indentMax = dp(40f)
        for (i in 0 until sorted.size - 1) {
            val c = sorted[i].bounds
            val nxt = sorted[i + 1].bounds
            val gap = nxt.top - c.bottom
            val indent = c.left - nxt.left
            if (couldShareBubble(sorted[i], sorted[i + 1]) && gap in -dp(2f)..quoteGapMax && indent in indentMin..indentMax) {
                val s1 = sideOf(c, region)
                if (s1 != null && s1 == sideOf(nxt, region)) drop += sorted[i]
            }
        }

        val messages = ArrayList<ChatMessage>()
        val seen = HashSet<Pair<Box, String>>()
        val kept = ArrayList<RawNode>()
        for (n in sorted) {
            if (n in drop) continue
            // Nodos duplicados (contenedor y texto con el mismo contenido y casi la misma caja).
            if (kept.any { it.text?.trim() == n.text?.trim() && overlapRatio(it.bounds, n.bounds) > 0.8f }) continue
            kept += n
            val b = n.bounds
            val side = sideOf(b, region) ?: if (timeFor(n) != null) {
                if (b.centerX >= region.centerX) Side.SENT else Side.RECEIVED
            } else continue
            val text = n.text!!.trim()
            if (!seen.add(b to text)) continue
            val avoid = (times.map { it.bounds } + smallIcons).filter { it.intersects(b) }
            messages += ChatMessage(text, b, side, avoid, timestamp = timeFor(n)?.text?.trim())
        }

        stats = stats.copy(
            messages = messages.size,
            sent = messages.count { it.side == Side.SENT },
            received = messages.count { it.side == Side.RECEIVED },
        )
        return ExtractionResult(true, messages, region, usedFallback, stats)
    }

    private fun overlapRatio(a: Box, b: Box): Float {
        val inter = a.intersection(b) ?: return 0f
        val union = a.area + b.area - inter.area
        return if (union <= 0) 0f else inter.area.toFloat() / union
    }

    private fun isInteractiveWidget(n: RawNode): Boolean {
        val c = n.className
        return c.contains("Button") || c.contains("CheckBox") || c.contains("Switch") ||
            c.contains("Spinner") || c.contains("EditText") || c.contains("SeekBar")
    }

    /** null = centrado (separadores, avisos del sistema): no se traduce. */
    private fun sideOf(b: Box, region: Box): Side? {
        val marginL = b.left - region.left
        val marginR = region.right - b.right
        val diff = marginL - marginR
        if (abs(diff) < region.width * 0.06f) return null
        return if (marginR < marginL) Side.SENT else Side.RECEIVED
    }
}
