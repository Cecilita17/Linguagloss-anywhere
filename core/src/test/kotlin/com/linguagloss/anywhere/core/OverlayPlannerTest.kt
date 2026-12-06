package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OverlayPlannerTest {
    private val planner = OverlayPlanner(Fx.FakeMeasurer(), Fx.DENSITY)
    private val base = 48f // 16sp a densidad 3
    private fun msg(text: String, w: Int = 500, h: Int = 60, avoid: List<Box> = emptyList()) =
        ChatMessage(text, Box(100, 500, 100 + w, 500 + h), Side.RECEIVED, avoid)

    @Test fun shortTranslationFitsAtBaseSize() {
        val p = planner.plan(msg("Hola"), "Cześć", base, false)!!
        assertEquals(base, p.sizePx); assertFalse(p.truncated)
        assertTrue(msg("Hola").bounds.contains(p.textBox))
    }

    @Test fun longerTranslationShrinksWithinLimits() {
        val m = msg("Hola, ¿cómo estás hoy?", w = 500, h = 60)
        val tr = "Cześć, jak się masz dzisiaj?"   // 28 chars → 2 líneas a 48px, 1 línea a ~35px
        val p = planner.plan(m, tr, base, false)!!
        assertTrue(p.sizePx < base && p.sizePx >= base * 0.65f - 0.5f, "size=${p.sizePx}")
        assertFalse(p.truncated)
    }

    @Test fun tooLongIsTruncatedNeverOverflowing() {
        val m = msg("Sí", w = 300, h = 60)
        val tr = "Zdecydowanie tak, to jest bardzo długie tłumaczenie które nie zmieści się w małej bańce"
        val p = planner.plan(m, tr, base, false)!!
        assertTrue(p.truncated); assertNotNull(p.maxLines)
        assertTrue(p.maxLines!! * Fx.FakeMeasurer().lineHeight(p.sizePx) <= m.bounds.height)
        assertTrue(m.bounds.contains(p.textBox))
    }

    @Test fun boxTooSmallForOneLine_keepsOriginal() {
        assertNull(planner.plan(msg("Sí", w = 300, h = 20), "Tak, oczywiście że tak", base, false))
    }

    @Test fun bilingualOnlyWhenBothFit() {
        val roomy = msg("Hola", w = 600, h = 200)
        assertTrue(planner.plan(roomy, "Cześć", base, true)!!.showOriginal)
        val tight = msg("Hola", w = 600, h = 60)
        val p = planner.plan(tight, "Cześć", base, true)!!
        assertFalse(p.showOriginal)   // cae a modo inmersivo
    }

    @Test fun timeOnTheRightReservesWidthAndIsClippedOut() {
        val time = Box(480, 520, 600, 560)
        val m = msg("Hola", w = 500, h = 60, avoid = listOf(time))
        val p = planner.plan(m, "Cześć", base, false)!!
        assertTrue(p.textBox.right <= time.left)
        assertEquals(listOf(time), p.clipOut)
    }

    @Test fun timeBelowReservesHeight() {
        val time = Box(100, 590, 400, 640)
        val m = ChatMessage("Hola", Box(100, 500, 600, 650), Side.RECEIVED, listOf(time))
        val p = planner.plan(m, "Cześć", base, false)!!
        assertTrue(p.textBox.bottom <= time.top)
    }

    @Test fun chineseWideGlyphsAccountedFor() {
        val m = msg("Hola, ¿cómo estás?", w = 400, h = 60)
        val p = planner.plan(m, "你好，你最近怎么样？我很想你，希望一切都好", base, false)!!
        assertTrue(p.sizePx < base || p.truncated)
        assertTrue(m.bounds.contains(p.textBox))
    }

    @Test fun neverExceedsOriginalBounds_forManyInputs() {
        val texts = listOf("Cześć", "A".repeat(200), "ب".repeat(80), "字".repeat(60), "x\ny\nz")
        for (t in texts) for (h in listOf(30, 60, 120, 300)) {
            val m = msg("orig", w = 420, h = h)
            val p = planner.plan(m, t, base, true) ?: continue
            assertTrue(m.bounds.contains(p.textBox), "text=$t h=$h")
        }
    }
}
