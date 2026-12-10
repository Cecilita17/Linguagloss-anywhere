package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class WordLayouterTest {
    private val layouter = WordLayouter(FakeMetrics)
    private val style = InterStyle(baseSize = 20f, topSize = 11f, bottomSize = 10f, showTop = true, showBottom = true)

    private fun inter(text: String, lang: Lang = Lang.CHINESE, gloss: (String) -> String? = { null }): List<InterUnit> {
        val units = ZhFx.tools.units(text, lang)
        val p = if (lang == Lang.CHINESE) ZhFx.tools.pinyin(text, units) else units.map { null }
        return units.mapIndexed { i, u -> InterUnit(u.text, p[i], if (u.isWord) gloss(u.text) else null, u.type, u.wordIndex, u.breakBefore) }
    }

    @Test fun wordsAreCellsWithPinyinAboveAndGlossBelow() {
        val l = layouter.layout(inter("我今天想去超市。") { if (it == "超市") "supermercado" else "x" }, style, 1000f)
        assertEquals(1, l.lines.size)
        val line = l.lines[0]
        assertTrue(line.topBaseline < line.baseBaseline && line.baseBaseline < line.bottomBaseline)
        val cell = line.units.first { it.unit.base == "超市" }
        assertEquals("chāoshì", cell.unit.top)
        assertTrue(cell.width >= FakeMetrics.width("supermercado", 10f), "la celda abarca la glosa")
        // La palabra se dibuja entera y centrada: sin espacios artificiales entre 超 y 市.
        assertEquals(cell.x + (cell.width - FakeMetrics.width("超市", 20f)) / 2f, cell.baseX)
    }

    @Test fun tappingAnyCharacterSelectsTheWholeWord() {
        val l = layouter.layout(inter("我今天想去超市。"), style, 1000f)
        val cell = l.lines[0].units.first { it.unit.base == "超市" }
        val y = l.lines[0].top + l.lines[0].baseBaseline - 5f
        val leftChar = cell.baseX + 20f * 0.5f           // centro de 超
        val rightChar = cell.baseX + 20f * 1.5f          // centro de 市
        assertEquals("超市", l.hitTest(leftChar, y)!!.unit.base)
        assertEquals("超市", l.hitTest(rightChar, y)!!.unit.base)
        assertEquals(l.rectsOf(cell.unit.wordIndex).size, 1)
    }

    @Test fun lineBreaksNeverSplitAWordAndAnnotationsStayAligned() {
        val units = inter("我们一起去吃饭，然后去看电影吧。") { "glosa" }
        val l = layouter.layout(units, style, 120f)
        assertTrue(l.lines.size > 1)
        for (line in l.lines) for (p in line.units) {
            assertTrue(p.unit.base == units.firstOrNull { it.base == p.unit.base }?.base, "las unidades no se parten")
            if (p.unit.top != null) assertTrue(p.topX >= p.x - 0.01f && p.topX + FakeMetrics.width(p.unit.top!!, 11f) <= p.x + p.width + 0.01f)
        }
        assertTrue(l.lines.all { line -> line.units.firstOrNull()?.unit?.base != "，" }, "la coma no empieza línea")
    }

    @Test fun multiLineMessagesAndEllipsis() {
        val l = layouter.layout(inter("第一行\n第二行\n第三行", Lang.CHINESE), style, 1000f)
        assertEquals(3, l.lines.size)
        val cut = layouter.layout(inter("第一行\n第二行\n第三行"), style, 1000f, maxLines = 2)
        assertTrue(cut.truncated); assertEquals(2, cut.lines.size); assertEquals("…", cut.lines.last().units.last().unit.base)
    }

    @Test fun wordWiderThanTheLineIsSplitButSelectedAsOneWord() {
        val units = listOf(InterUnit("Donaudampfschifffahrt", type = UnitType.WORD, wordIndex = 0))
        val l = layouter.layout(units, InterStyle(20f, 11f, 10f, false, false), 100f)
        assertTrue(l.lines.size > 1)
        assertEquals(l.lines.size, l.rectsOf(0).size)
        assertTrue(l.lines.all { it.units.all { p -> p.unit.wordIndex == 0 } })
    }

    @Test fun arabicIsLaidOutRightToLeft() {
        val units = inter("مرحبا كيف حالك", Lang.ARABIC)
        val l = layouter.layout(units, InterStyle(20f, 11f, 10f, false, false, rtl = true), 400f)
        val words = l.lines[0].units.filter { it.unit.type == UnitType.WORD }
        assertEquals("مرحبا", words.first().unit.base)
        assertTrue(words[0].x > words[1].x && words[1].x > words[2].x, "la primera palabra va a la derecha")
        assertNotNull(l.hitTest(words[0].x + 1f, 5f))
    }

    @Test fun plainTextHasNoExtraPadding() {
        val units = inter("Hola amigo", Lang.SPANISH)
        val l = layouter.layout(units, InterStyle(20f, 11f, 10f, false, false), 1000f)
        assertEquals(FakeMetrics.width("Hola amigo", 20f), l.width)
    }
}
