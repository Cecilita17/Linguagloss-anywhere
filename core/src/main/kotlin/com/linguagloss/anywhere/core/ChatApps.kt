package com.linguagloss.anywhere.core

/** Aplicaciones de mensajería compatibles. */
enum class ChatApp(val packageName: String, val displayName: String) {
    WHATSAPP("com.whatsapp", "WhatsApp"),
    WECHAT("com.tencent.mm", "WeChat");

    companion object {
        fun fromPackage(pkg: String?): ChatApp? = entries.firstOrNull { it.packageName == pkg }
    }
}

/**
 * Adaptador de una app: convierte su árbol de accesibilidad (aplanado) en mensajes.
 * Cada app tiene el suyo; la traducción, el pinyin, el diccionario y el dibujo son comunes.
 */
interface ChatAppAdapter {
    val app: ChatApp
    fun extract(nodes: List<RawNode>, screen: Box, density: Float): ExtractionResult

    /** Pantallas de la app que nunca son una conversación (según la clase de su actividad). */
    fun isNonChatScreen(activityClass: String?): Boolean = false
}

object WhatsAppAdapter : ChatAppAdapter {
    override val app = ChatApp.WHATSAPP
    override fun extract(nodes: List<RawNode>, screen: Box, density: Float): ExtractionResult {
        val r = MessageExtractor(screen, density).extract(nodes)
        return r.copy(stats = r.stats.copy(app = app.displayName))
    }
}

object WeChatAdapter : ChatAppAdapter {
    override val app = ChatApp.WECHAT
    override fun extract(nodes: List<RawNode>, screen: Box, density: Float): ExtractionResult =
        WeChatExtractor(screen, density).extract(nodes)

    /** Momentos (朋友圈), perfil, ajustes…: tienen listas y campos de texto pero no son chats. */
    override fun isNonChatScreen(activityClass: String?): Boolean {
        val c = activityClass ?: return false
        return NON_CHAT.any { c.contains(it) }
    }
    private val NON_CHAT = listOf(".plugin.sns.", ".plugin.profile.", ".plugin.setting.", ".plugin.webview.", ".plugin.finder.",
        ".plugin.mall.", ".plugin.wallet", ".plugin.search.", ".plugin.fts.")
}

object ChatAdapters {
    val all: List<ChatAppAdapter> = listOf(WhatsAppAdapter, WeChatAdapter)
    fun forApp(app: ChatApp): ChatAppAdapter = all.first { it.app == app }
    fun forPackage(pkg: String?): ChatAppAdapter? = ChatApp.fromPackage(pkg)?.let { forApp(it) }
}
