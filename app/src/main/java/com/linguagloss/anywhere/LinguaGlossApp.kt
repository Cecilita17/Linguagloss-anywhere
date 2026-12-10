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
    val lexicon: LexiconHolder = LexiconHolder()
}

/**
 * Diccionarios chinos (segmentación jieba, glosario curado, CC-CEDICT) cargados bajo demanda,
 * solo cuando el idioma de aprendizaje es chino, y liberados al dejar de necesitarse.
 * Se leen de los recursos de la APK: nada se descarga ni se escribe.
 */
class LexiconHolder {
    @Volatile var tools: LanguageTools = LanguageTools(null)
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
            tools = LanguageTools(res)
            return true
        } finally {
            loading = false
        }
    }

    @Synchronized
    fun release() {
        chinese = null
        tools = LanguageTools(null)
    }
}

val Context.linguaApp: LinguaGlossApp get() = applicationContext as LinguaGlossApp
