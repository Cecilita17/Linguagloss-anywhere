package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Estructura sintética que imita una conversación de WeChat (sin ids internos). */
object WeFx {
    const val W = 1080
    val screen = Box(0, 0, W, 2400)
    private fun n(text: String?, b: Box, cls: String = "android.widget.TextView", desc: String? = null, editable: Boolean = false,
                  scrollable: Boolean = false, clickable: Boolean = false) = RawNode(cls, text, desc, b, editable, scrollable, clickable)

    val title = n("王伟", Box(200, 90, 880, 200))
    val back = n(null, Box(0, 90, 150, 200), cls = "android.widget.ImageView", desc = "返回", clickable = true)
    val more = n(null, Box(930, 90, 1080, 200), cls = "android.widget.ImageButton", desc = "聊天信息", clickable = true)
    val list = n(null, Box(0, 210, W, 2180), cls = "android.widget.ListView", scrollable = true)
    val voiceBtn = n(null, Box(10, 2200, 130, 2330), cls = "android.widget.ImageButton", desc = "切换到按住说话", clickable = true)
    val input = n("", Box(140, 2200, 800, 2330), cls = "android.widget.EditText", editable = true)
    val emoji = n(null, Box(810, 2200, 930, 2330), cls = "android.widget.ImageButton", desc = "表情", clickable = true)
    val plus = n(null, Box(940, 2200, 1070, 2330), cls = "android.widget.ImageButton", desc = "更多功能按钮，已折叠", clickable = true)

    fun avatarLeft(top: Int, name: String = "王伟") = n(null, Box(30, top, 150, top + 120), cls = "android.widget.ImageView", desc = "${name}头像")
    fun avatarRight(top: Int) = n(null, Box(930, top, 1050, top + 120), cls = "android.widget.ImageView", desc = "我的头像")
    fun received(text: String, top: Int, width: Int = 520, height: Int = 70) = n(text, Box(190, top, 190 + width, top + height), cls = "android.view.View", clickable = true)
    fun sent(text: String, top: Int, width: Int = 520, height: Int = 70) = n(text, Box(890 - width, top, 890, top + height), cls = "android.view.View", clickable = true)
    fun centered(text: String, top: Int) = n(text, Box(420, top, 660, top + 50))

    fun chrome() = listOf(title, back, more, list, voiceBtn, input, emoji, plus)
    fun extract(nodes: List<RawNode>) = WeChatAdapter.extract(nodes, screen, 3f)
}

class WeChatExtractorTest {
    @Test fun receivedAndSentAreDecidedByAvatars() {
        val r = WeFx.extract(WeFx.chrome() + listOf(
            WeFx.centered("昨天 10:30", 230),
            WeFx.avatarLeft(300), WeFx.received("你今天有空吗？", 320),
            WeFx.avatarRight(480), WeFx.sent("有啊，晚上见", 500),
            WeFx.avatarLeft(660), WeFx.received("好", 680, width = 90),
        ))
        assertTrue(r.isConversation)
        assertEquals(listOf("你今天有空吗？" to Side.RECEIVED, "有啊，晚上见" to Side.SENT, "好" to Side.RECEIVED), r.messages.map { it.text to it.side })
        assertEquals(3, r.stats.avatars); assertEquals("WeChat", r.stats.app)
    }

    @Test fun neverTranslatesNamesButtonsTimesOrTheInput() {
        val r = WeFx.extract(WeFx.chrome() + listOf(WeFx.centered("下午3:20", 230), WeFx.centered("以下为新消息", 280),
            WeFx.avatarLeft(400, "Lucía"), WeFx.received("Hola, ¿cómo estás?", 420)))
        val texts = r.messages.map { it.text }
        assertEquals(listOf("Hola, ¿cómo estás?"), texts)
        for (bad in listOf("王伟", "下午3:20", "以下为新消息", "Lucía头像", "表情")) assertFalse(bad in texts)
    }

    @Test fun groupSenderNameAboveBubbleIsDropped() {
        val r = WeFx.extract(WeFx.chrome() + listOf(
            WeFx.avatarLeft(300), WeFx.received("王伟", 300, width = 120, height = 50), WeFx.received("大家晚上七点见", 360),
            WeFx.avatarLeft(520, "李娜"), WeFx.received("李娜", 520, width = 120, height = 50), WeFx.received("好的，没问题", 580),
        ))
        assertEquals(listOf("大家晚上七点见", "好的，没问题"), r.messages.map { it.text })
    }

