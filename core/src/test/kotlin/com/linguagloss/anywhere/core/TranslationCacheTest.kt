package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TranslationCacheTest {
    private fun k(t: String, tgt: String = "pl") = TranslationCache.Key("es", tgt, t)

    @Test fun evictsLeastRecentlyUsed() {
        val c = TranslationCache(2)
        c.put(k("a"), "A"); c.put(k("b"), "B")
        c.get(k("a"))                 // a pasa a ser el más reciente
        c.put(k("c"), "C")            // expulsa b
        assertEquals("A", c.get(k("a"))); assertNull(c.get(k("b"))); assertEquals("C", c.get(k("c")))
        assertEquals(2, c.size())
    }

    @Test fun languageIsPartOfTheKey() {
        val c = TranslationCache()
        c.put(k("hola", "pl"), "cześć"); c.put(k("hola", "ru"), "привет")
        assertEquals("cześć", c.get(k("hola", "pl"))); assertEquals("привет", c.get(k("hola", "ru")))
    }

    @Test fun clearEmpties() {
        val c = TranslationCache(); c.put(k("a"), "A"); c.clear(); assertEquals(0, c.size())
    }
}
