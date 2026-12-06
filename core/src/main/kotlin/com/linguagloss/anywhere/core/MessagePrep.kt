package com.linguagloss.anywhere.core

/** Preparación y posproceso de mensajes alrededor del motor de traducción. */
object MessagePrep {
    private val ELONGATED = Regex("""(\p{L})\1{2,}""")
    private val PROTECTED = Regex("""https?://\S+|www\.\S+|@\w+""", RegexOption.IGNORE_CASE)
    private val TERMINAL = Regex("""[.!?…。！？)\]"'»\p{So}\p{Cs}]\s*$""")
    private val HAN_GAP = Regex("""(?<=[一-鿿，。！？、；：“”‘’（）…])\s+(?=[一-鿿，。！？、；：“”‘’（）…])""")

    /** «holaaaa» → «holaa»: las alargaduras de letras confunden al motor. No toca números ni emojis. */
    fun prepare(text: String): String = ELONGATED.replace(text.trim(), "$1$1")

    /**
     * Un mensaje se traduce COMPLETO de una sola vez. Solo si cada línea es ya una frase
     * terminada (punto, signo, emoji) se traducen por línea para conservar los saltos.
     */
    fun linesForSeparateTranslation(text: String): List<String>? {
        val lines = text.split('\n')
        val nonBlank = lines.filter { it.isNotBlank() }
        if (nonBlank.size < 2) return null
        return if (nonBlank.all { TERMINAL.containsMatchIn(it) }) lines else null
    }

    fun postProcess(original: String, translated: String, target: Lang): String {
        var out = translated.trim()
        // URLs y @menciones deben sobrevivir intactas.
        for (m in PROTECTED.findAll(original)) {
            if (!out.contains(m.value, ignoreCase = true)) out = "$out ${m.value}"
        }
        out = restoreEdgeEmoji(original, out)
        if (target == Lang.CHINESE) out = HAN_GAP.replace(out, "")
        return out
    }

    private fun restoreEdgeEmoji(original: String, translated: String): String {
        val lead = edgeEmoji(original, fromStart = true)
        val trail = edgeEmoji(original, fromStart = false)
        var out = translated
        if (lead.isNotEmpty() && !out.trimStart().startsWith(lead.trim())) out = lead + out.trimStart()
        if (trail.isNotEmpty() && !out.trimEnd().endsWith(trail.trim())) out = out.trimEnd() + trail
        return out
    }

    private fun edgeEmoji(s: String, fromStart: Boolean): String {
        var i = if (fromStart) 0 else s.length
        if (fromStart) {
            while (i < s.length) {
                val cp = s.codePointAt(i)
                if (isEmoji(cp) || cp == ' '.code) i += Character.charCount(cp) else break
            }
        } else {
            while (i > 0) {
                val cp = s.codePointBefore(i)
                if (isEmoji(cp) || cp == ' '.code) i -= Character.charCount(cp) else break
            }
        }
        val run = if (fromStart) s.substring(0, i) else s.substring(i)
        return if (run.any { !it.isWhitespace() }) run else ""
    }

    fun isEmoji(cp: Int): Boolean =
        cp >= 0x1F000 || cp in 0x2600..0x27BF || cp in 0x2300..0x23FF ||
            cp in 0x2B00..0x2BFF || cp == 0x200D || cp in 0xFE00..0xFE0F
}
