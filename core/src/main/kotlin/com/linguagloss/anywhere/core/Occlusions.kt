package com.linguagloss.anywhere.core

/**
 * Zonas donde el overlay no debe pintar (imágenes, stickers, botones dentro de la conversación).
 * Nunca puede ser un fondo: el fondo de pantalla del chat (WhatsApp) o un contenedor que
 * envuelve mensajes taparía todas las traducciones. Se descarta todo candidato que
 *  - ocupe buena parte de la conversación, o
 *  - se superponga con el texto de algún mensaje detectado.
 */
object Occlusions {
    fun select(candidates: List<Box>, messages: List<Box>, region: Box): List<Box> =
        candidates.filter { c ->
            c.area * 100 < region.area.toLong() * MAX_REGION_PERCENT &&
                messages.none { m -> m.intersection(c)?.let { it.area * 100 >= m.area.toLong() * MAX_MESSAGE_OVERLAP_PERCENT } == true }
        }

    private const val MAX_REGION_PERCENT = 35
    private const val MAX_MESSAGE_OVERLAP_PERCENT = 20
}
