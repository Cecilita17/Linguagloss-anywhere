package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ReaderMessagesTest {
    @Test fun onlyPairedUntimedDocumentLabelsAreHidden() {
        val size = ChatMessage("544 kB", Box(30, 100, 130, 140), Side.RECEIVED)
        val type = ChatMessage("PDF", Box(30, 143, 100, 182), Side.RECEIVED)
        val message = ChatMessage("Mandame el PDF", Box(320, 200, 510, 240), Side.SENT)
        val timed = type.copy(bounds = Box(30, 185, 100, 225), timestamp = "14:30")
        assertEquals(listOf(timed, message), readerMessages(listOf(size, type, message, timed)))
        assertEquals(listOf(type, message), readerMessages(listOf(type, message)))
    }
}
