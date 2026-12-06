package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RubyLayouterTest {
    /** Han = 1.0*size de ancho; resto = 0.5*size. */
    private val metrics = object : RubyMetrics {
        override fun width(text: String, sizePx: Float) = text.sumOf { if (it.code in 0x4E00..0x9FFF || it == '，' || it == '？' || it == '。') 1.0 else 0.5 }.toFloat() * sizePx
        override fun ascent(sizePx: Float) = sizePx * 0.8f
        override fun descent(sizePx: Float) = sizePx * 0.2f
    }
    private val layouter = RubyLayouter(metrics)
    private fun han(n: Int) = (1..n).map { RubyToken("你", "ni") }

    @Test fun cellIsAsWideAsTheWiderOfCharAndPinyin() {
        val l = layouter.layout(listOf(RubyToken("装", "zhuāng"), RubyToken("你", "nǐ")), 40f, 22f, 1000f)
        val a = l.lines[0].tokens[0]; val b = l.lines[0].tokens[1]
        assertTrue(a.cellWidth > 40f, "pinyin largo ensancha la celda")
        assertEquals(a.cellX + a.cellWidth, b.cellX, 0.01f)           // sin solapamiento
        assertEquals(a.cellX + (a.cellWidth - 40f) / 2f, a.baseX, 0.01f)   // carácter centrado bajo el pinyin
    }

    @Test fun wrapsToWidth() {
        val l = layouter.layout(han(10), 40f, 22f, 170f)   // caben 4 por línea
        assertEquals(listOf(4, 4, 2), l.lines.map { it.tokens.size })
        for (line in l.lines) assertTrue(line.tokens.sumOf { it.cellWidth.toDouble() } <= 170.0 + 0.01)
    }

    @Test fun closingPunctuationNeverStartsALine() {
        val tokens = han(4) + RubyToken("？", null)
        val l = layouter.layout(tokens, 40f, 22f, 170f)
        assertTrue(l.lines.drop(1).none { PinyinConverter.isClosingPunctuation(it.tokens.first().token.base) })
        assertEquals(2, l.lines.size)
    }

    @Test fun lineHeightIncludesPinyinOnlyWhenNeeded() {
        val withRuby = layouter.layout(han(1), 40f, 22f, 500f)
        val without = layouter.layout(listOf(RubyToken("hello", null)), 40f, 22f, 500f)
        assertTrue(withRuby.height > without.height)
        assertTrue(withRuby.lines[0].hasRuby); assertFalse(without.lines[0].hasRuby)
    }

    @Test fun newlinesBreakLines() {
        val l = layouter.layout(listOf(RubyToken("你", "nǐ"), RubyToken("\n", null), RubyToken("好", "hǎo")), 40f, 22f, 500f)
        assertEquals(2, l.lines.size)
    }

    @Test fun truncationEndsWithEllipsisWithinWidth() {
        val l = layouter.layout(han(30), 40f, 22f, 170f, maxLines = 2)
        assertTrue(l.truncated); assertEquals(2, l.lines.size)
        val last = l.lines.last()
        assertEquals("…", last.tokens.last().token.base)
        assertTrue(last.tokens.sumOf { it.cellWidth.toDouble() } <= 170.0 + 0.01)
    }

    @Test fun neverEmptyAndNoCrashOnOversizedToken() {
        assertEquals(1, layouter.layout(emptyList(), 40f, 22f, 100f).lines.size)
        assertEquals(1, layouter.layout(listOf(RubyToken("supercalifragilistic", null)), 40f, 22f, 100f).lines.size)
    }
}
