package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BubbleColorsTest {
    private val green = 0xFFD9FDD3.toInt()
    private val darkGreen = 0xFF005C4B.toInt()

    @Test fun picksDominantColor() {
        val c = BubbleColors.pick(intArrayOf(green, green, green, 0xFF8899AA.toInt()))
        assertNotNull(c); assertEquals(green and 0xFFFFFF, c and 0xFFFFFF, "cuantización no debe desplazar el color")
    }

    @Test fun rejectsBlankAndScatteredSamples() {
        assertNull(BubbleColors.pick(intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt())))      // captura bloqueada
        assertNull(BubbleColors.pick(intArrayOf(0x00112233, 0x00112233)))                      // transparente
        assertNull(BubbleColors.pick(intArrayOf(0xFF102030.toInt(), 0xFF8090A0.toInt(), 0xFFE0D0C0.toInt(), 0xFF40A0F0.toInt())))
        assertNull(BubbleColors.pick(IntArray(0)))
    }

    @Test fun textColorFollowsLuminance() {
        assertTrue(BubbleColors.isDarkColor(darkGreen)); assertFalse(BubbleColors.isDarkColor(green))
        val onDark = BubbleColors.palette(darkGreen); val onLight = BubbleColors.palette(green)
        assertTrue(BubbleColors.luminance(onDark.text) > 0.7); assertTrue(BubbleColors.luminance(onLight.text) < 0.1)
    }

    @Test fun fallbackDiffersBySideAndTheme() {
        assertTrue(BubbleColors.fallbackFill(Side.SENT, false) != BubbleColors.fallbackFill(Side.RECEIVED, false))
        assertTrue(BubbleColors.isDarkColor(BubbleColors.fallbackFill(Side.RECEIVED, true)))
        assertFalse(BubbleColors.isDarkColor(BubbleColors.fallbackFill(Side.RECEIVED, false)))
    }
}
