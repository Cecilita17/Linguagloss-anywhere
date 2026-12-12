package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.Box
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.Side
import com.linguagloss.anywhere.core.SourceSpec
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.data.CacheAddress
import com.linguagloss.anywhere.data.TranslationBacking
import com.linguagloss.anywhere.data.cacheJson
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class PersistentRecoveryTest {
    @Test fun tenStoredMessagesReopenAcrossCoordinatorRecreationWithZeroRequests() = runBlocking {
        val records = mutableMapOf<CacheAddress, JSONObject>()
        val saved = CompletableDeferred<Unit>()
        val backing = object : TranslationBacking {
            override val enabled = true
            override val revision = 0L
            override fun readAll(addresses: List<CacheAddress>) = synchronized(records) {
                records.filterKeys { it in addresses }
            }
            override fun write(address: CacheAddress, value: JSONObject, expected: Long) {
                synchronized(records) {
                    records[address] = value
                    if (records.size == 10) saved.complete(Unit)
                }
            }
        }
        val messages = (1..10).map { ChatMessage("Mensaje de prueba $it", Box(10, it * 50, 140, it * 50 + 40), Side.RECEIVED) }
        val source = SourceSpec(true, Lang.SPANISH)
        val model = GroqModel.OSS_20B
        val options = GroqOptions(model = model)
        val initial = GroqBatchCoordinator(this, { batch, _, _, _, _ ->
            GroqBatch(batch.indices.associateWith { Translated("你好", null, Lang.SPANISH, true, model.id) },
                GroqReport(model))
        }, {}, {}, storage = backing)
        initial.submit(messages, source, Lang.CHINESE, options, ChatApp.WHATSAPP)
        withTimeout(5_000) { saved.await() }
        initial.clear()
        val loaded = CompletableDeferred<Unit>()
        val reopened = GroqBatchCoordinator(this, { _, _, _, _, _ ->
            error("All translations are already stored")
        }, { loaded.complete(Unit) }, {}, storage = backing)
        val moved = messages.map { it.copy(bounds = Box(15, it.bounds.top - 12, 150, it.bounds.bottom - 12)) }
        reopened.submit(moved, source, Lang.CHINESE, options, ChatApp.WECHAT)
        withTimeout(5_000) { loaded.await() }
        assertEquals(10, moved.count { reopened.lookup(it.text, source, Lang.CHINESE, options) != null })
        assertEquals(0L, reopened.requests)
    }
}
