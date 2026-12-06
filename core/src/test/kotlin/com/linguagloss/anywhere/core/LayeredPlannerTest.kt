package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LayeredPlannerTest {
    private val planner = LayeredPlanner(FakeLayerMeasurer(), Fx.DENSITY)
    private val base = 48f
    private fun msg(w: Int = 600, h: Int = 60, avoid: List<Box> = emptyList()) =
        ChatMessage("Hola, ¿cómo estás?", Box(100, 500, 100 + w, 500 + h), Side.RECEIVED, avoid)
    private val zh = Layer(LayerKind.TARGET_RUBY, "你好吗")
    private val es = Layer(LayerKind.SPANISH, "Hola, ¿cómo estás?")

    @Test fun threeLayersWhenThereIsRoom() {
        val p = planner.plan(msg(h = 300), listOf(zh, es), base)!!
        assertEquals(listOf(LayerKind.TARGET_RUBY, LayerKind.SPANISH), p.layers.map { it.kind })
        assertFalse(p.droppedLayers); assertFalse(p.hasMore)
    }

    @Test fun spanishDroppedFirstThenPinyin() {
        // pinyin + chino caben (≈ 48*1.75=84) pero no con español
        val a = planner.plan(msg(h = 100), listOf(zh, es), base)!!
        assertEquals(listOf(LayerKind.TARGET_RUBY), a.layers.map { it.kind }); assertTrue(a.droppedLayers); assertTrue(a.hasMore)
        // ni el pinyin cabe: solo caracteres
        val b = planner.plan(msg(h = 62), listOf(zh, es), base)!!
        assertEquals(listOf(LayerKind.TARGET), b.layers.map { it.kind }); assertTrue(b.hasMore)
    }

    @Test fun doesNotShrinkLetterBeyondTheLimit() {
        val p = planner.plan(msg(w = 200, h = 70), listOf(Layer(LayerKind.TARGET, "你好你好你好你好你好")), base)!!
        assertTrue(p.sizePx >= base * 0.75f - 0.01f, "size=${p.sizePx}")
    }

    @Test fun overflowIsTruncatedAndFlagged() {
        val long = Layer(LayerKind.TARGET, "字".repeat(80))
        val p = planner.plan(msg(w = 400, h = 130), listOf(long), base)!!
        assertTrue(p.truncated && p.hasMore); assertNotNull(p.maxLines)
        assertTrue(p.maxLines!! * FakeLayerMeasurer().lineHeight(long, p.sizePx) <= 130)
    }

    @Test fun keepsOriginalWhenNotEvenOneLineFits() {
        assertNull(planner.plan(msg(h = 20), listOf(Layer(LayerKind.TARGET, "你好")), base))
    }

    @Test fun timeOnTheRightReservesWidthAndIsClippedOut() {
        val time = Box(620, 520, 700, 560)
        val p = planner.plan(msg(w = 600, h = 60, avoid = listOf(time)), listOf(Layer(LayerKind.TARGET, "Hi")), base)!!
        assertTrue(p.textBox.right <= time.left); assertEquals(listOf(time), p.clipOut)
    }

    @Test fun timeBelowReservesHeight() {
        val time = Box(100, 590, 400, 640)
        val m = ChatMessage("x", Box(100, 500, 700, 650), Side.RECEIVED, listOf(time))
        assertTrue(planner.plan(m, listOf(Layer(LayerKind.TARGET, "Hi")), base)!!.textBox.bottom <= time.top)
    }

    @Test fun neverExceedsOriginalBounds() {
        val texts = listOf("Hi", "A".repeat(200), "ب".repeat(80), "字".repeat(60), "x\ny\nz")
        for (t in texts) for (h in listOf(30, 60, 120, 300)) for (layers in listOf(
            listOf(Layer(LayerKind.TARGET, t)), listOf(Layer(LayerKind.TARGET_RUBY, t), es)
        )) {
            val m = msg(w = 420, h = h)
            val p = planner.plan(m, layers, base) ?: continue
            assertTrue(m.bounds.contains(p.textBox), "text=$t h=$h")
        }
    }
}
