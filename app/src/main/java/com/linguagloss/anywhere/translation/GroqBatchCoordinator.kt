package com.linguagloss.anywhere.translation

import android.os.SystemClock
import android.util.LruCache
import com.linguagloss.anywhere.core.ChatApp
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
    private val provider: GroqTranslationProvider,
    private val onResult: () -> Unit,
    private val fallback: (Collection<String>) -> Unit,
) {
    private data class Key(val source: SourceSpec, val target: Lang, val model: GroqModel, val message: GroqMessage)
    private data class Failure(val attempts: Int, val at: Long)
    private val cache = LruCache<Key, Translated>(400)
    private val failures = LruCache<Key, Failure>(400)
    // Freeze the first verified nearby context for a text in this conversation. Scrolling
    // changes which neighbors can be read, so selecting them again would invalidate the key.
    private val contexts = LruCache<String, List<String>>(400)
    private var job: Job? = null
    private var pending = emptySet<Key>()
    private var visible = emptyList<Key>()
    var cacheHits = 0L
        private set
    var duplicates = 0L
        private set

    fun lookup(text: String, source: SourceSpec, target: Lang, options: GroqOptions): Translated? =
        cache.get(Key(source, target, options.model, GroqMessage(text,
            if (options.context) contexts.get(text).orEmpty() else emptyList())))

    fun submit(texts: List<String>, source: SourceSpec, target: Lang, options: GroqOptions, app: ChatApp) {
        val eligible = texts.map { TextClassifier.isTranslatable(it) && isShareable(it) }
        val excluded = texts.filterIndexed { index, _ -> !eligible[index] }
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
            Key(source, target, options.model, GroqMessage(text, context))
        }.distinct()
        cacheHits += keys.count { it !in visible && cache.get(it) != null }
        duplicates += keys.count { it in pending }
        visible = keys
        if (job?.isActive == true) return
        job = scope.launch {
            // Batch viewport changes occurring across adjacent accessibility frames.
            delay(35)
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val missing = visible.filter { cache.get(it) == null }
                val unavailable = missing.filter {
                    failures.get(it)?.let { failure -> failure.attempts >= 2 || now - failure.at < 30_000 } == true
                }
                if (options.fallback && unavailable.isNotEmpty()) fallback(unavailable.map { it.message.text })
                var chars = 0
                val batch = missing.filter { it !in unavailable }.take(8).takeWhile {
                    chars += it.message.text.length
                    chars <= 1000
                }
                if (batch.isEmpty()) break
                pending = batch.toSet()
                val result = try {
                    provider.translate(batch.map { it.message }, source, target, options, app)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyMap()
                }
                pending = emptySet()
                batch.forEachIndexed { index, key ->
                    val translated = result[index]
                    if (translated != null) {
                        cache.put(key, translated)
                        failures.remove(key)
                    } else {
                        failures.put(key, Failure((failures.get(key)?.attempts ?: 0) + 1, SystemClock.elapsedRealtime()))
                    }
                }
                if (result.isNotEmpty()) onResult()
                if (result.isEmpty()) {
                    if (options.fallback) fallback(visible.filter { cache.get(it) == null }.map { it.message.text })
                    break
                }
            }
        }
    }

    fun reset() {
        job?.cancel()
        pending = emptySet()
        visible = emptyList()
        contexts.evictAll()
        failures.evictAll()
    }

    fun clear() {
        reset()
        cache.evictAll()
    }

    private fun isShareable(text: String): Boolean = text.length in 1..700 && !sensitive.containsMatchIn(text)

    private companion object {
        val sensitive = Regex(
            """https?://|www\.|[\w.+-]+@[\w.-]+\.[a-z]{2,}|(?:\+?\d[\s().-]*){7,}|\b\d{4,8}\b|\b(?:contraseña|password|passcode|c[oó]digo de verificaci[oó]n|otp|pin|cbu|cvu|dni|cuit)\b""",
            RegexOption.IGNORE_CASE,
        )
    }
}
