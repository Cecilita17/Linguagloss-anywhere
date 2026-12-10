package com.linguagloss.anywhere.overlay

import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.BubbleColors
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.LayeredPlan
import com.linguagloss.anywhere.core.Side
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OverlayPositionTest {
    @Test fun sameBubbleReusesBlocksAndMovesFillClipAndWordTogether() {
        val message = ChatMessage("Vamos al súper", Box(10, 100, 70, 130), Side.RECEIVED,
            listOf(Box(60, 120, 75, 130)))
        val moved = message.copy(bounds = Box(15, 45, 75, 75), avoid = listOf(Box(65, 65, 80, 75)))
        val plan = LayeredPlan(message.bounds, Box(10, 100, 58, 130), emptyList(), 12f, 2,
            null, false, false, message.avoid)
        val hit = WordHit(Box(12, 101, 35, 120), "m1:0:0", "超市", 0, Lang.CHINESE,
            "超市", "chao1 shi4", null)
        val original = DrawItem(plan, emptyList(), BubbleColors.palette(0xffdddddd.toInt()), listOf(hit), message)

        val result = original.at(moved, 4)

        assertEquals(message.relative(), moved.relative())
        assertSame(original.blocks, result.blocks)
        assertEquals(moved.bounds, result.plan.fill)
        assertEquals(moved.avoid, result.plan.clipOut)
        assertEquals(Box(17, 46, 40, 65), result.hits.single().box)
        assertEquals("m4:0:0", result.hits.single().group)
        assertNotEquals(message.relative(), moved.copy(bounds = moved.bounds.copy(bottom = 79)).relative())
    }
}
