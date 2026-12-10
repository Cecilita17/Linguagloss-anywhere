package com.linguagloss.anywhere.core

import kotlin.math.abs

/**
 * Extracción de mensajes de WeChat SIN identificadores internos (están ofuscados y cambian en
 * cada versión). Se basa en la estructura de la pantalla de chat:
 *  - barra inferior: campo de texto o botón «按住 说话 / Hold to Talk» (modo voz);
 *  - lista desplazable de mensajes encima;
 *  - avatares cuadrados pegados al borde: a la izquierda = recibido, a la derecha = enviado;
 *  - cada fila de avatar tiene una burbuja; en grupos, el nombre del remitente va encima (se descarta);
 *    la cita de una respuesta («引用») va debajo de la burbuja (se descarta para no duplicar);
 *  - horas y avisos del sistema van centrados (se descartan).
 * Nunca se traducen avatares (su descripción contiene el nombre del contacto), botones ni el campo de escritura.
 */
class WeChatExtractor(private val screen: Box, private val density: Float = 3f) {
    private fun dp(v: Float) = (v * density).toInt()

    private enum class Edge { LEFT, RIGHT }
    private class Avatar(val box: Box, val edge: Edge)

    fun extract(nodes: List<RawNode>): ExtractionResult {
        val visible = nodes.filter { !it.bounds.isEmpty && !it.password }
        val lowerHalf = screen.top + (screen.height * 0.45f)
        val composer = visible.filter { (it.editable || it.className.contains("EditText")) && it.bounds.centerY > lowerHalf }
            .maxByOrNull { it.bounds.top }
        val holdToTalk = visible.filter { n -> label(n)?.let { normalize(it) in HOLD_TO_TALK } == true && n.bounds.centerY > lowerHalf }
            .maxByOrNull { it.bounds.top }
        val bar = composer ?: holdToTalk
        var stats = ExtractionStats(
            nodes = nodes.size, textNodes = visible.count { !it.text.isNullOrBlank() },
            editableFound = bar != null, app = ChatApp.WECHAT.displayName,
        )
        if (bar == null) return ExtractionResult(false, emptyList(), null, false, stats)

        val list = visible.filter { it.scrollable && !it.editable && it.bounds.area >= screen.area * 0.2 && it.bounds.top < bar.bounds.top }
            .maxByOrNull { it.bounds.area }
        val region = if (list != null) Box(list.bounds.left, maxOf(list.bounds.top, screen.top), list.bounds.right, minOf(list.bounds.bottom, bar.bounds.top))
        else Box(screen.left, screen.top + (screen.height * 0.10f).toInt(), screen.right, bar.bounds.top)
        stats = stats.copy(listFound = list != null)
        if (region.isEmpty) return ExtractionResult(false, emptyList(), null, list == null, stats)

        // Avatares.
        val edgeTol = dp(28f)
        val avatars = visible.mapNotNull { n ->
            val b = n.bounds
            if (!b.intersects(region)) return@mapNotNull null
            val looksAvatar = n.className.contains("ImageView") || isAvatarDescription(n.contentDescription)
            if (!looksAvatar || !n.text.isNullOrBlank()) return@mapNotNull null
            val square = abs(b.width - b.height) <= b.width * 0.2f
            if (!square || b.width < dp(28f) || b.width > dp(64f)) return@mapNotNull null
            when {
                b.left <= region.left + edgeTol -> Avatar(b, Edge.LEFT)
                b.right >= region.right - edgeTol -> Avatar(b, Edge.RIGHT)
                else -> null
            }
        }.sortedBy { it.box.top }
        stats = stats.copy(avatars = avatars.size)

        // Candidatos de texto.
        val candidates = ArrayList<Pair<RawNode, String>>()
        for (n in visible) {
            if (n.editable || n === bar) continue
            val b = n.bounds
            if (!b.intersects(region)) continue
            val inter = b.intersection(region) ?: continue
            if (inter.area * 2 < b.area) continue
            if (isWidget(n) || isAvatarDescription(n.contentDescription)) continue
            val text = (n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription?.takeIf { it.isNotBlank() && !n.className.contains("Image") })
                ?.trim() ?: continue
            if (TextClassifier.isTimeLike(text) || !TextClassifier.isTranslatable(text)) continue
            if (avatars.any { it.box.intersects(b) }) continue
            if (isCentered(b, region)) continue          // horas, «以下为新消息», avisos del sistema
            candidates += n to text
        }

        // Duplicados (contenedor + texto con el mismo contenido).
        val unique = ArrayList<Pair<RawNode, String>>()
        for (c in candidates.sortedWith(compareBy({ it.first.bounds.top }, { it.first.bounds.left }))) {
            if (unique.any { it.second == c.second && overlap(it.first.bounds, c.first.bounds) > 0.6f }) continue
            unique += c
        }

        val messages = ArrayList<ChatMessage>()
        if (avatars.isNotEmpty()) {
            // Agrupar por fila de avatar: el último avatar cuyo borde superior está a la altura del texto o por encima.
            val groups = LinkedHashMap<Avatar?, MutableList<Pair<RawNode, String>>>()
            for (c in unique) {
                val b = c.first.bounds
                val owner = avatars.lastOrNull { it.box.top <= b.top + dp(6f) }
                groups.getOrPut(owner) { ArrayList() } += c
            }
            for ((avatar, items) in groups) {
                if (avatar == null) {
                    // Fila cortada por arriba (su avatar ya no se ve): lado por márgenes.
                    for (c in items) sideByMargins(c.first.bounds, region)?.let { messages += ChatMessage(c.second, c.first.bounds, it, hasDirectText = !c.first.text.isNullOrBlank()) }
                    continue
                }
                val side = if (avatar.edge == Edge.LEFT) Side.RECEIVED else Side.SENT
                val sorted = items.sortedBy { it.first.bounds.top }
                var start = 0
                // Nombre del remitente (grupos): línea corta pegada arriba, a la altura del avatar, con la burbuja debajo.
                if (side == Side.RECEIVED && sorted.size >= 2) {
                    val first = sorted[0].first.bounds
                    val second = sorted[1].first.bounds
                    if (first.height <= dp(26f) && first.top - avatar.box.top <= dp(10f) && second.top >= first.bottom - dp(2f) &&
                        !sorted[0].second.contains('\n')
                    ) start = 1
                }
                // La burbuja es el primer texto restante; lo que hay debajo en la misma fila es la cita de la respuesta.
                sorted.getOrNull(start)?.let { messages += ChatMessage(it.second, it.first.bounds, side, hasDirectText = !it.first.text.isNullOrBlank()) }
            }
        } else {
            // Sin avatares accesibles: cabeceras pegadas al texto siguiente + lado por márgenes.
            val drop = HashSet<Int>()
            for (i in 0 until unique.size - 1) {
                val c = unique[i].first.bounds; val nx = unique[i + 1].first.bounds
                if (nx.top - c.bottom in -dp(2f)..dp(6f) && abs(nx.left - c.left) <= dp(4f) && c.height <= dp(26f)) drop += i
            }
            for ((i, c) in unique.withIndex()) {
                if (i in drop) continue
                sideByMargins(c.first.bounds, region)?.let { messages += ChatMessage(c.second, c.first.bounds, it, hasDirectText = !c.first.text.isNullOrBlank()) }
            }
        }
        messages.sortBy { it.bounds.top }
        stats = stats.copy(messages = messages.size, sent = messages.count { it.side == Side.SENT }, received = messages.count { it.side == Side.RECEIVED })
        return ExtractionResult(true, messages, region, list == null, stats)
    }

