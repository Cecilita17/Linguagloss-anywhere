package com.linguagloss.anywhere.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PreservingTranslatorTest {
    @Test fun keepsNewlinesWhenEngineDropsThem() = runTest {
        val flat = Translator { t, _, _ -> t.replace('\n', ' ').uppercase() }
        val out = PreservingTranslator(flat).translate("hola\nchau", Lang.SPANISH, Lang.POLISH)
        assertEquals("HOLA\nCHAU", out)
    }

    @Test fun restoresDroppedEmoji() = runTest {
        val noEmoji = Translator { _, _, _ -> "Cześć" }
        val out = PreservingTranslator(noEmoji).translate("😂 hola 🎉🎉", Lang.SPANISH, Lang.POLISH)
        assertEquals("😂 Cześć 🎉🎉", out.replace("  ", " "))
    }

    @Test fun leavesGoodTranslationsAlone() = runTest {
        val good = Translator { _, _, _ -> "Cześć 😂" }
        assertEquals("Cześć 😂", PreservingTranslator(good).translate("hola 😂", Lang.SPANISH, Lang.POLISH))
    }
}
