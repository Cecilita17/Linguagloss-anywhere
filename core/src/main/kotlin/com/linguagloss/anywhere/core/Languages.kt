package com.linguagloss.anywhere.core

/**
 * Idiomas soportados. [code] coincide con los códigos de ML Kit Translation
 * (TranslateLanguage.*), por lo que puede pasarse tal cual al motor.
 */
enum class Lang(
    val code: String,
    val spanishName: String,
    val nativeName: String,
    val rtl: Boolean = false,
) {
    SPANISH("es", "Español", "Español"),
    POLISH("pl", "Polaco", "Polski"),
    BULGARIAN("bg", "Búlgaro", "Български"),
    RUSSIAN("ru", "Ruso", "Русский"),
    GERMAN("de", "Alemán", "Deutsch"),
    DUTCH("nl", "Holandés", "Nederlands"),
    FRENCH("fr", "Francés", "Français"),
    ITALIAN("it", "Italiano", "Italiano"),
    TURKISH("tr", "Turco", "Türkçe"),
    CHINESE("zh", "Chino simplificado", "简体中文"),
    ARABIC("ar", "Árabe", "العربية", rtl = true),
    ENGLISH("en", "Inglés", "English"),
    PORTUGUESE("pt", "Portugués", "Português");

    /** Código corto que se muestra en el botón flotante: PL, BG, RU, ZH, AR... */
    val buttonCode: String get() = code.uppercase()

    companion object {
        /** Idiomas de aprendizaje ofrecidos por defecto (todos menos español). */
        val learningTargets: List<Lang> = entries.filter { it != SPANISH }

        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

enum class DisplayMode { IMMERSIVE, BILINGUAL }

enum class OverlayTheme { AUTO, LIGHT, DARK }

/** Preferencias del usuario (se persisten con DataStore en :app). */
data class UserSettings(
    val enabled: Boolean = true,
    val showTranslated: Boolean = true,
    val target: Lang = Lang.ENGLISH,
    val source: Lang = Lang.SPANISH,
    val mode: DisplayMode = DisplayMode.IMMERSIVE,
    val fontScale: Float = 1.0f,
    val overlayTheme: OverlayTheme = OverlayTheme.AUTO,
    val testMode: Boolean = false,
    val onboardingDone: Boolean = false,
    val buttonX: Int = -1,
    val buttonY: Int = -1,
) {
    companion object {
        const val MIN_FONT_SCALE = 0.8f
        const val MAX_FONT_SCALE = 1.3f
    }
}