    private fun label(n: RawNode): String? = n.text?.takeIf { it.isNotBlank() } ?: n.contentDescription?.takeIf { it.isNotBlank() }
    private fun normalize(s: String) = s.replace(" ", "").replace(" ", "").lowercase()

    private fun isWidget(n: RawNode): Boolean {
        val c = n.className
        return c.contains("Button") || c.contains("CheckBox") || c.contains("Switch") || c.contains("EditText") ||
            c.contains("Spinner") || c.contains("SeekBar") || c.contains("ImageView")
    }

    private fun isCentered(b: Box, region: Box): Boolean {
        val ml = b.left - region.left; val mr = region.right - b.right
        return abs(ml - mr) < region.width * 0.06f && ml > region.width * 0.12f && mr > region.width * 0.12f
    }

    private fun sideByMargins(b: Box, region: Box): Side? {
        val ml = b.left - region.left; val mr = region.right - b.right
        if (abs(ml - mr) < region.width * 0.06f) return null
        return if (mr < ml) Side.SENT else Side.RECEIVED
    }

    private fun overlap(a: Box, b: Box): Float {
        val i = a.intersection(b) ?: return 0f
        return i.area.toFloat() / minOf(a.area, b.area).coerceAtLeast(1)
    }

    companion object {
        private val HOLD_TO_TALK = setOf("按住说话", "按住讲话", "holdtotalk", "按住說話", "mantenpulsadoparahablar", "mantépulsadoparahablar")
        private val AVATAR_WORDS = listOf("头像", "頭像", "avatar", "profile photo", "profile picture", "foto de perfil")
        fun isAvatarDescription(d: String?): Boolean = d != null && AVATAR_WORDS.any { d.contains(it, ignoreCase = true) }
    }
}
