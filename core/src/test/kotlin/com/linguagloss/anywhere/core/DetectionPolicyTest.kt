package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DetectionPolicyTest {
    private fun g(vararg p: Pair<String, Float>) = p.map { LangGuess(it.first, it.second) }
    private fun use(lang: Lang) = DetectionOutcome.Use(lang, true)
    private fun resolve(text: String, guesses: List<LangGuess>, fb: Lang = Lang.SPANISH) = DetectionPolicy.resolve(guesses, text, fb)

    @Test fun clearSpanishUsesSpanish() =
        assertEquals(use(Lang.SPANISH), resolve("Hola, ¿cómo estás hoy?", g("es" to 0.97f)))

    @Test fun clearEnglishInSpanishConversationUsesEnglish() =
        assertEquals(use(Lang.ENGLISH), resolve("Are you coming to the party tonight?", g("en" to 0.97f, "es" to 0.01f)))

    @Test fun veryShortMessagesUseFallback() {
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("ok", g("en" to 0.9f)))
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("ja", g("pt" to 0.9f)))
    }

    @Test fun ambiguousShortSlangFavoursFallback() =
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("dale fiera", g("pt" to 0.6f, "es" to 0.3f)))

    @Test fun mixedLanguageSentenceFavoursFallbackWhenPlausible() =
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("I think vamos a llegar tarde", g("en" to 0.55f, "es" to 0.4f)))

    @Test fun undeterminedOrLowConfidenceUsesFallback() {
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("asdfgh qwerty", g("und" to 0.9f)))
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("lo que sea mañana", g("it" to 0.2f)))
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("lo que sea mañana", emptyList()))
    }

    @Test fun unsupportedLanguageIsSkippedOnlyWhenClear() {
        assertEquals(DetectionOutcome.Unsupported, resolve("こんにちは世界です、元気ですか", g("ja" to 0.95f)))
        assertEquals(DetectionOutcome.Use(Lang.SPANISH, false), resolve("こん", g("ja" to 0.95f)))
    }

    @Test fun chineseAndArabicAreSupported() {
        assertEquals(use(Lang.CHINESE), resolve("你好，最近怎么样？", g("zh" to 0.95f)))
        assertEquals(use(Lang.ARABIC), resolve("مرحبا كيف حالك اليوم", g("ar" to 0.95f)))
    }

    @Test fun otherFallbackLanguage() =
        assertEquals(use(Lang.ENGLISH), resolve("See you tomorrow at the office", g("en" to 0.9f), fb = Lang.ENGLISH))

    @Test fun baseTagHandling() { assertEquals("ja", DetectionPolicy.baseTag("ja-Latn")); assertTrue(true) }
}
