package com.linguagloss.anywhere.translation

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.linguagloss.anywhere.core.Lang
import kotlinx.coroutines.tasks.await

/**
 * Descarga, consulta y borrado de los modelos de ML Kit. ML Kit no expone el
 * porcentaje de descarga, por eso la interfaz muestra progreso indeterminado.
 */
class ModelManager {
    private val remote get() = RemoteModelManager.getInstance()

    private fun model(lang: Lang) = TranslateRemoteModel.Builder(LocalTranslationProvider.mlCode(lang)).build()

    /** Idiomas con modelo en el dispositivo. El inglés se trata como siempre disponible (idioma pivote). */
    suspend fun downloadedLanguages(): Set<Lang> {
        val models = remote.getDownloadedModels(TranslateRemoteModel::class.java).await()
        val codes = models.map { it.language }.toSet()
        return Lang.entries.filter { it.code in codes || it == Lang.ENGLISH }.toSet()
    }

    suspend fun isReady(source: Lang, target: Lang): Boolean {
        val have = downloadedLanguages()
        return source in have && target in have
    }

    /** Descarga los modelos del par (si faltan). Lanza excepción si no hay red. */
    suspend fun download(source: Lang, target: Lang) {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(LocalTranslationProvider.mlCode(source))
            .setTargetLanguage(LocalTranslationProvider.mlCode(target))
            .build()
        val client = Translation.getClient(options)
        try {
            client.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
        } finally {
            client.close()
        }
    }

    /** Descarga el modelo de un solo idioma (p. ej. uno detectado en un mensaje y todavía ausente). */
    suspend fun downloadLanguage(lang: Lang) {
        remote.download(model(lang), DownloadConditions.Builder().build()).await()
    }

    /** Borra todos los modelos descargados (el inglés pivote puede permanecer: lo gestiona ML Kit). */
    suspend fun deleteAll() {
        for (lang in downloadedLanguages()) {
            try { remote.deleteDownloadedModel(model(lang)).await() } catch (e: Exception) { }
        }
    }
}
