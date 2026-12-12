package com.linguagloss.anywhere.core

import com.linguagloss.anywhere.core.Fx.node
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MessageExtractorTest {

    private fun conversation(vararg groups: List<RawNode>, kb: Boolean = false): List<RawNode> {
        val listBottom = if (kb) 1250 else 2150
        val comp = Fx.composer(if (kb) 1300 else 2200)
        return listOf(Fx.topBar, Fx.topButton, Fx.list(listBottom), comp) + groups.flatMap { it }
    }

    @Test fun individualChat_detectsSentAndReceived() {
        val nodes = conversation(
            listOf(node("HOY", Box(480, 260, 600, 320))),
            Fx.received("¿Qué hacés, chango?", 400),
            Fx.sent("Acá, tomando un fernet 😎", 600),
        )
        val r = Fx.extractor().extract(nodes)
        assertTrue(r.isConversation)
        assertEquals(listOf("¿Qué hacés, chango?", "Acá, tomando un fernet 😎"), r.messages.map { it.text })
        assertEquals(listOf(Side.RECEIVED, Side.SENT), r.messages.map { it.side })
        assertEquals(1, r.stats.sent); assertEquals(1, r.stats.received)
    }

    @Test fun excludesNoise() {
        val nodes = conversation(
            Fx.received("Mirá esto", 400),
            listOf(node("https://ejemplo.com/video", Box(60, 520, 560, 580))),
            listOf(node("Leído", Box(60, 600, 200, 640))),
            listOf(node("12 de noviembre de 2026", Box(400, 700, 700, 760))),
            listOf(node("Reenviar", Box(60, 800, 300, 860), cls = "android.widget.Button", clickable = true)),
            listOf(node("😂😂", Box(60, 900, 200, 960))),
        )
        val r = Fx.extractor().extract(nodes)
        assertEquals(listOf("Mirá esto"), r.messages.map { it.text })
    }

    @Test fun excludesTopBarKeyboardAndComposer() {
        val nodes = conversation(Fx.received("Hola", 400), kb = true) +
            // teclado: nodos fuera de la lista, debajo del campo de texto
            node("Q", Box(10, 1600, 100, 1700), cls = "android.widget.Button") +
            node("Sugerencia", Box(300, 1400, 700, 1480))
        val r = Fx.extractor().extract(nodes)
        assertEquals(listOf("Hola"), r.messages.map { it.text })
        assertTrue(r.messages.none { it.text == "Contacto Ficticio" || it.text == "Mensaje" })
    }

    @Test fun keyboardOpen_regionShrinks() {
        val r = Fx.extractor().extract(conversation(Fx.received("Hola", 400), kb = true))
        assertTrue(r.isConversation)
        assertEquals(1250, r.region!!.bottom)   // la lista se redujo al abrir el teclado
    }

    @Test fun chatListIsNotAConversation() {
        val nodes = listOf(
            Fx.topBar, Fx.list(),
            node("Juan Pérez", Box(200, 300, 700, 360)), node("Nos vemos mañana", Box(200, 370, 800, 430)),
        )
        val r = Fx.extractor().extract(nodes)
        assertFalse(r.isConversation); assertTrue(r.messages.isEmpty())
    }

    @Test fun searchFieldAtTopIsNotAConversation() {
        val nodes = listOf(
            node("Buscar", Box(150, 80, 900, 190), cls = "android.widget.EditText", editable = true),
            Fx.list(), node("Resultado", Box(60, 400, 500, 460)),
        )
        assertFalse(Fx.extractor().extract(nodes).isConversation)
    }

    @Test fun groupChat_dropsSenderNameHeader() {
        // Nombre del remitente pegado (gap 3 px) sobre el mensaje, mismo borde izquierdo.
        val name = node("Marta Ficticia", Box(80, 400, 380, 440))
        val body = node("Llego en diez minutos", Box(80, 443, 560, 503))
        val r = Fx.extractor().extract(conversation(listOf(name, body)))
        assertEquals(listOf("Llego en diez minutos"), r.messages.map { it.text })
    }

    @Test fun consecutiveSeparateBubblesAreBothKept() {
        val r = Fx.extractor().extract(conversation(
            Fx.received("Primero", 400, withTime = false),
            Fx.received("Segundo", 500, withTime = false),   // 40 px de separación entre burbujas
        ))
        assertEquals(listOf("Primero", "Segundo"), r.messages.map { it.text })
    }

    @Test fun closeIndentedBubblesWithDifferentRowsAreNotAQuote() {
        val a = node("Después jugás, lol", Box(430, 400, 910, 450)).copy(rowId = 1)
        val b = node("Relleno de frutilla", Box(386, 479, 910, 529)).copy(rowId = 2)
        val r = Fx.extractor().extract(conversation(listOf(a, b)))
        assertEquals(listOf(a.text, b.text), r.messages.map { it.text })
    }

    @Test fun timestampProtectsShortTextBeforeAnotherBubble() {
        val a = node("Lol", Box(60, 400, 128, 440))
        val time = node("15:42", Box(135, 421, 230, 449))
        val b = node("¿Me abrís, pls?", Box(60, 451, 360, 491))
        val r = Fx.extractor().extract(conversation(listOf(a, time, b)))
        assertEquals(listOf(a.text, b.text), r.messages.map { it.text })
    }

    @Test fun wideTextWithTrailingTimestampIsNotASeparator() {
        val body = node("Could you open the door pls", Box(99, 400, 995, 456))
        val time = node("15:41", Box(997, 421, 1065, 449))
        val r = Fx.extractor().extract(conversation(listOf(body, time)))
        assertEquals(body.text, r.messages.single().text)
    }

    @Test fun centeredSystemNoticeSkipped() {
        val r = Fx.extractor().extract(conversation(
            listOf(node("Los mensajes están cifrados de extremo a extremo", Box(140, 400, 940, 520))),
            Fx.sent("Dale", 600, width = 200),
        ))
        assertEquals(listOf("Dale"), r.messages.map { it.text })
    }

    @Test fun timeAndTicksBecomeAvoidZones() {
        val r = Fx.extractor().extract(conversation(Fx.sent("Listo, ya salgo", 500)))
        val m = r.messages.single()
        assertTrue(m.avoid.size >= 2, "hora + tick")
    }

    @Test fun passwordAndEditableNeverRead() {
        val nodes = conversation(Fx.received("Hola", 400)) +
            node("secreto123", Box(60, 700, 500, 760), password = true) +
            node("borrador privado", Box(60, 800, 500, 860), cls = "android.widget.EditText", editable = true)
        val r = Fx.extractor().extract(nodes)
        assertEquals(listOf("Hola"), r.messages.map { it.text })
    }

    @Test fun noScrollableList_usesFallbackRegion() {
        val nodes = listOf(Fx.topBar, Fx.composer()) + Fx.received("Hola che", 500)
        val r = Fx.extractor().extract(nodes)
        assertTrue(r.isConversation); assertTrue(r.usedFallbackRegion)
        assertEquals(listOf("Hola che"), r.messages.map { it.text })
    }

    @Test fun unexposedMessagesAreSimplyAbsent() {
        // Un mensaje sin texto accesible no genera nada (no se inventa contenido).
        val r = Fx.extractor().extract(conversation(listOf(node(null, Box(60, 400, 500, 460)))))
        assertTrue(r.isConversation); assertTrue(r.messages.isEmpty())
    }

    @Test fun arabicAndChineseTextAreExtractedAsIs() {
        val r = Fx.extractor().extract(conversation(
            Fx.received("مرحبا كيف حالك", 400), Fx.sent("你好，最近怎么样？", 600),
        ))
        assertEquals(2, r.messages.size)
        assertNotNull(r.messages.firstOrNull { it.text.startsWith("مرحبا") })
    }

    @Test fun newMessageAppearsOnNextExtraction() {
        val base = arrayOf(Fx.received("Uno", 400))
        val before = Fx.extractor().extract(conversation(*base))
        val after = Fx.extractor().extract(conversation(*base, Fx.received("Dos", 520)))
        assertEquals(1, before.messages.size); assertEquals(2, after.messages.size)
    }

    @Test fun quotedTextInRepliesIsNotTranslatedTwice() {
        // Respuesta recibida: nombre + texto citado (sangrado) + texto de la respuesta.
        val name = node("Marta Ficticia", Box(110, 400, 400, 440))
        val quoted = node("Llevo el fernet para la juntada", Box(110, 443, 600, 503))
        val reply = node("Dale, perfecto", Box(78, 520, 400, 580))
        val r = Fx.extractor().extract(conversation(listOf(name, quoted, reply)))
        assertEquals(listOf("Dale, perfecto"), r.messages.map { it.text })
    }

    @Test fun twoStackedBubblesOfDifferentSidesAreNotTreatedAsQuote() {
        val r = Fx.extractor().extract(conversation(
            Fx.sent("Mensaje enviado largo de prueba", 400, width = 700, withTime = false),
            Fx.received("Respuesta corta", 500, width = 300, withTime = false),
        ))
        assertEquals(2, r.messages.size)
    }

    @Test fun duplicatedNodesProduceOneMessage() {
        val a = node("Hola che", Box(60, 400, 560, 460))
        val dup = node("Hola che", Box(62, 401, 558, 459))
        assertEquals(1, Fx.extractor().extract(conversation(listOf(a, dup))).messages.size)
    }
}
