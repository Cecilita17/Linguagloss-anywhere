package com.linguagloss.anywhere

import android.app.Application
import android.content.Context
import com.linguagloss.anywhere.core.ChineseResources
import com.linguagloss.anywhere.core.LanguageTools
import com.linguagloss.anywhere.data.SettingsRepository
import com.linguagloss.anywhere.translation.ModelManager

class LinguaGlossApp : Application() {
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val modelManager: ModelManager by lazy { ModelManager() }
    val groqSettings by lazy { com.linguagloss.anywhere.translation.GroqSettings(this) }
    val groqProvider by lazy { com.linguagloss.anywhere.translation.GroqTranslationProvider(groqSettings) }
    internal val persistentTranslations by lazy { com.linguagloss.anywhere.data.PersistentTranslations(this) }
    val lexicon: LexiconHolder by lazy { LexiconHolder(com.linguagloss.anywhere.data.LinguisticRecords(persistentTranslations)) }
}

/**
 * Diccionarios chinos (segmentación jieba, glosario curado, CC-CEDICT) cargados bajo demanda,
 * solo cuando el idioma de aprendizaje es chino, y liberados al dejar de necesitarse.
 * Se leen de los recursos de la APK: nada se descarga ni se escribe.
 */
class LexiconHolder(private val storage: com.linguagloss.anywhere.core.LexicalStorage? = null) {
    @Volatile var tools: LanguageTools = LanguageTools(null, storage)
        private set
    @Volatile var chinese: ChineseResources? = null
        private set
    @Volatile var loading = false
        private set

    val isLoaded: Boolean get() = chinese != null

    /** Carga síncrona (llamar fuera del hilo principal). Devuelve true si cambió algo. */
    @Synchronized
    fun ensureChinese(): Boolean {
        if (chinese != null) return false
        loading = true
        try {
            val res = ChineseResources.loadFromClasspath()
            chinese = res
            tools = LanguageTools(res, storage)
            return true
        } finally {
            loading = false
        }
    }

    @Synchronized
    fun release() {
        chinese = null
        tools = LanguageTools(null, storage)
    }
}

val Context.linguaApp: LinguaGlossApp get() = applicationContext as LinguaGlossApp
