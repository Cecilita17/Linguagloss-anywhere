package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals

class OcclusionsTest {
    private val region = Box(0, 200, 1080, 2100)
    private val messages = listOf(Box(600, 1500, 1040, 1560), Box(40, 1700, 700, 1800))

    @Test fun chatWallpaperNeverHidesTheTranslations() {
        // WhatsApp dibuja el fondo de pantalla con una ImageView del tamaño de la conversación.
        assertEquals(emptyList(), Occlusions.select(listOf(Box(0, 200, 1080, 2100)), messages, region))
    }

    @Test fun containersAroundMessagesAreIgnored() {
        assertEquals(emptyList(), Occlusions.select(listOf(Box(560, 1480, 1060, 1580)), messages, region))
    }

    @Test fun mediaAndButtonsBesideMessagesStayExcluded() {
        val photo = Box(600, 300, 1040, 860)
        val forward = Box(500, 500, 580, 580)
        assertEquals(listOf(photo, forward), Occlusions.select(listOf(photo, forward), messages, region))
    }
}
