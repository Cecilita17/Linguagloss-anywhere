package com.linguagloss.anywhere.core

/** Instantánea mínima de un nodo de accesibilidad; no conserva referencias al nodo real. */
data class RawNode(
    val className: String,
    val text: String?,
    val contentDescription: String?,
    val bounds: Box,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val clickable: Boolean = false,
    val password: Boolean = false,
    /** Temporary identity of the branch directly below a scrollable node. */
    val rowId: Int? = null,
)

enum class Side { SENT, RECEIVED }

/**
 * Mensaje visible y traducible.
 * @param avoid zonas (hora, ticks) que el overlay no debe tapar.
 */
data class ChatMessage(
    val text: String,
    val bounds: Box,
    val side: Side,
    val avoid: List<Box> = emptyList(),
    /** True when the adapter read a text property, rather than an inferred accessibility label. */
    val hasDirectText: Boolean = true,
    val timestamp: String? = null,
    val trackingId: Long = 0,
)

data class ExtractionResult(
    val isConversation: Boolean,
    val messages: List<ChatMessage>,
    val region: Box?,
    val usedFallbackRegion: Boolean,
    val stats: ExtractionStats,
    val occlusions: List<Box> = emptyList(),
) {
    companion object {
        val NONE = ExtractionResult(false, emptyList(), null, false, ExtractionStats())
    }
}

/** Solo contadores: nunca contenido de mensajes. Se muestran en la pantalla de diagnóstico. */
data class ExtractionStats(
    val nodes: Int = 0,
    val textNodes: Int = 0,
    val messages: Int = 0,
    val sent: Int = 0,
    val received: Int = 0,
    val listFound: Boolean = false,
    val editableFound: Boolean = false,
    /** WeChat: avatares detectados (deciden el lado enviado/recibido). */
    val avatars: Int = 0,
    /** Aplicación analizada (WhatsApp, WeChat o la conversación simulada). */
    val app: String = "",
)
