package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.overlay.ButtonState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GroqProtocolTest {
    private val model = GroqModel.OSS_120B
    private val source = listOf(GroqMessage("Estos días estuve reflexionando mucho.", emptyList()))
    private val report = GroqReport(model)

    private fun response(content: String, finish: String = "stop") = JSONObject().put("choices",
        JSONArray().put(JSONObject().put("finish_reason", finish)
            .put("message", JSONObject().put("content", content).put("reasoning", "private chain"))))

    @Test fun finalContentHasProvenanceAndIgnoresReasoning() {
        val content = """{"results":[{"id":0,"source":"es","target":"这几天我想了很多。","spanish":"debe usar el original"}]}"""
        val result = GroqProtocol.parse(response(content), source, Lang.CHINESE, report)
        assertNull(result.report.error)
        assertEquals("这几天我想了很多。", result.translations[0]?.target)
        assertEquals(source[0].text, result.translations[0]?.spanish)
        assertEquals(model.id, result.translations[0]?.model)
    }

    @Test fun invalidAndTruncatedResponsesHaveDistinctErrors() {
        val invalid = GroqProtocol.parse(response("bad JSON"), source, Lang.CHINESE, report)
        assertEquals(GroqError.INVALID, invalid.report.error)
        val truncated = GroqProtocol.parse(response("{", "length"), source, Lang.CHINESE, report)
        assertEquals(GroqError.TRUNCATED, truncated.report.error)
        assertTrue(truncated.translations.isEmpty())
    }

    @Test fun malformedItemDoesNotInvalidateValidNeighbors() {
        val content = """{"results":[{"id":0,"source":"es","target":"你好","spanish":"Hola"},{"id":1,"target":false}]}"""
        val result = GroqProtocol.parse(response(content), source + source, Lang.CHINESE, report)
        assertEquals(setOf(0), result.translations.keys)
        assertEquals(GroqError.INVALID, result.report.error)
    }

    @Test fun optionalLanguageMetadataDoesNotDiscardUsableTarget() {
        val content = """{"results":[{"id":0,"source":"es-AR","target":"我想了很多","spanish":""}]}"""
        val result = GroqProtocol.parse(response(content), source, Lang.CHINESE, report)
        assertNull(result.report.error)
        assertEquals(source[0].text, result.translations[0]?.spanish)
        val uncertain = content.replace("es-AR", "und")
        assertEquals("我想了很多", GroqProtocol.parse(response(uncertain), source, Lang.CHINESE, report)
            .translations[0]?.target)
    }

    @Test fun retriesOnlyMissingMessagesAndRemapsIds() = kotlinx.coroutines.runBlocking {
        val messages = source + GroqMessage("¿Venís hoy?", emptyList())
        val calls = mutableListOf<List<GroqMessage>>()
        val result = GroqProtocol.recover(messages) { batch ->
            calls += batch
            val content = if (calls.size == 1) {
                """{"results":[{"id":0,"source":"es","target":"我想了很多","spanish":""}]}"""
            } else {
                """{"results":[{"id":0,"source":"es","target":"你今天来吗？","spanish":""}]}"""
            }
            GroqProtocol.parse(response(content), batch, Lang.CHINESE, report.copy(output = 20))
        }
        assertEquals(listOf(messages, listOf(messages[1])), calls)
        assertEquals("你今天来吗？", result.translations[1]?.target)
        assertEquals(40L, result.report.output)
        assertNull(result.report.error)
    }

    @Test fun completeInvalidBatchSplitsOnceWithoutRetryingHttpFailures() = kotlinx.coroutines.runBlocking {
        val messages = source + source
        val calls = mutableListOf<Int>()
        val result = GroqProtocol.recover(messages) { batch ->
            calls += batch.size
            GroqBatch(report = report.copy(error = if (calls.size == 1) GroqError.INVALID else GroqError.RATE))
        }
        assertEquals(listOf(2, 1), calls)
        assertEquals(GroqError.RATE, result.report.error)
    }

    @Test fun copiedShorthandWithoutMandarinStaysPendingForRetry() {
        for (text in listOf("Lol", "Open the door pls", "jajaja")) {
            val content = JSONObject().put("results", JSONArray().put(JSONObject()
                .put("id", 0).put("source", "zh").put("spanish", "").put("target", text))).toString()
            val messages = listOf(GroqMessage(text, emptyList()))
            val result = GroqProtocol.parse(response(content), messages, Lang.CHINESE, report)
            assertEquals(GroqError.INVALID, result.report.error)
            assertTrue(result.translations.isEmpty())
        }
        val content = """{"results":[{"id":0,"source":"zh","target":"哈哈","spanish":"jaja"}]}"""
        val result = GroqProtocol.parse(response(content), listOf(GroqMessage("Loll", emptyList())), Lang.CHINESE, report)
        assertEquals("哈哈", result.translations[0]?.target)
    }

    @Test fun absentSpanishKeepsThePrimaryButDoesNotMarkItComplete() {
        val raw = """{"results":[{"id":0,"source":"en","target":"我明白了。","spanish":""}]}"""
        val messages = listOf(GroqMessage("I understand.", emptyList()))
        val translated = GroqProtocol.parse(response(raw), messages, Lang.CHINESE, report).translations.getValue(0)
        assertEquals("我明白了。", translated.target)
        assertNull(translated.spanish)
        assertFalse(translated.spanishDone)
    }

    @Test fun mapsHttpFailures() {
        assertEquals(GroqError.AUTH, GroqProtocol.error(401))
        assertEquals(GroqError.FORBIDDEN, GroqProtocol.error(403))
        assertEquals(GroqError.RATE, GroqProtocol.error(429))
        assertEquals(GroqError.SERVER, GroqProtocol.error(500))
        assertNull(GroqProtocol.error(200))
    }

    @Test fun longTextSplitsAtBoundariesWithoutDroppingText() {
        val text = "La primera parte. ".repeat(40) + "\n\n" +
            "Otro párrafo con emoji 👋🏽 y mandarín 中文. ".repeat(80)
        val chunks = GroqProtocol.chunks(text)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 1000 })
        assertTrue(chunks.first().endsWith("\n"))
        assertEquals(text, chunks.joinToString(""))
    }

    @Test fun indicatorsDescribeActualTranslations() {
        assertEquals(ButtonState.AI, ButtonState.resolve(listOf(model.id), false, false, true))
        assertEquals(ButtonState.ML, ButtonState.resolve(listOf("ML Kit", "ML Kit"), false, false, true))
        assertEquals(ButtonState.FALLBACK, ButtonState.resolve(listOf("ML Kit"), true, false, true))
        assertEquals(ButtonState.MIX, ButtonState.resolve(listOf(model.id, "ML Kit"), true, false, true))
        assertEquals(ButtonState.ERROR, ButtonState.resolve(emptyList(), false, true, true))
        assertEquals(ButtonState.WAITING, ButtonState.resolve(emptyList(), false, false, true))
    }
}
