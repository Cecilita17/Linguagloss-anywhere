package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StabilityTest {
    @Test fun scrollGateHidesUntilQuiet() {
        val g = ScrollGate(150)
        assertTrue(g.isStable(0))                  // nunca hubo scroll
        g.onScroll(1000)
        assertFalse(g.isStable(1100)); assertEquals(50, g.remainingMs(1100))
        g.onScroll(1120)                           // desplazamiento rápido: sigue inestable
        assertFalse(g.isStable(1200))
        assertTrue(g.isStable(1280)); assertEquals(0, g.remainingMs(1280))
    }

    @Test fun detectorNeedsTwoEqualSnapshots() {
        val a = listOf(ChatMessage("x", Box(0, 0, 10, 10), Side.SENT))
        val b = listOf(ChatMessage("x", Box(0, 40, 10, 50), Side.SENT))
        val d = StabilityDetector()
        assertFalse(d.update(StabilityDetector.signature(a)))
        assertFalse(d.update(StabilityDetector.signature(b)))   // se movió
        assertTrue(d.update(StabilityDetector.signature(b)))    // quieto
        d.reset(); assertFalse(d.update(StabilityDetector.signature(b)))
    }
}
