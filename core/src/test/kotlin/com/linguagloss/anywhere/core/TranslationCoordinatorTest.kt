package com.linguagloss.anywhere.core

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TranslationCoordinatorTest {
    private val es = SourceSpec(false, Lang.SPANISH)
    private val auto = SourceSpec(true, Lang.SPANISH)
    private val pl = Lang.POLISH
    private val ru = Lang.RUSSIAN
    private fun ok(t: String) = Translated("[$t]", null, Lang.SPANISH, false)

    @Test fun translatesOnceAndServesFromCache() = runTest {
        var calls = 0
        val c = TranslationCoordinator(this, { t, _, _, _, _ -> calls++; ok(t) })
        c.submit(listOf("hola", "hola", " hola "), es, pl)
        advanceUntilIdle()
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        assertEquals(1, calls); assertEquals("[hola]", c.lookup("hola", es, pl)?.target)
    }

    @Test fun limitsConcurrency() = runTest {
        var running = 0; var peak = 0
        val c = TranslationCoordinator(this, { t, _, _, _, _ -> running++; peak = maxOf(peak, running); delay(50); running--; ok(t) }, maxConcurrent = 2)
        c.submit((1..8).map { "msg$it" }, es, pl); advanceUntilIdle()
        assertEquals(2, peak); assertEquals(8, c.cache.size())
    }

    @Test fun languageChangeCancelsPendingAndDropsStaleResults() = runTest {
        val gate = CompletableDeferred<Unit>()
        val c = TranslationCoordinator(this, { t, _, tgt, _, _ -> gate.await(); Translated("$t->${tgt.code}", null, null, false) })
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        c.cancelPending()
        gate.complete(Unit); advanceUntilIdle()
        assertNull(c.lookup("hola", es, pl))
        c.submit(listOf("hola"), es, ru); advanceUntilIdle()
        assertEquals("hola->ru", c.lookup("hola", es, ru)?.target); assertEquals(0, c.pendingCount())
    }

    @Test fun cacheSeparatesLanguagesAndSourceModes() = runTest {
        val c = TranslationCoordinator(this, { t, spec, tgt, _, _ -> Translated("$t:${spec.keyCode}:${tgt.code}", null, null, false) })
        c.submit(listOf("hola"), es, pl); c.submit(listOf("hola"), es, ru); c.submit(listOf("hola"), auto, pl); advanceUntilIdle()
        assertEquals("hola:es:pl", c.lookup("hola", es, pl)?.target); assertEquals("hola:es:ru", c.lookup("hola", es, ru)?.target)
        assertEquals("hola:auto:es:pl", c.lookup("hola", auto, pl)?.target)
    }

    @Test fun spanishLayerIsRequestedLaterWithoutRedoingTheMainTranslation() = runTest {
        val seenPrevious = ArrayList<Translated?>()
        val c = TranslationCoordinator(this, { t, _, _, want, prev ->
            seenPrevious += prev
            if (prev != null && want) prev.copy(spanish = "es:$t", spanishDone = true) else Translated("[$t]", null, Lang.ENGLISH, false)
        })
        c.submit(listOf("hi there"), auto, pl, wantSpanish = false); advanceUntilIdle()
        assertEquals(0, c.submit(listOf("hi there"), auto, pl, wantSpanish = false))     // ya está
        assertEquals(1, c.submit(listOf("hi there"), auto, pl, wantSpanish = true)); advanceUntilIdle()
        assertNotNull(seenPrevious.last()); assertEquals("es:hi there", c.lookup("hi there", auto, pl)?.spanish)
        assertEquals(0, c.submit(listOf("hi there"), auto, pl, wantSpanish = true))
    }

    @Test fun failureWhileOfflineDoesNotCrashAndRetriesLater() = runTest {
        var now = 0L; var failing = true; var calls = 0
        val c = TranslationCoordinator(this, { t, _, _, _, _ -> calls++; if (failing) throw ModelMissingException(listOf(Lang.FRENCH)) else ok(t) },
            retryAfterMs = 1000, clock = { now })
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        assertNull(c.lookup("hola", es, pl))
        c.submit(listOf("hola"), es, pl); advanceUntilIdle(); assertEquals(1, calls)
        failing = false; now = 1500
        c.submit(listOf("hola"), es, pl); advanceUntilIdle()
        assertEquals("[hola]", c.lookup("hola", es, pl)?.target)
    }

    @Test fun shutdownClearsCacheAndRejectsNewWork() = runTest {
        val c = TranslationCoordinator(this, { t, _, _, _, _ -> ok(t) })
        c.submit(listOf("hola"), es, pl); advanceUntilIdle(); assertEquals(1, c.cache.size())
        c.shutdown()
        assertEquals(0, c.cache.size()); assertEquals(0, c.submit(listOf("otra"), es, pl))
    }

    @Test fun onResultFiresForAcceptedResultsOnly() = runTest {
        var notified = 0
        val gate = CompletableDeferred<Unit>()
        val c = TranslationCoordinator(this, { t, _, _, _, _ -> gate.await(); ok(t) }, onResult = { notified++ })
        c.submit(listOf("a"), es, pl); advanceUntilIdle(); c.cancelPending()
        gate.complete(Unit); advanceUntilIdle()
        assertEquals(0, notified)
        c.submit(listOf("b"), es, pl); advanceUntilIdle()
        assertTrue(notified == 1)
    }
}
