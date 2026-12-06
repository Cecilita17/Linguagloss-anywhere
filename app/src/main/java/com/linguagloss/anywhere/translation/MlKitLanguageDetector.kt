package com.linguagloss.anywhere.translation

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.linguagloss.anywhere.core.LangGuess
import com.linguagloss.anywhere.core.LanguageDetector
import kotlinx.coroutines.tasks.await

/** Identificación de idioma local (ML Kit Language Identification, modelo incluido en la app). */
class MlKitLanguageDetector : LanguageDetector {
    private val client = LanguageIdentification.getClient(
        LanguageIdentificationOptions.Builder().setConfidenceThreshold(0.1f).build(),
    )

    override suspend fun identify(text: String): List<LangGuess> =
        client.identifyPossibleLanguages(text.take(500)).await()
            .map { LangGuess(it.languageTag, it.confidence) }

    fun close() = client.close()
}
