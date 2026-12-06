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
    private val translator: Translator,
    val cache: TranslationCache = TranslationCache(),
    maxConcurrent: Int = 2,
    private val retryAfterMs: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onResult: () -> Unit = {},
) {
    private val semaphore = Semaphore(maxConcurrent)
    private val pending = HashMap<TranslationCache.Key, Job>()
    private val failedAt = HashMap<TranslationCache.Key, Long>()
    private val lock = Any()
    private var generation = 0
    private var closed = false

    fun key(text: String, source: Lang, target: Lang) =
        TranslationCache.Key(source.code, target.code, text.trim())

    fun lookup(text: String, source: Lang, target: Lang): String? = cache.get(key(text, source, target))

    /** Solicita las traducciones que falten. Devuelve cuántas tareas nuevas se lanzaron. */
    fun submit(texts: Collection<String>, source: Lang, target: Lang): Int {
        var launched = 0
        synchronized(lock) {
            if (closed) return 0
            val gen = generation
            for (raw in texts) {
                val k = key(raw, source, target)
                if (k.text.isEmpty() || cache.contains(k) || pending.containsKey(k)) continue
                val failed = failedAt[k]
                if (failed != null && clock() - failed < retryAfterMs) continue
                launched++
                val job = scope.launch {
                    try {
                        val result = semaphore.withPermit { translator.translate(k.text, source, target) }
                        var accepted = false
                        synchronized(lock) {
                            pending.remove(k)
                            if (!closed && gen == generation && result.isNotBlank()) {
                                cache.put(k, result)
                                failedAt.remove(k)
                                accepted = true
                            }
                        }
                        if (accepted) onResult()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        synchronized(lock) {
                            pending.remove(k)
                            if (gen == generation) failedAt[k] = clock()
                        }
                    }
                }
                pending[k] = job
            }
        }
        return launched
    }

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
