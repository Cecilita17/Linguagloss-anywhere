package com.linguagloss.anywhere.translation

import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.TranslationEngine
import kotlinx.coroutines.tasks.await
import com.google.mlkit.nl.translate.Translator as MlTranslator

/**
 * Motor de traducción local con ML Kit (predeterminado). Reutiliza instancias por par de idiomas.
 * NO descarga modelos: si falta alguno [missingModels] lo informa y el mensaje queda en su original.
 *
 * Para añadir otro motor en el futuro basta con implementar [TranslationEngine] (id + translate +
 * missingModels) y construirlo en el servicio en lugar de este; el resto del flujo no cambia.
 */
class LocalTranslationProvider(private val models: ModelManager) : TranslationEngine {
    override val id: String = "mlkit"

    private val translators = LinkedHashMap<String, MlTranslator>()
    @Volatile private var downloaded: Set<Lang> = emptySet()
    @Volatile private var downloadedAt = 0L

    @Synchronized
    private fun clientFor(source: Lang, target: Lang): MlTranslator {
        val key = "${source.code}>${target.code}"
        translators[key]?.let { return it }
        // Máximo 3 pares vivos: cada traductor retiene memoria (es→X, en→X, X→es).
        while (translators.size >= 3) {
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

    override suspend fun missingModels(source: Lang, target: Lang): List<Lang> {
        val now = System.currentTimeMillis()
        if (now - downloadedAt > 4_000) {
            downloaded = try { models.downloadedLanguages() } catch (e: Exception) { downloaded }
            downloadedAt = now
        }
        return listOf(source, target).distinct().filter { it !in downloaded }
    }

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
