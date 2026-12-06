package com.linguagloss.anywhere.core

/** Origen de los mensajes: fijo o autodetectado (con idioma de respaldo). */
data class SourceSpec(val auto: Boolean, val fallback: Lang) {
    /** Se usa en la clave de caché: el modo auto y el fijo no comparten resultados. */
    val keyCode: String get() = if (auto) "auto:${fallback.code}" else fallback.code
}

/** Resultado de traducir un mensaje completo. */
data class Translated(
    val target: String,
    /** Capa en español: el original si ya estaba en español; si no, su traducción. */
    val spanish: String?,
    val detected: Lang?,
    /** Ya se intentó calcular [spanish] (aunque sea null). */
    val spanishDone: Boolean,
)

/** Traducción de un mensaje completo (detección + traducción + capa en español). */
fun interface MessageTranslator {
    suspend fun translate(
        text: String, spec: SourceSpec, target: Lang, wantSpanish: Boolean, previous: Translated?,
    ): Translated
}

/** Faltan modelos de ML Kit para traducir sin conexión. */
class ModelMissingException(val languages: List<Lang>) : Exception("Faltan modelos: ${languages.joinToString { it.code }}")

/**
 * Motor de traducción intercambiable. ML Kit es el predeterminado; un motor futuro
 * (p. ej. uno de mayor calidad) solo debe implementar esta interfaz y registrarse en
 * la app. Esta versión NO incluye ningún motor externo ni de pago.
 */
interface TranslationEngine : Translator {
    val id: String
    /** Idiomas del par que no tienen modelo disponible (vacío si todo está listo). */
    suspend fun missingModels(source: Lang, target: Lang): List<Lang> = emptyList()
}
