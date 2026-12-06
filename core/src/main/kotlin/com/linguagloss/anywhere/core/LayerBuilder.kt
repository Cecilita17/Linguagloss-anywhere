package com.linguagloss.anywhere.core

/** Convierte un resultado de traducción y los ajustes en las capas que se desean mostrar. */
object LayerBuilder {
    fun wanted(settings: UserSettings, t: Translated, includeSpanish: Boolean = settings.showSpanish): List<Layer> {
        val pron = settings.showPronunciation && settings.target.hasPronunciation && PinyinConverter.containsHan(t.target)
        val layers = ArrayList<Layer>(2)
        layers += Layer(if (pron) LayerKind.TARGET_RUBY else LayerKind.TARGET, t.target)
        val es = t.spanish
        if (includeSpanish && !es.isNullOrBlank() && es.trim() != t.target.trim()) layers += Layer(LayerKind.SPANISH, es.trim())
        return layers
    }
}
