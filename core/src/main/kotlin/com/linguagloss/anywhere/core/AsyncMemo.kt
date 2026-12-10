package com.linguagloss.anywhere.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Caché asíncrona genérica (glosas por palabra): deduplica peticiones, limita la
 * concurrencia, reintenta fallos tras un tiempo y cancela lo pendiente al cambiar de
 * conversación. Un resultado null se guarda como «sin resultado» para no repetirlo.
 */
class AsyncMemo<K : Any, V : Any>(
    private val scope: CoroutineScope,
    private val compute: suspend (K) -> V?,
    maxConcurrent: Int = 2,
    maxEntries: Int = 3000,
    private val retryAfterMs: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onResult: () -> Unit = {},
) {
    private class Box<V>(val value: V?)
    private val cache = object : LinkedHashMap<K, Box<V>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Box<V>>?) = size > maxEntries
    }
    private val semaphore = Semaphore(maxConcurrent)
    private val pending = HashMap<K, Job>()
    private val failedAt = HashMap<K, Long>()
    private val lock = Any()
    private var generation = 0

    /** Valor si ya está calculado; null si falta o no hubo resultado. */
    fun get(key: K): V? = synchronized(lock) { cache[key]?.value }
    fun isKnown(key: K): Boolean = synchronized(lock) { cache.containsKey(key) }

    fun request(keys: Collection<K>): Int {
        var launched = 0
        synchronized(lock) {
            val gen = generation
            for (k in keys) {
                if (cache.containsKey(k) || pending.containsKey(k)) continue
                val f = failedAt[k]
                if (f != null && clock() - f < retryAfterMs) continue
                launched++
                pending[k] = scope.launch {
                    try {
                        val v = semaphore.withPermit { compute(k) }
                        var ok = false
                        synchronized(lock) {
                            if (gen == generation) {
                                pending.remove(k)
                                cache[k] = Box(v)
                                failedAt.remove(k)
                                ok = true
                            }
                        }
                        if (ok) onResult()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        synchronized(lock) {
                            if (gen == generation) {
                                pending.remove(k)
                                failedAt[k] = clock()
                            }
                        }
                    }
                }
            }
        }
        return launched
    }

    fun pendingCount(): Int = synchronized(lock) { pending.size }

    fun cancelPending() {
        val jobs: List<Job>
        synchronized(lock) { generation++; jobs = pending.values.toList(); pending.clear(); failedAt.clear() }
        jobs.forEach { it.cancel() }
    }

    fun clear() { cancelPending(); synchronized(lock) { cache.clear() } }
}
