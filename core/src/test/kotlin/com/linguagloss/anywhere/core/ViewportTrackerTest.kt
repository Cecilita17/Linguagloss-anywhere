package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

class ViewportTrackerTest {
    private fun message(text: String, y: Int, time: String? = null) =
        ChatMessage(text, Box(20, y, 240, y + 40), Side.RECEIVED, timestamp = time)

    @Test fun duplicateMessagesKeepDistinctIdsThroughMotionAndInsertion() {
        val tracker = ViewportTracker()
        val before = tracker.reconcile(listOf(message("Hola", 50), message("Hola", 100), message("Ancla", 180)))
        val ids = before.map { it.trackingId }
        assertNotEquals(ids[0], ids[1])
        var frame = before
        for (delta in listOf(-2, -25, -55, 31, 8)) {
            frame = tracker.reconcile(frame.map { message(it.text, it.bounds.top + delta) }, delta)
            assertEquals(ids, frame.map { it.trackingId })
        }
        val inserted = tracker.reconcile(frame.map { message(it.text, it.bounds.top - 25) } + message("Nuevo", 250))
        assertEquals(ids, inserted.take(3).map { it.trackingId })
        assertNotEquals(ids.last(), inserted.last().trackingId)
    }

    @Test fun keyboardClippingAndNewTimestampDoNotReuseAnotherMessage() {
        val tracker = ViewportTracker()
        val before = tracker.reconcile(listOf(message("Sí", 80, "13:10"), message("Sí", 160, "13:11")))
        val next = tracker.reconcile(listOf(message("Sí", 30, "13:11"), message("Sí", 190, "13:12")))
        assertEquals(before[1].trackingId, next[0].trackingId)
        assertNotEquals(before[0].trackingId, next[1].trackingId)
    }

    @Test fun onlyBoundedKnownDeltasAreUsable() {
        val area = Box(0, 100, 300, 600)
        assertEquals(-20, ViewportTracker.translationForScroll(20, area))
        assertEquals(30, ViewportTracker.translationForScroll(-30, area))
        assertNull(ViewportTracker.translationForScroll(-1, area))
        assertNull(ViewportTracker.translationForScroll(510, area))
    }
}
