package com.linguagloss.anywhere.core

/** Convierte un resultado de traducción y los ajustes en las capas que se desean mostrar. */
object LayerBuilder {
    /** ¿El mensaje ya estaba escrito en el idioma de aprendizaje (p. ej. un mensaje original en chino)? */
    fun isSameLanguage(settings: UserSettings, t: Translated): Boolean = t.detected == settings.target

    fun wanted(settings: UserSettings, t: Translated, includeSpanish: Boolean = settings.showSpanish): List<Layer> {
        val pron = settings.showPronunciation && settings.target.hasPronunciation && PinyinConverter.containsHan(t.target)
        val layers = ArrayList<Layer>(2)
        layers += Layer(if (pron) LayerKind.TARGET_RUBY else LayerKind.TARGET, t.target, settings.target, settings.showWordGloss)
        // Los mensajes que ya están en el idioma de aprendizaje se conservan y se añade su traducción al español.
        val es = t.spanish
        val wantEs = includeSpanish || isSameLanguage(settings, t)
        if (wantEs && !es.isNullOrBlank() && es.trim() != t.target.trim()) layers += Layer(LayerKind.SPANISH, es.trim(), Lang.SPANISH)
        return layers
    }
}
