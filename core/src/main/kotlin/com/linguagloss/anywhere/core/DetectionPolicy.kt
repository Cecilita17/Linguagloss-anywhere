package com.linguagloss.anywhere.core

/** Hipótesis de idioma de un detector (etiqueta BCP-47 y confianza 0..1). */
data class LangGuess(val tag: String, val confidence: Float)

fun interface LanguageDetector {
    suspend fun identify(text: String): List<LangGuess>
}

sealed interface DetectionOutcome {
    /** Traducir desde [lang]. [reliable] = la detección fue clara (no se usó el respaldo por defecto). */
    data class Use(val lang: Lang, val reliable: Boolean) : DetectionOutcome
    /** Idioma claramente identificado pero no soportado por la app: se deja el original. */
    data object Unsupported : DetectionOutcome
}

/**
 * Decide el idioma de origen de un mensaje combinando la detección con el idioma de
 * respaldo. Pensada para conversaciones mixtas español/inglés: los mensajes cortos o
 * ambiguos usan el respaldo; los claros usan el detectado.
 */
object DetectionPolicy {
    fun resolve(guesses: List<LangGuess>, text: String, fallback: Lang): DetectionOutcome {
        val letters = text.count { Character.isLetter(it) }
        // Escritura china (sin kana ni hangul) en la mayoría de las letras: es chino aunque sea corto (好, 你好).
        val han = text.count { PinyinConverter.isHan(it.code) }
        val kanaOrHangul = text.any { Character.UnicodeScript.of(it.code) in KANA_HANGUL }
        if (han > 0 && !kanaOrHangul && han * 2 >= letters) return DetectionOutcome.Use(Lang.CHINESE, han >= 2)
        if (letters < 3) return DetectionOutcome.Use(fallback, false)          // «ok», «ja», «sí»

        val top = guesses.maxByOrNull { it.confidence }
        if (top == null || baseTag(top.tag) == "und" || top.confidence < 0.35f)
            return DetectionOutcome.Use(fallback, false)

        val topLang = if (top.tag.contains("Latn", true) && !top.tag.startsWith("en", true) && baseTag(top.tag) in NON_LATIN)
            null else Lang.fromCode(baseTag(top.tag))
        if (topLang == null) {
            return if (top.confidence >= 0.6f && letters >= 8) DetectionOutcome.Unsupported
            else DetectionOutcome.Use(fallback, false)
        }
        if (topLang == fallback) return DetectionOutcome.Use(fallback, top.confidence >= 0.6f)

        val fbConf = guesses.filter { baseTag(it.tag) == fallback.code }.maxOfOrNull { it.confidence } ?: 0f
        // Texto corto y no concluyente con el respaldo entre las opciones → respaldo.
        if (letters < 12 && top.confidence < 0.85f && fbConf >= 0.1f) return DetectionOutcome.Use(fallback, false)
        // Conversación mixta: si el respaldo es plausible y el otro idioma no es abrumador, gana el respaldo.
        if (fbConf >= 0.3f && top.confidence < 0.85f) return DetectionOutcome.Use(fallback, false)
        if (top.confidence < 0.6f) return DetectionOutcome.Use(fallback, false)
        return DetectionOutcome.Use(topLang, top.confidence >= 0.7f)
    }

    private val KANA_HANGUL = setOf(Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL)
    private val NON_LATIN = setOf("ja", "zh", "ru", "ar", "bg", "hi", "el", "ko", "he", "fa", "uk")

    fun baseTag(tag: String): String = tag.substringBefore('-').lowercase()
}
