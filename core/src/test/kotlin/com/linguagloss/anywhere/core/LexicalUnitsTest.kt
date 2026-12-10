package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LexicalUnitsTest {
    private val tools = LanguageTools(null)
    private fun words(text: String, lang: Lang) = tools.units(text, lang).filter { it.isWord }.map { it.text }

    @Test fun europeanLanguagesSplitByWordsKeepingApostrophesAndHyphens() {
        assertEquals(listOf("Dzień", "dobry", "jak", "się", "masz"), words("Dzień dobry, jak się masz?", Lang.POLISH))
        assertEquals(listOf("Привет", "как", "дела"), words("Привет, как дела?", Lang.RUSSIAN))
        assertEquals(listOf("Здравей", "приятелю"), words("Здравей, приятелю!", Lang.BULGARIAN))
        assertEquals(listOf("Ich", "habe", "die", "Nachricht", "gelesen"), words("Ich habe die Nachricht gelesen.", Lang.GERMAN))
        assertEquals(listOf("C'est", "l'homme", "d'aujourd'hui"), words("C'est l'homme d'aujourd'hui.", Lang.FRENCH))
        assertEquals(listOf("Ci", "vediamo", "più", "tardi"), words("Ci vediamo più tardi!", Lang.ITALIAN))
        assertEquals(listOf("Tot", "straks", "hoor"), words("Tot straks, hoor.", Lang.DUTCH))
        assertEquals(listOf("İstanbul'da", "buluşalım"), words("İstanbul'da buluşalım.", Lang.TURKISH))
        assertEquals(listOf("I'm", "on", "my", "way", "e-mail", "me"), words("I'm on my way — e-mail me", Lang.ENGLISH))
    }

    @Test fun arabicWordsStayWholeIncludingDiacritics() {
        val text = "مَرْحَبًا، كَيْفَ حَالُكَ؟"
        val w = words(text, Lang.ARABIC)
        assertEquals(listOf("مَرْحَبًا", "كَيْفَ", "حَالُكَ"), w)
        assertTrue(TextClassifier.isRtl(text))
    }

    @Test fun lineBreaksOnlyAfterSpacesInAlphabeticText() {
        val u = tools.units("Hola, ¿qué tal?", Lang.SPANISH)
        val byText = u.associateBy { it.text }
        assertEquals(false, byText[","]!!.breakBefore)
        assertEquals(false, byText["qué"]!!.breakBefore, "tras «¿» no se puede saltar de línea")
        assertEquals(true, byText["¿"]!!.breakBefore)
    }

    @Test fun multiLineMessagesKeepNewlines() {
        val u = tools.units("Línea uno\nlínea dos", Lang.SPANISH)
        assertEquals(1, u.count { it.type == UnitType.NEWLINE })
        assertEquals(4, u.count { it.isWord })
    }
}