    @Test fun quotedReferenceBelowTheBubbleIsNotTranslatedTwice() {
        val r = WeFx.extract(WeFx.chrome() + listOf(
            WeFx.avatarRight(300), WeFx.sent("好的，我七点到", 320),
            WeFx.sent("王伟：你今天有空吗？", 410, width = 400, height = 50),
        ))
        assertEquals(listOf("好的，我七点到"), r.messages.map { it.text })
    }

    @Test fun holdToTalkModeIsStillAConversation() {
        val nodes = WeFx.chrome().filter { it !== WeFx.input } + WeFx.received("按住 说话", 2210).copy(className = "android.widget.Button") +
            listOf(WeFx.avatarLeft(300), WeFx.received("在吗？", 320))
        val r = WeFx.extract(nodes)
        assertTrue(r.isConversation); assertEquals(listOf("在吗？"), r.messages.map { it.text })
    }

    @Test fun chatListAndMomentsAreNotConversations() {
        val chatList = listOf(WeFx.list, WeFx.avatarLeft(300), WeFx.received("王伟", 300), WeFx.received("你今天有空吗？", 360),
            RawNode("android.widget.TextView", "微信", null, Box(0, 2250, 270, 2380)), RawNode("android.widget.TextView", "通讯录", null, Box(270, 2250, 540, 2380)))
        assertFalse(WeFx.extract(chatList).isConversation)
        assertTrue(WeChatAdapter.isNonChatScreen("com.tencent.mm.plugin.sns.ui.SnsTimeLineUI"))
        assertFalse(WeChatAdapter.isNonChatScreen("com.tencent.mm.ui.LauncherUI"))
        assertFalse(WeChatAdapter.isNonChatScreen("com.tencent.mm.ui.chatting.ChattingUI"))
    }

    @Test fun withoutAccessibleAvatarsSidesComeFromMargins() {
        val r = WeFx.extract(WeFx.chrome() + listOf(WeFx.received("你好，最近怎么样？", 320), WeFx.sent("很好，谢谢！", 480)))
        assertEquals(listOf(Side.RECEIVED, Side.SENT), r.messages.map { it.side })
    }

    @Test fun messagesAcrossScrollPositionsAreFound() {
        // Primera fila cortada por arriba: su avatar ya no se ve; el lado sale de los márgenes.
        val r = WeFx.extract(WeFx.chrome() + listOf(WeFx.sent("这是很长的一条消息的最后一部分", 215), WeFx.avatarLeft(400), WeFx.received("收到", 420, width = 150)))
        assertEquals(listOf(Side.SENT, Side.RECEIVED), r.messages.map { it.side })
    }

    @Test fun diagnosticsNeverContainMessageText() {
        val r = WeFx.extract(WeFx.chrome() + listOf(WeFx.avatarLeft(300), WeFx.received("秘密内容", 320)))
        assertFalse(r.stats.toString().contains("秘密"))
        assertEquals(1, r.stats.received)
    }
}

class ChatAdaptersTest {
    @Test fun adaptersArePickedByPackage() {
        assertEquals(WhatsAppAdapter, ChatAdapters.forPackage("com.whatsapp"))
        assertEquals(WeChatAdapter, ChatAdapters.forPackage("com.tencent.mm"))
        assertEquals(null, ChatAdapters.forPackage("com.android.chrome"))
    }

    @Test fun whatsappBehaviourIsUnchangedThroughItsAdapter() {
        val nodes = listOf(Fx.topBar, Fx.list(), Fx.composer()) + Fx.received("¿Venís hoy?", 400) + Fx.sent("Dale, ahí estoy", 600)
        val direct = Fx.extractor().extract(nodes)
        val viaAdapter = WhatsAppAdapter.extract(nodes, Fx.screen, Fx.DENSITY)
        assertEquals(direct.messages, viaAdapter.messages)
        assertEquals("WhatsApp", viaAdapter.stats.app)
    }

    @Test fun appsCanBeToggledIndependently() {
        val s = UserSettings().withApp(ChatApp.WECHAT, false)
        assertTrue(s.isAppEnabled(ChatApp.WHATSAPP)); assertFalse(s.isAppEnabled(ChatApp.WECHAT))
    }
}
