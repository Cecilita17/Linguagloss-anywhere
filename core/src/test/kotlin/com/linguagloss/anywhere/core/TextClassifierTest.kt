package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextClassifierTest {
    @Test fun times() {
        for (t in listOf("10:35", "9:05", "10:35 a. m.", "3:07 PM", "0:12", "21.45"))
            assertTrue(TextClassifier.isTimeLike(t), t)
        for (t in listOf("a las 10:35", "hola", "10:35 llego"))
            assertFalse(TextClassifier.isTimeLike(t), t)
    }

    @Test fun urls() {
        for (t in listOf("https://example.com/a?b=1", "www.ejemplo.com", "ejemplo.com.ar/ruta", "http://x.io"))
            assertTrue(TextClassifier.isUrlOnly(t), t)
        for (t in listOf("mirá https://example.com", "hola", "qué onda. nada"))
            assertFalse(TextClassifier.isUrlOnly(t), t)
    }

    @Test fun dateSeparators() {
        for (t in listOf("HOY", "Ayer", "12/11/2026", "12 de noviembre de 2026", "Lunes", "5 de mayo"))
            assertTrue(TextClassifier.isDateSeparator(t), t)
        assertFalse(TextClassifier.isDateSeparator("Nos vemos el lunes que viene"))
    }

    @Test fun translatable() {
        assertTrue(TextClassifier.isTranslatable("¿Qué hacés, fiera?"))
        assertTrue(TextClassifier.isTranslatable("ok"))
        assertFalse(TextClassifier.isTranslatable("😂😂"))
        assertFalse(TextClassifier.isTranslatable("1234"))
        assertFalse(TextClassifier.isTranslatable("Leído"))
        assertFalse(TextClassifier.isTranslatable("a"))
    }

    @Test fun rtlDetection() {
        assertTrue(TextClassifier.isRtl("مرحبا كيف حالك"))
        assertTrue(TextClassifier.isRtl("123 مرحبا"))
        assertFalse(TextClassifier.isRtl("你好，最近怎么样？"))
        assertFalse(TextClassifier.isRtl("Hello"))
        assertEquals(true, Lang.ARABIC.rtl)
    }
}
