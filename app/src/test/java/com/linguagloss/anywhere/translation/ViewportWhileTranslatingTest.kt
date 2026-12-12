package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.SourceSpec
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.core.ViewportTracker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewportWhileTranslatingTest {
    @Test fun cachedMessagesMoveWhileNewMessagesWaitForGroq() = runTest {
        for (app in ChatApp.entries) for (latency in listOf(2_000L, 10_000L)) {
            val source = SourceSpec(false, Lang.SPANISH)
            val target = Lang.CHINESE
            val options = GroqOptions()
            val tracker = ViewportTracker()
            val old = ChatMessage("Mensaje guardado", Box(10, 100, 220, 140), Side.RECEIVED)
            var calls = 0
            val coordinator = GroqBatchCoordinator(this, { batch, _, _, _, _ ->
                calls++
                if (calls > 1) delay(latency)
                GroqBatch(batch.indices.associateWith {
                    Translated("你好", null, Lang.SPANISH, true, options.model.id)
                }, GroqReport(options.model))
            }, {}, {})
            val first = tracker.reconcile(listOf(old)).single()
            coordinator.submit(listOf(first), source, target, options, app)
            advanceTimeBy(40)
            runCurrent()

            val incoming = old.copy(text = "Mensaje nuevo y largo ".repeat(30), bounds = Box(10, 140, 260, 310))
            val next = tracker.reconcile(listOf(old.copy(bounds = Box(10, 60, 220, 100)), incoming))
            coordinator.submit(next, source, target, options, app)
            advanceTimeBy(40)
            runCurrent()
            assertEquals(first.trackingId, next.first().trackingId)
            assertNotNull(coordinator.lookup(old.text, source, target, options))
            assertNull(coordinator.lookup(incoming.text, source, target, options))

            val reversed = tracker.reconcile(listOf(old.copy(bounds = Box(10, 80, 220, 120)), incoming))
            coordinator.submit(reversed, source, target, options, app)
            assertEquals(first.trackingId, reversed.first().trackingId)
            advanceTimeBy(latency)
            runCurrent()
            assertNotNull(coordinator.lookup(incoming.text, source, target, options))
            coordinator.submit(listOf(first), source, target, options, app)
            advanceTimeBy(40)
            assertEquals(2, calls)
        }
    }
}
