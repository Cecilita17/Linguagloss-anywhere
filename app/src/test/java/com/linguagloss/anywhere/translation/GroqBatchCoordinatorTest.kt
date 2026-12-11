package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.SourceSpec
import com.linguagloss.anywhere.core.Translated
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroqBatchCoordinatorTest {
    private val source = SourceSpec(true, Lang.SPANISH)
    private val target = Lang.ENGLISH
    private val options = GroqOptions(enabled = true, whatsapp = true, hasKey = true, context = true)

    @Test fun scrollingBackReusesBatchAcrossCoordinateAndNeighborChanges() = runBlocking {
        val requests = mutableListOf<List<GroqMessage>>()
        val entered = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val saved = CompletableDeferred<Unit>()
        val queue = GroqBatchCoordinator(this, { batch, _, _, _, _ ->
            requests += batch
            entered.complete(Unit)
            finish.await()
            GroqBatch(batch.indices.associateWith { Translated("Hi!", null, Lang.SPANISH, true, options.model.id) }, GroqReport(options.model))
        }, { saved.complete(Unit) }, {})
        val first = message("Qué hacés, che")
        val neighbor = message("Nos vemos mañana")
        queue.submit(listOf(first, neighbor), source, target, options, ChatApp.WHATSAPP)
        withTimeout(2_000) { entered.await() }
        val moved = first.copy(bounds = Box(1, 220, 200, 250))
        queue.submit(listOf(moved), source, target, options, ChatApp.WHATSAPP)
        finish.complete(Unit)
        withTimeout(2_000) { saved.await() }
        queue.submit(emptyList(), source, target, options, ChatApp.WHATSAPP)
        queue.submit(listOf(moved), source, target, options, ChatApp.WHATSAPP)
        delay(100)
        assertEquals(1, requests.size)
        assertEquals(2, requests.single().size)
        assertEquals(listOf(neighbor.text), requests.single()[0].context)
        assertNotNull(queue.lookup(first.text, source, target, options))
        assertEquals(1, queue.cacheHits)
        assertEquals(1, queue.duplicates)
    }

    @Test fun sensitiveTextAndAccessibilityLabelsStayLocal() = runBlocking {
        val sent = CompletableDeferred<List<GroqMessage>>()
        val local = mutableListOf<String>()
        val queue = GroqBatchCoordinator(this, { batch, _, _, _, _ ->
            sent.complete(batch)
            GroqBatch(report = GroqReport(options.model, GroqError.AUTH))
        }, {}, { local += it })
        val safe = message("Traé el mate")
        val code = message("Mi código de verificación es 12345")
        val label = message("Nombre del contacto").copy(hasDirectText = false)
        queue.submit(listOf(code, safe, label), source, target, options, ChatApp.WHATSAPP)
        val batch = withTimeout(2_000) { sent.await() }
        assertEquals(listOf(GroqMessage(safe.text, emptyList())), batch)
        assertTrue(local.containsAll(listOf(code.text, label.text)))
    }

    private fun message(text: String) = ChatMessage(text, Box(1, 20, 200, 50), Side.RECEIVED)
}
