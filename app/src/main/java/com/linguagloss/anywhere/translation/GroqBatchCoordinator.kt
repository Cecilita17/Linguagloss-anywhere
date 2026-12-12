package com.linguagloss.anywhere.translation

import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ChatMessage
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.SourceSpec
import com.linguagloss.anywhere.core.TextClassifier
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.data.CacheAddress
import com.linguagloss.anywhere.data.TranslationBacking
import com.linguagloss.anywhere.data.cacheJson
import com.linguagloss.anywhere.data.cachedTranslation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    private val storage: TranslationBacking? = null,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private data class Key(val source: SourceSpec, val target: Lang, val model: GroqModel, val contextual: Boolean, val contextApp: String, val message: GroqMessage, val prompt: Int = GroqProtocol.PROMPT_VERSION)
    private data class Failure(val attempts: Int, val at: Long, val reason: GroqError)
    private class LruMap<K, V>(private val capacity: Int) : LinkedHashMap<K, V>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > capacity
    }

    private val cache = LruMap<CacheAddress, Translated>(400)
    private val spanishAttempts = LruMap<CacheAddress, Boolean>(400)
    private var wantsSpanish = false
    private val failures = LruMap<Key, Failure>(400)
    // Freeze the first verified nearby context for a text in this conversation. Scrolling
    // changes which neighbors can be read, so selecting them again would invalidate the key.
    private val contexts = LruMap<String, List<String>>(400)
    private var job: Job? = null
    private var hydrate: Job? = null
    private var cacheApp = ""
    private val forced = mutableSetOf<Key>()
    var requests = 0L
        private set

    private fun address(key: Key) = CacheAddress("groq", listOf(key.source.keyCode, key.target.code,
        key.model.id, key.prompt.toString(), key.contextual.toString(), key.contextApp, key.message.text))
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
        Key(source, target, options.model, options.context, if (options.context) cacheApp else "",
            GroqMessage(text, if (options.context) contexts[cacheApp + text].orEmpty() else emptyList()))

    fun lookup(text: String, source: SourceSpec, target: Lang, options: GroqOptions) =
        cache[address(key(text, source, target, options))]

    fun failure(text: String, source: SourceSpec, target: Lang, options: GroqOptions): GroqError? =
        excludedTexts[text] ?: failures[key(text, source, target, options)]?.reason

    fun retryVisible(texts: Collection<String>, source: SourceSpec, target: Lang, options: GroqOptions) {
        cancelWork()
        for (text in texts) {
            val key = key(text, source, target, options)
            cache.remove(address(key))
            spanishAttempts.remove(address(key))
            failures.remove(key)
            forced.add(key)
        }
    }

    fun persistCurrentTranslations() {
        val disk = storage ?: return
        if (!disk.enabled) return
        val revision = disk.revision
        val entries = cache.toMap()
        scope.launch(Dispatchers.IO) {
            for ((address, translated) in entries) {
                disk.write(address, translated.cacheJson(original = address.fields.last()), revision)
            }
        }
    }

    fun resetFailures() = failures.clear()

    fun submit(messages: List<ChatMessage>, source: SourceSpec, target: Lang, options: GroqOptions, app: ChatApp,
        wantSpanish: Boolean = false,
    ) {
        val demandChanged = wantsSpanish != wantSpanish
        wantsSpanish = wantSpanish
        cacheApp = app.packageName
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
            val context = if (!options.context) emptyList() else contexts.get(cacheApp + text) ?: run {
                val nearby = ((index - 2)..(index + 2)).mapNotNull { neighbor ->
                    texts.getOrNull(neighbor)?.takeIf { it != text && it.length <= 160 && eligible[neighbor] }
                }.distinct().take(2)
                contexts.put(cacheApp + text, nearby)
                nearby
            }
            Key(source, target, options.model, options.context, if (options.context) cacheApp else "", GroqMessage(text, context))
        }.distinct()
        cacheHits += keys.count { it !in visible && cache[address(it)] != null }
        duplicates += keys.count { it in pending }
        val changed = keys.toSet() != visible.toSet()
        visible = keys
        if (!changed && !demandChanged) return
        if (changed) hydrate?.cancel()
        val disk = storage
        if (changed && disk?.enabled == true) {
            val addresses = keys.filter { cache[address(it)] == null && it !in forced }.associateWith(::address)
            hydrate = scope.launch {
                val restored = withContext(Dispatchers.IO) { disk.readAll(addresses.values.toList()) }
                var loaded = false
                for ((key, address) in addresses) {
                    val translation = restored[address]?.cachedTranslation(key.message.text) ?: continue
                    if (translation.model != key.model.id || cache[address(key)] != null) continue
                    cache[address(key)] = translation
                    failures.remove(key)
                    loaded = true
                }
                if (loaded) onResult()
            }
        }
        if (job?.isActive == true) return
        job = scope.launch {
            // Batch viewport changes occurring across adjacent accessibility frames.
            delay(35)
            while (true) {
                val read = hydrate
                read?.join()
                if (read !== hydrate) continue
                val now = clock()
                val missing = visible.filter { cache[address(it)] == null }
                val unavailable = missing.filter {
                    failures.get(it)?.let { failure -> failure.attempts >= 2 || now - failure.at < 30_000 } == true
                }
                if (options.fallback && unavailable.isNotEmpty()) fallback(unavailable.map { it.message.text })
                val batch = boundedBatch(missing.filter { it !in unavailable })
                if (batch.isEmpty()) {
                    if (!wantsSpanish || target == Lang.SPANISH) break
                    val incomplete = boundedBatch(visible.filter { key ->
                        val address = address(key)
                        val cached = cache[address]
                        cached != null && cached.spanish.isNullOrBlank() && spanishAttempts[address] != true
                    })
                    if (incomplete.isEmpty()) break
                    val revision = disk?.revision
                    incomplete.forEach { spanishAttempts.put(address(it), true) }
                    val result = requestBatch(incomplete, source, Lang.SPANISH, options, app)
                    for ((index, key) in incomplete.withIndex()) {
                        val address = address(key)
                        val originalResult = cache[address] ?: continue
                        val spanish = result.translations[index]?.target?.takeIf { it.isNotBlank() } ?: continue
                        val complete = originalResult.copy(spanish = spanish, spanishDone = true)
                        cache.put(address, complete)
                        persist(disk, revision, key, complete)
                    }
                    onResult()
                    if (result.report.error != null) break
                    continue
                }
                pending = batch.toSet()
                val revision = disk?.revision
                val result = requestBatch(batch, source, target, options, app)
                pending = emptySet()
                batch.forEachIndexed { index, key ->
                    val translated = result.translations[index]
                    if (translated != null) {
                        cache.put(address(key), translated)
                        translatedCount++
                        failures.remove(key)
                        forced.remove(key)
                        persist(disk, revision, key, translated, (result.report.costMicros / batch.size).coerceAtLeast(0))
                    } else {
                        failures.put(key, Failure((failures.get(key)?.attempts ?: 0) + 1, clock(), result.report.error ?: GroqError.INVALID))
                    }
                }
                val failed = batch.filter { cache[address(it)] == null }
                if (options.fallback && failed.isNotEmpty()) fallback(failed.map { it.message.text })
                onResult()
                if (result.translations.isEmpty() && result.report.error !in setOf(GroqError.INVALID, GroqError.TRUNCATED)) {
                    for (key in visible.filter { cache[address(it)] == null && it !in batch }) {
                        failures[key] = Failure(1, clock(), result.report.error ?: GroqError.INVALID)
                        if (options.fallback) fallback(listOf(key.message.text))
                    }
                    onResult()
                    break
                }
            }
        }
    }

    private fun boundedBatch(candidates: List<Key>): List<Key> {
        if ((candidates.firstOrNull()?.message?.text?.length ?: 0) > 1000) return candidates.take(1)
        var chars = 0
        return candidates.take(6).takeWhile {
            chars += it.message.text.length
            it.message.text.length <= 1000 && chars <= 1500
        }
    }

    private suspend fun requestBatch(
        batch: List<Key>, source: SourceSpec, target: Lang, options: GroqOptions, app: ChatApp,
    ): GroqBatch {
        val result = try {
            requests++
            translate(batch.map { it.message }, source, target, options, app)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            GroqBatch(report = GroqReport(options.model, GroqError.NETWORK))
        }
        latest = result.report
        if (result.translations.isNotEmpty()) latestSuccess = result.report
        if (result.report.error != null) latestError = result.report
        return result
    }

    private suspend fun persist(disk: TranslationBacking?, revision: Long?, key: Key, result: Translated, estimate: Long = 0) {
        if (disk == null || revision == null || !disk.enabled) return
        withContext(Dispatchers.IO) {
            disk.write(address(key), result.cacheJson(estimate, key.message.text), revision)
        }
    }

    fun hideViewport() { visible = emptyList() }

    fun cancelWork() {
        job?.cancel()
        hydrate?.cancel()
        hydrate = null
        forced.clear()
        pending = emptySet()
        visible = emptyList()
        excludedTexts = emptyMap()
    }

    fun reset() { cancelWork() }

    fun clear() {
        reset()
        contexts.clear()
        failures.clear()
        spanishAttempts.clear()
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
