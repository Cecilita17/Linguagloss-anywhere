package com.linguagloss.anywhere.translation

import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.linguagloss.anywhere.core.Lang
import kotlinx.coroutines.tasks.await
import com.google.mlkit.nl.translate.Translator as MlTranslator
import com.linguagloss.anywhere.core.Translator as CoreTranslator

/**
 * Traductor local con ML Kit. Reutiliza instancias por par de idiomas. NO descarga
 * modelos: si falta alguno la traducción falla y el mensaje queda en su original.
 */
class MlKitTranslator : CoreTranslator {
    private val translators = LinkedHashMap<String, MlTranslator>()

    @Synchronized
    private fun clientFor(source: Lang, target: Lang): MlTranslator {
        val key = "${source.code}>${target.code}"
        translators[key]?.let { return it }
        // Máximo 2 pares vivos: cada traductor retiene memoria.
        while (translators.size >= 2) {
            val oldest = translators.keys.first()
            translators.remove(oldest)?.close()
        }
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(mlCode(source))
            .setTargetLanguage(mlCode(target))
            .build()
        return Translation.getClient(options).also { translators[key] = it }
    }

    override suspend fun translate(text: String, source: Lang, target: Lang): String =
        clientFor(source, target).translate(text).await()

    @Synchronized
    fun close() {
        translators.values.forEach { it.close() }
        translators.clear()
    }

    companion object {
        fun mlCode(lang: Lang): String = when (lang) {
            Lang.SPANISH -> TranslateLanguage.SPANISH
            Lang.POLISH -> TranslateLanguage.POLISH
            Lang.BULGARIAN -> TranslateLanguage.BULGARIAN
            Lang.RUSSIAN -> TranslateLanguage.RUSSIAN
            Lang.GERMAN -> TranslateLanguage.GERMAN
            Lang.DUTCH -> TranslateLanguage.DUTCH
            Lang.FRENCH -> TranslateLanguage.FRENCH
            Lang.ITALIAN -> TranslateLanguage.ITALIAN
            Lang.TURKISH -> TranslateLanguage.TURKISH
            Lang.CHINESE -> TranslateLanguage.CHINESE
            Lang.ARABIC -> TranslateLanguage.ARABIC
            Lang.ENGLISH -> TranslateLanguage.ENGLISH
            Lang.PORTUGUESE -> TranslateLanguage.PORTUGUESE
        }
    }
}
