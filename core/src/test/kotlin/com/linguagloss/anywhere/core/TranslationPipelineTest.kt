package com.linguagloss.anywhere.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TranslationPipelineTest {
    private class FakeEngine(
        var missing: List<Lang> = emptyList(),
        val transform: (String, Lang, Lang) -> String = { t, s, tg -> "[${s.code}>${tg.code}] $t" },
    ) : TranslationEngine {
        override val id = "fake"
        val calls = ArrayList<Triple<String, Lang, Lang>>()
        override suspend fun translate(text: String, source: Lang, target: Lang): String {
            calls += Triple(text, source, target); return transform(text, source, target)
        }
        override suspend fun missingModels(source: Lang, target: Lang) = missing
    }

    private fun detector(map: Map<String, List<LangGuess>>) = LanguageDetector { map[it] ?: emptyList() }
    private val auto = SourceSpec(true, Lang.SPANISH)
    private val zh = Lang.CHINESE

    @Test fun detectsLanguagePerMessageInAMixedConversation() = runTest {
        val engine = FakeEngine()
        val det = detector(mapOf(
            "¿Venís a la juntada de esta noche?" to listOf(LangGuess("es", 0.97f)),
            "Yes, I will be there at eight o'clock" to listOf(LangGuess("en", 0.96f)),
        ))
        val p = TranslationPipeline(engine, det)
        val a = p.translate("¿Venís a la juntada de esta noche?", auto, zh, false, null)
        val b = p.translate("Yes, I will be there at eight o'clock", auto, zh, false, null)
        assertEquals(Lang.SPANISH, a.detected); assertEquals(Lang.ENGLISH, b.detected)
        assertEquals(listOf(Lang.SPANISH, Lang.ENGLISH), engine.calls.map { it.second })
        assertTrue(b.target.startsWith("[en>zh]"))
    }

    @Test fun fixedSourceDoesNotDetect() = runTest {
        val engine = FakeEngine()
        val p = TranslationPipeline(engine, detector(mapOf("Hello there my friend" to listOf(LangGuess("en", 0.99f)))))
        val r = p.translate("Hello there my friend", SourceSpec(false, Lang.SPANISH), zh, false, null)
        assertEquals(Lang.SPANISH, engine.calls.single().second); assertEquals(Lang.SPANISH, r.detected)
    }

    @Test fun messageAlreadyInTargetLanguageIsNotTranslated() = runTest {
        val engine = FakeEngine()
        val p = TranslationPipeline(engine, detector(mapOf("See you tomorrow at the office" to listOf(LangGuess("en", 0.95f)))))
        val r = p.translate("See you tomorrow at the office", auto, Lang.ENGLISH, false, null)
        assertEquals("See you tomorrow at the office", r.target)
        // El mensaje no se traduce al idioma destino; solo se añade su traducción al español.
        assertTrue(engine.calls.all { it.third == Lang.SPANISH }); assertTrue(r.spanish!!.startsWith("[en>es]"))
    }

    @Test fun spanishLayerIsTheOriginalWhenAlreadySpanish() = runTest {
        val engine = FakeEngine()
        val p = TranslationPipeline(engine, detector(mapOf("Nos vemos mañana en la sierra" to listOf(LangGuess("es", 0.95f)))))
        val r = p.translate("Nos vemos mañana en la sierra", auto, zh, true, null)
        assertEquals("Nos vemos mañana en la sierra", r.spanish); assertEquals(1, engine.calls.size)
    }

    @Test fun spanishLayerTranslatesNonSpanishOriginalsAndReusesPrevious() = runTest {
        val engine = FakeEngine()
        val text = "Are you coming to the party tonight?"
        val p = TranslationPipeline(engine, detector(mapOf(text to listOf(LangGuess("en", 0.97f)))))
        val first = p.translate(text, auto, zh, false, null)
        assertNull(first.spanish); assertEquals(1, engine.calls.size)
        val second = p.translate(text, auto, zh, true, first)         // solo falta el español
        assertEquals(2, engine.calls.size); assertEquals(Lang.SPANISH, engine.calls.last().third)
        assertEquals(first.target, second.target); assertTrue(second.spanish!!.startsWith("[en>es]"))
    }

    @Test fun wholeMessageIsTranslatedInOneCall() = runTest {
        val engine = FakeEngine()
        val p = TranslationPipeline(engine, null)
        p.translate("Hola, che\nnos vemos mañana\nllevo el mate", SourceSpec(false, Lang.SPANISH), zh, false, null)
        assertEquals(1, engine.calls.size)
        assertEquals("Hola, che\nnos vemos mañana\nllevo el mate", engine.calls.single().first)
    }

    @Test fun linesThatAreCompleteSentencesKeepTheirBreaks() = runTest {
        val engine = FakeEngine()
        val p = TranslationPipeline(engine, null)
        val r = p.translate("Llegué bien.\nNos vemos mañana.", SourceSpec(false, Lang.SPANISH), Lang.ENGLISH, false, null)
        assertEquals(2, engine.calls.size); assertTrue(r.target.contains('\n'))
    }

    @Test fun urlsAndMentionsSurvive() = runTest {
        val engine = FakeEngine { _, _, _ -> "Mira esto" }
        val p = TranslationPipeline(engine, null)
        val r = p.translate("Mirá esto https://ejemplo.com/a @marta", SourceSpec(false, Lang.SPANISH), Lang.ENGLISH, false, null)
        assertTrue(r.target.contains("https://ejemplo.com/a") && r.target.contains("@marta"))
    }

    @Test fun edgeEmojiIsRestored() = runTest {
        val p = TranslationPipeline(FakeEngine { _, _, _ -> "Hello" }, null)
        val r = p.translate("😂 hola 🎉🎉", SourceSpec(false, Lang.SPANISH), Lang.ENGLISH, false, null)
        assertTrue(r.target.startsWith("😂") && r.target.endsWith("🎉🎉"))
    }

    @Test fun chineseOutputHasNoSpacesBetweenCharacters() = runTest {
        val p = TranslationPipeline(FakeEngine { _, _, _ -> "你 好 ， 朋 友" }, null)
        assertEquals("你好，朋友", p.translate("hola amigo", SourceSpec(false, Lang.SPANISH), zh, false, null).target)
    }

    @Test fun elongatedLettersAreCollapsedBeforeTranslating() = runTest {
        val engine = FakeEngine()
        TranslationPipeline(engine, null).translate("holaaaaa che", SourceSpec(false, Lang.SPANISH), Lang.ENGLISH, false, null)
        assertEquals("holaa che", engine.calls.single().first)
    }

    @Test fun missingModelsAreReportedAndThrown() = runTest {
        val reported = ArrayList<Lang>()
        val engine = FakeEngine(missing = listOf(Lang.FRENCH))
        val p = TranslationPipeline(engine, null) { reported += it }
        assertFailsWith<ModelMissingException> { p.translate("Bonjour tout le monde", SourceSpec(false, Lang.FRENCH), zh, false, null) }
        assertEquals(listOf(Lang.FRENCH), reported); assertTrue(engine.calls.isEmpty())
    }

    @Test fun unsupportedLanguageAndNoiseAreLeftUntouched() = runTest {
        val engine = FakeEngine()
        val jp = "こんにちは世界です、元気ですか"
        val p = TranslationPipeline(engine, detector(mapOf(jp to listOf(LangGuess("ja", 0.97f)))))
        assertEquals(jp, p.translate(jp, auto, zh, false, null).target)
        assertEquals("😂😂", p.translate("😂😂", auto, zh, false, null).target)
        assertEquals("10:35", p.translate("10:35", auto, zh, false, null).target)
        assertTrue(engine.calls.isEmpty())
    }

    @Test fun spanishRequestedLaterIsComputedFromCachedResult() = runTest {
        val engine = FakeEngine()
        val p = TranslationPipeline(engine, detector(mapOf("Yes, I will be there at eight o'clock" to listOf(LangGuess("en", 0.96f)))))
        val first = p.translate("Yes, I will be there at eight o'clock", auto, zh, false, null)
        assertEquals(false, first.spanishDone); assertNull(first.spanish)
        val second = p.translate("Yes, I will be there at eight o'clock", auto, zh, true, first)
        assertTrue(second.spanishDone); assertEquals(first.target, second.target)
        assertTrue(second.spanish!!.startsWith("[en>es]"))
    }
}
