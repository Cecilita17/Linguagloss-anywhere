package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.SourceSpec
import com.linguagloss.anywhere.core.TextClassifier
import com.linguagloss.anywhere.core.Translated
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Main-thread scheduler. One active batch; subsequent batches use the latest visible messages. */
internal class GroqBatchCoordinator(
    private val scope: CoroutineScope,
    private val translate: suspend (List<GroqMessage>, SourceSpec, Lang, GroqOptions, ChatApp) -> GroqBatch,
    private val onResult: () -> Unit,
    private val fallback: (Collection<String>) -> Unit,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class Key(val source: SourceSpec, val target: Lang, val model: GroqModel, val contextual: Boolean, val message: GroqMessage, val prompt: Int = GroqProtocol.PROMPT_VERSION)
    private data class Failure(val attempts: Int, val at: Long, val reason: GroqError)
    private class LruMap<K, V>(private val capacity: Int) : LinkedHashMap<K, V>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > capacity
    }

    private val cache = LruMap<Key, Translated>(400)
    private val failures = LruMap<Key, Failure>(400)
    // Freeze the first verified nearby context for a text in this conversation. Scrolling
    // changes which neighbors can be read, so selecting them again would invalidate the key.
    private val contexts = LruMap<String, List<String>>(400)
    private var job: Job? = null
    private var pending = emptySet<Key>()
    private var visible = emptyList<Key>()
    var cacheHits = 0L
        private set
    var duplicates = 0L
        private set

    var latest: GroqReport? = null
        private set
    var latestSuccess: GroqReport? = null
        private set
    var latestError: GroqReport? = null
        private set
    var translatedCount = 0L
        private set
    private var excludedTexts = emptyMap<String, GroqError>()

    private fun key(text: String, source: SourceSpec, target: Lang, options: GroqOptions) =
        Key(source, target, options.model, options.context,
            GroqMessage(text, if (options.context) contexts[text].orEmpty() else emptyList()))

    fun lookup(text: String, source: SourceSpec, target: Lang, options: GroqOptions) =
        cache[key(text, source, target, options)]

    fun failure(text: String, source: SourceSpec, target: Lang, options: GroqOptions): GroqError? =
        excludedTexts[text] ?: failures[key(text, source, target, options)]?.reason

    fun retryVisible(texts: Collection<String>, source: SourceSpec, target: Lang, options: GroqOptions) {
        cancelWork()
        for (text in texts) {
            val key = key(text, source, target, options)
            cache.remove(key)
            failures.remove(key)
        }
    }

    fun resetFailures() = failures.clear()

    fun submit(messages: List<ChatMessage>, source: SourceSpec, target: Lang, options: GroqOptions, app: ChatApp) {
        val texts = messages.map { it.text }
        val eligible = messages.map {
            it.hasDirectText && it.text.length <= GroqProtocol.MAX_INPUT &&
                TextClassifier.isTranslatable(it.text) && isShareable(it.text)
        }
        val excluded = texts.filterIndexed { index, text -> !eligible[index] && TextClassifier.isTranslatable(text) }
        excludedTexts = excluded.associateWith {
            if (it.length > GroqProtocol.MAX_INPUT) GroqError.TOO_LONG else GroqError.PRIVATE
        }
        if (options.fallback && excluded.isNotEmpty()) fallback(excluded)
        val keys = texts.mapIndexedNotNull { index, text ->
            if (!eligible[index]) return@mapIndexedNotNull null
            val context = if (!options.context) emptyList() else contexts.get(text) ?: run {
                val nearby = ((index - 2)..(index + 2)).mapNotNull { neighbor ->
                    texts.getOrNull(neighbor)?.takeIf { it != text && it.length <= 160 && eligible[neighbor] }
                }.distinct().take(2)
                contexts.put(text, nearby)
                nearby
            }
            Key(source, target, options.model, options.context, GroqMessage(text, context))
        }.distinct()
        cacheHits += keys.count { it !in visible && cache.get(it) != null }
        duplicates += keys.count { it in pending }
        val changed = keys.toSet() != visible.toSet()
        visible = keys
        if (!changed || job?.isActive == true) return
        job = scope.launch {
            // Batch viewport changes occurring across adjacent accessibility frames.
            delay(35)
            while (true) {
                val now = clock()
                val missing = visible.filter { cache.get(it) == null }
                val unavailable = missing.filter {
                    failures.get(it)?.let { failure -> failure.attempts >= 2 || now - failure.at < 30_000 } == true
                }
                if (options.fallback && unavailable.isNotEmpty()) fallback(unavailable.map { it.message.text })
                var chars = 0
                val candidates = missing.filter { it !in unavailable }
                val batch = if ((candidates.firstOrNull()?.message?.text?.length ?: 0) > 1000) candidates.take(1)
                    else candidates.take(6).takeWhile {
                        chars += it.message.text.length
                        it.message.text.length <= 1000 && chars <= 1500
                    }
                if (batch.isEmpty()) break
                pending = batch.toSet()
                val result = try {
                    translate(batch.map { it.message }, source, target, options, app)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    GroqBatch(report = GroqReport(options.model, GroqError.NETWORK))
                }
                pending = emptySet()
                latest = result.report
                if (result.translations.isNotEmpty()) latestSuccess = result.report
                if (result.report.error != null) latestError = result.report
                batch.forEachIndexed { index, key ->
                    val translated = result.translations[index]
                    if (translated != null) {
                        cache.put(key, translated)
                        translatedCount++
                        failures.remove(key)
                    } else {
                        failures.put(key, Failure((failures.get(key)?.attempts ?: 0) + 1, clock(), result.report.error ?: GroqError.INVALID))
                    }
                }
                val failed = batch.filter { cache[it] == null }
                if (options.fallback && failed.isNotEmpty()) fallback(failed.map { it.message.text })
                onResult()
                if (result.translations.isEmpty() && result.report.error !in setOf(GroqError.INVALID, GroqError.TRUNCATED)) {
                    for (key in visible.filter { cache[it] == null && it !in batch }) {
                        failures[key] = Failure(1, clock(), result.report.error ?: GroqError.INVALID)
                        if (options.fallback) fallback(listOf(key.message.text))
                    }
                    onResult()
                    break
                }
            }
        }
    }

    fun hideViewport() { visible = emptyList() }

    fun cancelWork() {
        job?.cancel()
        pending = emptySet()
        visible = emptyList()
        excludedTexts = emptyMap()
    }

    fun reset() {
        cancelWork()
        contexts.clear()
    }

    fun clear() {
        reset()
        failures.clear()
        cache.clear()
    }

    private fun isShareable(text: String): Boolean = text.isNotBlank() && !sensitive.containsMatchIn(text)

    private companion object {
        val sensitive = Regex(
            """https?://|www\.|[\w.+-]+@[\w.-]+\.[a-z]{2,}|(?:\+?\d[\s().-]*){7,}|\b\d{4,8}\b|\b(?:contraseña|password|passcode|c[oó]digo de verificaci[oó]n|otp|pin|cbu|cvu|dni|cuit)\b""",
            RegexOption.IGNORE_CASE,
        )
    }
}
