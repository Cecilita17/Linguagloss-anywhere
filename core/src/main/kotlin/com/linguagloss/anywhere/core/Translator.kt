package com.linguagloss.anywhere.core

/** Traductor de texto plano entre dos idiomas. Las excepciones indican fallo (p. ej. modelo no descargado). */
fun interface Translator {
    suspend fun translate(text: String, source: Lang, target: Lang): String
}
