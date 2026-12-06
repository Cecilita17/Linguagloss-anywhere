package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TranslationCacheTest {
    private fun k(t: String, tgt: String = "pl", src: String = "es") = TranslationCache.Key(src, tgt, t)
    private fun tr(s: String) = Translated(s, null, null, true)

    @Test fun evictsLeastRecentlyUsed() {
        val c = TranslationCache<Translated>(2)
        c.put(k("a"), tr("A")); c.put(k("b"), tr("B"))
        c.get(k("a"))                 // a pasa a ser el más reciente
        c.put(k("c"), tr("C"))        // expulsa b
        assertEquals("A", c.get(k("a"))?.target); assertNull(c.get(k("b"))); assertEquals("C", c.get(k("c"))?.target)
        assertEquals(2, c.size())
    }

    @Test fun languageAndSourceModeArePartOfTheKey() {
        val c = TranslationCache<Translated>()
        c.put(k("hola", "pl"), tr("cześć")); c.put(k("hola", "ru"), tr("привет")); c.put(k("hola", "pl", "auto:es"), tr("auto"))
        assertEquals("cześć", c.get(k("hola", "pl"))?.target); assertEquals("привет", c.get(k("hola", "ru"))?.target)
        assertEquals("auto", c.get(k("hola", "pl", "auto:es"))?.target)
    }

    @Test fun clearEmpties() {
        val c = TranslationCache<Translated>(); c.put(k("a"), tr("A")); c.clear(); assertEquals(0, c.size())
    }
}
