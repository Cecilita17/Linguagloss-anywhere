package com.linguagloss.anywhere.core

/** Traductor local. Las excepciones indican fallo (p. ej. modelo no descargado). */
fun interface Translator {
    suspend fun translate(text: String, source: Lang, target: Lang): String
}

/**
 * Decora un traductor para conservar saltos de línea y emojis, que los motores
 * de traducción automática suelen perder o mover.
 */
class PreservingTranslator(private val inner: Translator) : Translator {
    override suspend fun translate(text: String, source: Lang, target: Lang): String {
        var out = inner.translate(text, source, target)
        if (text.contains('\n') && out.count { it == '\n' } != text.count { it == '\n' }) {
            val lines = ArrayList<String>()
            for (line in text.split('\n')) {
                lines += if (line.isBlank() || !TextClassifier.hasLetters(line)) line
                else inner.translate(line, source, target)
            }
            out = lines.joinToString("\n")
        }
        return restoreEdgeEmoji(text, out)
    }

    private fun restoreEdgeEmoji(original: String, translated: String): String {
        val lead = leadingEmoji(original)
        val trail = trailingEmoji(original)
        var out = translated
        if (lead.isNotEmpty() && !out.trimStart().startsWith(lead.trim())) out = lead + out.trimStart()
        if (trail.isNotEmpty() && !out.trimEnd().endsWith(trail.trim())) out = out.trimEnd() + trail
        return out
    }

    private fun leadingEmoji(s: String): String {
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            if (isEmojiCp(cp) || cp == ' '.code) i += Character.charCount(cp) else break
        }
        val run = s.substring(0, i)
        return if (run.any { !it.isWhitespace() }) run else ""
    }

    private fun trailingEmoji(s: String): String {
        var i = s.length
        while (i > 0) {
            val cp = s.codePointBefore(i)
            if (isEmojiCp(cp) || cp == ' '.code) i -= Character.charCount(cp) else break
        }
        val run = s.substring(i)
        return if (run.any { !it.isWhitespace() }) run else ""
    }

    private fun isEmojiCp(cp: Int): Boolean =
        cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF ||
            cp in 0x2B00..0x2BFF || cp == 0x200D || cp in 0xFE00..0xFE0F
}
