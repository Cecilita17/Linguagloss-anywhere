package com.linguagloss.anywhere.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Orquesta las traducciones: caché, deduplicación, concurrencia limitada y
 * cancelación al cambiar de idioma/conversación. Un resultado solo se guarda si
 * su "generación" sigue vigente, así que lo antiguo nunca aparece sobre lo nuevo.
 */
class TranslationCoordinator(
    private val scope: CoroutineScope,
    private val translator: MessageTranslator,
    val cache: TranslationCache<Translated> = TranslationCache(),
    maxConcurrent: Int = 2,
    private val retryAfterMs: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onResult: () -> Unit = {},
    private val onFailure: () -> Unit = {},
    private val save: suspend (TranslationCache.Key, Translated) -> Unit = { _, _ -> },
    private val canTranslate: () -> Boolean = { true },
) {
    private val semaphore = Semaphore(maxConcurrent)
    private val pending = HashMap<TranslationCache.Key, Job>()
    private val failedAt = HashMap<TranslationCache.Key, Long>()
    private val lock = Any()
    private var generation = 0
    private var closed = false
    private var completed = 0L
    fun completedCount(): Long = synchronized(lock) { completed }

    fun key(text: String, spec: SourceSpec, target: Lang) =
        TranslationCache.Key(spec.keyCode, target.code, text.trim())

    fun lookup(text: String, spec: SourceSpec, target: Lang): Translated? = cache.get(key(text, spec, target))

    /** Solicita lo que falte. Devuelve cuántas tareas nuevas se lanzaron. */
    fun submit(texts: Collection<String>, spec: SourceSpec, target: Lang, wantSpanish: Boolean = false): Int {
        var launched = 0
        synchronized(lock) {
            if (closed) return 0
            val gen = generation
            for (raw in texts) {
                val k = key(raw, spec, target)
                if (k.text.isEmpty() || pending.containsKey(k)) continue
                val cached = cache.get(k)
                if (cached != null && (!wantSpanish || cached.spanishDone)) continue
                val failed = failedAt[k]
                if (failed != null && clock() - failed < retryAfterMs) continue
                launched++
                val job = scope.launch {
                    try {
                        if (!canTranslate()) {
                            synchronized(lock) {
                                if (gen == generation) {
                                    pending.remove(k)
                                    failedAt[k] = clock()
                                }
                            }
                            onFailure()
                            return@launch
                        }
                        val result = semaphore.withPermit { translator.translate(k.text, spec, target, wantSpanish, cached) }
                        var accepted = false
                        synchronized(lock) {
                            if (!closed && gen == generation) {
                                pending.remove(k)
                                cache.put(k, result)
                                if (cached == null) completed++
                                if (wantSpanish && !result.spanishDone) failedAt[k] = clock()
                                else failedAt.remove(k)
                                accepted = true
                            }
                        }
                        if (accepted) {
                            onResult()
                            save(k, result)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val accepted = synchronized(lock) {
                            if (gen != generation) false else {
                                pending.remove(k)
                                failedAt[k] = clock()
                                true
                            }
                        }
                        if (accepted) onFailure()
                    }
                }
                pending[k] = job
            }
        }
        return launched
    }

    fun isPending(text: String, spec: SourceSpec, target: Lang) =
        synchronized(lock) { key(text, spec, target) in pending }

    fun hasFailed(text: String, spec: SourceSpec, target: Lang) =
        synchronized(lock) { key(text, spec, target) in failedAt }

    fun pendingCount(): Int = synchronized(lock) { pending.size }

    /** Cancela lo pendiente (cambio de idioma o de conversación). La caché se conserva. */
    fun cancelPending() {
        val jobs: List<Job>
        synchronized(lock) {
            generation++
            jobs = pending.values.toList()
            pending.clear()
            failedAt.clear()
        }
        jobs.forEach { it.cancel() }
    }

    /** Desactivación del servicio: cancela y borra toda la caché. */
    fun shutdown() {
        cancelPending()
        synchronized(lock) { closed = true }
        cache.clear()
    }
}
