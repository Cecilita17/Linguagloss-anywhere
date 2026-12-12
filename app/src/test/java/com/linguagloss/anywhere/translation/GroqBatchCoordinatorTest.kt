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

    @Test fun modelAndContextModesHaveIndependentCaches() = runBlocking {
        val requests = kotlinx.coroutines.channels.Channel<GroqModel>(4)
        val results = kotlinx.coroutines.channels.Channel<Unit>(4)
        val text = message("Siempre pude contar con vos")
        val queue = GroqBatchCoordinator(this, { _, _, _, o, _ ->
            requests.send(o.model)
            GroqBatch(mapOf(0 to Translated("我一直都可以依靠你。", null, Lang.SPANISH, true, o.model.id)),
                GroqReport(o.model))
        }, { results.trySend(Unit) }, {})
        queue.submit(listOf(text), source, target, options, ChatApp.WHATSAPP)
        withTimeout(2_000) { results.receive() }
        val alternate = options.copy(model = GroqModel.OSS_120B)
        val noContext = options.copy(context = false)
        assertEquals(null, queue.lookup(text.text, source, target, alternate))
        assertEquals(null, queue.lookup(text.text, source, target, noContext))
        queue.submit(listOf(text), source, target, alternate, ChatApp.WHATSAPP)
        withTimeout(2_000) { results.receive() }
        assertEquals(options.model.id, queue.lookup(text.text, source, target, options)?.model)
        assertEquals(alternate.model.id, queue.lookup(text.text, source, target, alternate)?.model)
        assertEquals(options.model, requests.receive())
        assertEquals(alternate.model, requests.receive())
    }

    @Test fun onlyExplicitRemoteFailureAllowsLocalFallback() {
        val local = Translated("Resultado local", null, Lang.SPANISH, true)
        val cloud = local.copy(target = "Resultado original de Groq", model = options.model.id)
        assertEquals(local, selectTranslation(false, false, local, cloud, null))
        assertEquals(null, selectTranslation(true, true, local, null, null))
        assertEquals(null, selectTranslation(true, false, local, null, GroqError.AUTH))
        assertEquals(GroqError.AUTH.label,
            selectTranslation(true, true, local, null, GroqError.AUTH)?.fallbackReason)
        assertEquals(cloud, selectTranslation(true, true, local, cloud, GroqError.AUTH))
    }

    @Test fun longMessageIsScheduledIndividuallyAndIsNotSentToLocal() = runBlocking {
        val sent = kotlinx.coroutines.channels.Channel<List<GroqMessage>>(4)
        val paragraph = message("Les quería contar cómo seguimos con esto. ".repeat(40))
        val small = message("Qué bueno verte")
        val local = mutableListOf<String>()
        val queue = GroqBatchCoordinator(this, { batch, _, _, _, _ ->
            sent.send(batch)
            GroqBatch(batch.indices.associateWith { Translated("Hola", null, Lang.SPANISH, true, options.model.id) },
                GroqReport(options.model))
        }, {}, { local += it })
        queue.submit(listOf(small, paragraph), source, target, options, ChatApp.WHATSAPP)
        assertEquals(listOf(small.text), withTimeout(2_000) { sent.receive() }.map { it.text })
        assertEquals(listOf(paragraph.text), withTimeout(2_000) { sent.receive() }.map { it.text })
        assertTrue(local.isEmpty())
    }

    @Test fun fillsSpanishOnlyForPreviouslyCachedIncompleteResults() = runBlocking {
        val targets = mutableListOf<Lang>()
        val seenSpanish = CompletableDeferred<Unit>()
        val input = message("That sounds good")
        val another = message("I'll call you later")
        lateinit var queue: GroqBatchCoordinator
        queue = GroqBatchCoordinator(this, { batch, _, requested, o, _ ->
            targets += requested
            if (requested == Lang.SPANISH) assertEquals(listOf(input.text), batch.map { it.text })
            val results = batch.mapIndexed { index, item ->
                val translation = when {
                    requested == Lang.SPANISH -> Translated("Suena bien", "Suena bien", Lang.ENGLISH, true, o.model.id)
                    item.text == input.text -> Translated("听起来不错", null, Lang.ENGLISH, true, o.model.id)
                    else -> Translated("我晚点给你打电话", "Te llamo más tarde", Lang.ENGLISH, true, o.model.id)
                }
                index to translation
            }.toMap()
            GroqBatch(results, GroqReport(o.model))
        }, {
            if (queue.lookup(input.text, source, Lang.CHINESE, options)?.spanish != null) seenSpanish.complete(Unit)
        }, {})
        val messages = listOf(input, another)
        queue.submit(messages, source, Lang.CHINESE, options, ChatApp.WHATSAPP)
        delay(80)
        queue.submit(messages, source, Lang.CHINESE, options, ChatApp.WHATSAPP, wantSpanish = true)
        withTimeout(2_000) { seenSpanish.await() }
        assertEquals(listOf(Lang.CHINESE, Lang.SPANISH), targets)
        assertEquals("听起来不错", queue.lookup(input.text, source, Lang.CHINESE, options)?.target)
        assertEquals("Suena bien", queue.lookup(input.text, source, Lang.CHINESE, options)?.spanish)
    }

    private fun message(text: String) = ChatMessage(text, Box(1, 20, 200, 50), Side.RECEIVED)
}
