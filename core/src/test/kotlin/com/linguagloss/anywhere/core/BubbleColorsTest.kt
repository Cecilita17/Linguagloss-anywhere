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

class PanelColorsTest {
    @Test fun panelsAreReadableInLightAndDarkMode() {
        for (dark in listOf(false, true)) {
            val c = PanelColors.of(dark)
            assertTrue(PanelColors.contrast(c.text, c.background) >= 7.0, "texto (oscuro=$dark)")
            assertTrue(PanelColors.contrast(c.secondary, c.background) >= 4.5, "texto secundario (oscuro=$dark)")
            assertTrue(PanelColors.contrast(c.accent, c.background) >= 4.5, "acento (oscuro=$dark)")
        }
        assertTrue(BubbleColors.isDarkColor(PanelColors.DARK.background)); assertFalse(BubbleColors.isDarkColor(PanelColors.LIGHT.background))
    }

    @Test fun bubbleTextIsReadableOnEveryFallbackBubble() {
        for (dark in listOf(false, true)) for (side in Side.entries) {
            val p = BubbleColors.palette(BubbleColors.fallbackFill(side, dark))
            assertTrue(PanelColors.contrast(p.text, p.fill) >= 4.5, "$side oscuro=$dark (WCAG AA)")
            assertTrue(PanelColors.contrast(p.pinyin, p.fill) >= 4.5, "pinyin $side oscuro=$dark")
            assertTrue(PanelColors.contrast(p.dimText, p.fill) >= 4.0, "glosa $side oscuro=$dark")
        }
    }
}
