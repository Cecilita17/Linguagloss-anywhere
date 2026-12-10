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

    /** Solo el chino dispone de pronunciación (pinyin) en esta versión. */
    val hasPronunciation: Boolean get() = this == CHINESE

    /** Código corto que se muestra en el botón flotante: PL, BG, RU, ZH, AR... */
    val buttonCode: String get() = code.uppercase()

    companion object {
        /** Idiomas de aprendizaje ofrecidos por defecto (todos menos español). */
        val learningTargets: List<Lang> = entries.filter { it != SPANISH }

        fun fromCode(code: String?): Lang? = entries.firstOrNull { it.code == code }
    }
}

/** Combinaciones de capas visibles (interlineal). */
enum class InterlinearMode { TARGET_ONLY, TARGET_PRONUNCIATION, TARGET_SPANISH, FULL }

enum class OverlayTheme { AUTO, LIGHT, DARK }

/** Preferencias del usuario (se persisten con DataStore en :app). */
data class UserSettings(
    val enabled: Boolean = true,
    val showTranslated: Boolean = true,
    val target: Lang = Lang.ENGLISH,
    /** Idioma de origen fijo, o idioma de RESPALDO cuando [autoDetect] está activo. */
    val source: Lang = Lang.SPANISH,
    /** Detecta el idioma de cada mensaje (ML Kit Language Identification, local). */
    val autoDetect: Boolean = true,
    /** Pinyin sobre los caracteres (solo cuando el idioma de aprendizaje es chino). */
    val showPronunciation: Boolean = true,
    /** Traducción completa de la oración al español (modo bilingüe). */
    val showSpanish: Boolean = false,
    /** Traducción breve de cada palabra debajo de ella (formato interlineal por palabras). */
    val showWordGloss: Boolean = false,
    /** Modo diccionario: las palabras traducidas se pueden tocar para ver su significado. */
    val dictionaryMode: Boolean = false,
    /** Aplicaciones compatibles activadas. */
    val whatsappEnabled: Boolean = true,
    val wechatEnabled: Boolean = true,
    val fontScale: Float = 1.0f,
    val overlayTheme: OverlayTheme = OverlayTheme.AUTO,
    val testMode: Boolean = false,
    val onboardingDone: Boolean = false,
    val buttonX: Int = -1,
    val buttonY: Int = -1,
) {
    val sourceSpec: SourceSpec get() = SourceSpec(autoDetect, source)

    /** Capas efectivas: la pronunciación solo cuenta si el idioma destino la tiene. */
    val interlinear: InterlinearMode
        get() {
            val pron = showPronunciation && target.hasPronunciation
            return when {
                pron && showSpanish -> InterlinearMode.FULL
                pron -> InterlinearMode.TARGET_PRONUNCIATION
                showSpanish -> InterlinearMode.TARGET_SPANISH
                else -> InterlinearMode.TARGET_ONLY
            }
        }

    fun isAppEnabled(app: ChatApp): Boolean = when (app) {
        ChatApp.WHATSAPP -> whatsappEnabled
        ChatApp.WECHAT -> wechatEnabled
    }

    fun withApp(app: ChatApp, on: Boolean): UserSettings = when (app) {
        ChatApp.WHATSAPP -> copy(whatsappEnabled = on)
        ChatApp.WECHAT -> copy(wechatEnabled = on)
    }

    fun withInterlinear(mode: InterlinearMode): UserSettings = copy(
        showPronunciation = mode == InterlinearMode.TARGET_PRONUNCIATION || mode == InterlinearMode.FULL,
        showSpanish = mode == InterlinearMode.TARGET_SPANISH || mode == InterlinearMode.FULL,
    )

    companion object {
        const val MIN_FONT_SCALE = 0.8f
        const val MAX_FONT_SCALE = 1.3f
    }
}

/** Migración de ajustes de la versión 0.1 (modo inmersivo/bilingüe → capas). */
object LegacySettings {
    /** El antiguo modo BILINGUAL equivale a mostrar la capa en español. */
    fun showSpanish(stored: Boolean?, legacyMode: String?): Boolean = stored ?: (legacyMode == "BILINGUAL")
}
