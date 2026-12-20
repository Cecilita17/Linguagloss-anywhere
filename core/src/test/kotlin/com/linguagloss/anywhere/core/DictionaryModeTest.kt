package com.linguagloss.anywhere.core

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DictionaryModeTest {
    private val conversation = Box(0, 200, 1080, 2150)
    private val words = listOf(Box(100, 300, 200, 360), Box(220, 300, 300, 360), Box(100, 2140, 200, 2200))

    @Test fun normalModeLetsEveryTouchThrough() {
        assertTrue(TouchPolicy.regions(false, true, false, words, conversation).isEmpty())
    }

    @Test fun scrollingWithDictionaryModeNeverBlocksTheList() {
        assertTrue(TouchPolicy.regions(true, true, scrolling = true, words = words, conversation = conversation).isEmpty())
        assertTrue(TouchPolicy.regions(true, overlayVisible = false, scrolling = false, words = words, conversation = conversation).isEmpty())
    }

    @Test fun dictionaryModeOnlyCapturesVisibleWordsInsideTheConversation() {
        val r = TouchPolicy.regions(true, true, false, words, conversation, padPx = 6)
        assertEquals(3, r.size)
        assertTrue(r.all { conversation.contains(it) }, "nunca la barra superior ni el campo de escritura")
        assertTrue(TouchPolicy.accepts(r, 150, 330))
        assertFalse(TouchPolicy.accepts(r, 600, 330), "entre palabras el toque llega a la app")
        assertFalse(TouchPolicy.accepts(r, 150, 2250), "el campo de escritura sigue libre")
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun glossRequestsAreCancelledWhenTheConversationChanges() {
        val scope = TestScope(StandardTestDispatcher())
        var computed = 0
        val memo = AsyncMemo<String, String>(scope, { k -> computed++; "es:$k" })
        memo.request(listOf("超市", "朋友"))
        memo.cancelPending()
        scope.advanceUntilIdle()
        assertEquals(0, computed); assertNull(memo.get("超市"))
        memo.request(listOf("超市")); scope.advanceUntilIdle()
        assertEquals("es:超市", memo.get("超市"))
        memo.request(listOf("超市")); scope.advanceUntilIdle()
        assertEquals(1, computed, "en caché: no se recalcula")
    }
}

class ChineseOriginalMessagesTest {
    @Test fun chineseIsDetectedEvenInVeryShortMessages() {
        assertEquals(DetectionOutcome.Use(Lang.CHINESE, false), DetectionPolicy.resolve(emptyList(), "好", Lang.SPANISH))
        assertEquals(Lang.CHINESE, (DetectionPolicy.resolve(emptyList(), "你好！", Lang.SPANISH) as DetectionOutcome.Use).lang)
        // Japonés (con kana) no se fuerza a chino.
        assertTrue(DetectionPolicy.resolve(emptyList(), "今日はいい天気", Lang.SPANISH).let { it !is DetectionOutcome.Use || it.lang != Lang.CHINESE })
        assertTrue(TextClassifier.isTranslatable("好"))
        assertFalse(TextClassifier.isTranslatable("a"))
    }

    @Test fun originalsKeepCharactersAndAlwaysGetPinyinAndSpanish() = kotlinx.coroutines.test.runTest {
        val engine = MapEngine(mapOf("我今天想去超市。" to "Hoy quiero ir al supermercado."))
        val p = TranslationPipeline(engine, null)
        val t = p.translate("我今天想去超市。", SourceSpec(true, Lang.SPANISH), Lang.CHINESE, wantSpanish = false, previous = null)
        assertEquals("我今天想去超市。", t.target)
        assertEquals("Hoy quiero ir al supermercado.", t.spanish)
        val s = UserSettings(target = Lang.CHINESE, showSpanish = false)
        val layers = LayerBuilder.wanted(s, t)
        assertEquals(listOf(LayerKind.TARGET_RUBY, LayerKind.SPANISH), layers.map { it.kind })
    }

    @Test fun degradationKeepsSpanishLongestForOriginals() {
        val wanted = listOf(Layer(LayerKind.TARGET_RUBY, "我", Lang.CHINESE, wordGloss = true), Layer(LayerKind.SPANISH, "yo"))
        val planner = LayeredPlanner(FakeLayerMeasurer())
        val normal = planner.variants(wanted).map { v -> v.map { "${it.kind}${if (it.wordGloss) "+g" else ""}" } }
        assertEquals(listOf("TARGET_RUBY+g", "SPANISH"), normal[0])
        assertEquals(listOf("TARGET_RUBY+g"), normal[1])
        assertEquals(listOf("TARGET_RUBY"), normal[2])
        assertEquals(listOf("TARGET"), normal[3])
        val original = planner.variants(wanted, preferSpanish = true).map { v -> v.map { it.kind } }
        assertEquals(listOf(LayerKind.TARGET_RUBY, LayerKind.SPANISH), original[1])
        assertEquals(listOf(LayerKind.TARGET, LayerKind.SPANISH), original[2])
    }

    @Test fun weChatTimesAreNotMessages() {
        for (t in listOf("昨天 10:30", "下午3:20", "星期一 09:12", "2024年5月1日 下午3:20", "5月1日", "Yesterday 10:30", "10:30"))
            assertTrue(TextClassifier.isTimeLike(t), t)
        assertFalse(TextClassifier.isTimeLike("我10:30到"))
    }
}

class ConversationChangeTest {
    @Test fun differentMessagesWithoutScrollMeanAnotherConversation() {
        kotlin.test.assertTrue(ConversationChange.changed(setOf("a", "b"), setOf("c"), scrolledRecently = false))
    }
    @Test fun scrollingOrOverlapIsTheSameConversation() {
        kotlin.test.assertFalse(ConversationChange.changed(setOf("a", "b"), setOf("c"), scrolledRecently = true))
        kotlin.test.assertFalse(ConversationChange.changed(setOf("a", "b"), setOf("b", "c"), scrolledRecently = false))
        kotlin.test.assertFalse(ConversationChange.changed(emptySet(), setOf("c"), scrolledRecently = false))
    }
}

class SnapshotTrustTest {
    @Test fun emptyOrUnrelatedReadsAreRetriedInsteadOfClearingTheTranslations() {
        kotlin.test.assertTrue(SnapshotTrust.looksIncomplete(listOf("hola", "chau"), emptyList()))
        kotlin.test.assertTrue(SnapshotTrust.looksIncomplete(listOf("hola"), listOf("otro")))
    }
    @Test fun readsThatKeepAnyShownMessageAreTrusted() {
        kotlin.test.assertFalse(SnapshotTrust.looksIncomplete(listOf("hola", "chau"), listOf("chau", "nuevo")))
        kotlin.test.assertFalse(SnapshotTrust.looksIncomplete(emptyList(), listOf("nuevo")))
    }
}
