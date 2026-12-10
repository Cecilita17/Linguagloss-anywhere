package com.linguagloss.anywhere.core

/**
 * Qué partes de la pantalla puede tocar el usuario sobre la capa de traducciones.
 *  - Modo normal: NINGUNA (la capa deja pasar todos los toques a WhatsApp/WeChat).
 *  - Modo diccionario: solo los rectángulos de las palabras traducidas visibles, recortados a la
 *    lista de mensajes; nunca la barra superior (llamadas, navegación) ni el campo de escritura.
 *  - Mientras se desplaza la conversación o la capa está oculta: ninguna (no se bloquea el scroll).
 */
object TouchPolicy {
    fun regions(
        dictionaryMode: Boolean,
        overlayVisible: Boolean,
        scrolling: Boolean,
        words: List<Box>,
        conversation: Box?,
        padPx: Int = 0,
    ): List<Box> {
        if (!dictionaryMode || !overlayVisible || scrolling || conversation == null) return emptyList()
        return words.mapNotNull { it.inflate(padPx, padPx).intersection(conversation) }
    }

    /** ¿Un toque en (x, y) lo recibe la capa de traducciones? */
    fun accepts(regions: List<Box>, x: Int, y: Int): Boolean = regions.any { x >= it.left && x < it.right && y >= it.top && y < it.bottom }
}
