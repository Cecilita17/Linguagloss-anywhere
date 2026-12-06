package com.linguagloss.anywhere.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TranslationCoordinatorTest {
    private val es = Lang.SPANISH
    private val pl = Lang.POLISH
    private val ru = Lang.RUSSIAN

    @Test fun translatesOnceAndServesFromCache() = runTest {
        var calls = 0
        val c = TranslationCoordinator(this, { t, _, _ -> calls++; "[$t]" })
        c.submit(listOf("hola", "hola", " hola "), es, pl)   // duplicados en la misma tanda
        advanceUntilIdle()
        c.submit(listOf("hola"), es, pl)                      // ya en caché
        advanceUntilIdle()
        assertEquals(1, calls); assertEquals("[hola]", c.lookup("hola", es, pl))
    }

    @Test fun limitsConcurrency() = runTest {
        var running = 0; var peak = 0
        val c = TranslationCoordinator(this, { t, _, _ ->
            running++; peak = maxOf(peak, running); delay(50); running--; t
        }, maxConcurrent = 2)
        c.submit((1..8).map { "msg$it" }, es, pl)
        advanceUntilIdle()
        assertEquals(2, peak); assertEquals(8, c.cache.size())
    }

    @Test fun languageChangeCancelsPendingAndDropsStaleResults() = runTest {
        val gate = CompletableDeferred<Unit>()
        val c = TranslationCoordinator(this, { t, _, tgt -> gate.await(); "$t->${tgt.code}" })
        c.submit(listOf("hola"), es, pl)
        advanceUntilIdle()
        c.cancelPending()                       // el usuario cambió de idioma
        gate.complete(Unit); advanceUntilIdle()
        assertNull(c.lookup("hola", es, pl))    // resultado antiguo descartado
        c.submit(listOf("hola"), es, ru); advanceUntilIdle()
        assertEquals("hola->ru", c.lookup("hola", es, ru))
        assertEquals(0, c.pendingCount())
    }

    @Test fun cacheKeepsEachLanguageSeparately() = runTest {
        val c = TranslationCoordinator(this, { t, _, tgt -> "$t:${tgt.code}" })
        c.submit(listOf("hola"), es, pl); c.submit(listOf("hola"), es, ru); advanceUntilIdle()
        assertEquals("hola:pl", c.lookup("hola", es, pl)); assertEquals("hola:ru", c.lookup("hola", es, ru))
    }

    @Test fun failureWhileOfflineWithoutModelDoesNotCrashAndRetriesLater() = runTest {
        var now = 0L; var failing = true; var calls = 0
        val c = TranslationCoordinator(this, { t, _, _ -> calls++; if (failing) error("sin modelo") else "ok $t" },
            retryAfterMs = 1000, clock = { now })
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        assertNull(c.lookup("hola", es, pl))
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()     // dentro de la ventana: no reintenta
        assertEquals(1, calls)
        failing = false; now = 1500
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        assertEquals("ok hola", c.lookup("hola", es, pl))
    }

    @Test fun shutdownClearsCacheAndRejectsNewWork() = runTest {
        val c = TranslationCoordinator(this, { t, _, _ -> t })
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        assertEquals(1, c.cache.size())
        c.shutdown()
        assertEquals(0, c.cache.size())
        assertEquals(0, c.submit(listOf("otra"), es, pl))
    }

    @Test fun onResultFiresForAcceptedResultsOnly() = runTest {
        var notified = 0
        val gate = CompletableDeferred<Unit>()
        val c = TranslationCoordinator(this, { t, _, _ -> gate.await(); t }, onResult = { notified++ })
        c.submit(listOf("a"), es, pl); advanceUntilIdle(); c.cancelPending()
        gate.complete(Unit); advanceUntilIdle()
        assertEquals(0, notified)
        c.submit(listOf("b"), es, pl); advanceUntilIdle()
        assertEquals(1, notified)
    }
}
