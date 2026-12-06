package com.linguagloss.anywhere.core

/** Conversión de pinyin numérico ("ni3", "lv4", "de5") a pinyin con marcas tonales ("nǐ", "lǜ", "de"). */
object PinyinFormat {
    private val marks = mapOf(
        'a' to "āáǎà", 'e' to "ēéěè", 'i' to "īíǐì", 'o' to "ōóǒò", 'u' to "ūúǔù", 'ü' to "ǖǘǚǜ",
    )
    private const val VOWELS = "aeiouü"

    /** Tono 1..4; 0 = neutro/sin marca. */
    fun toneOf(numeric: String): Int {
        val d = numeric.lastOrNull() ?: return 0
        return if (d in '1'..'4') d - '0' else 0
    }

    fun withTone(numeric: String, tone: Int): String =
        numeric.trimEnd { it.isDigit() } + (if (tone in 1..4) tone.toString() else "")

    fun baseOf(numeric: String): String = numeric.trimEnd { it.isDigit() }

    fun toToneMarks(numeric: String): String {
        val tone = toneOf(numeric)
        val letters = numeric.trimEnd { it.isDigit() }.replace("v", "ü").replace("u:", "ü")
        if (tone == 0) return letters
        val idx = markIndex(letters)
        if (idx < 0) return letters
        val ch = letters[idx]
        val marked = marks[ch]?.get(tone - 1) ?: return letters
        return letters.substring(0, idx) + marked + letters.substring(idx + 1)
    }

    /** Regla estándar: a o e llevan la marca; en "ou" la lleva la o; si no, la última vocal. */
    private fun markIndex(s: String): Int {
        s.indexOf('a').let { if (it >= 0) return it }
        s.indexOf('e').let { if (it >= 0) return it }
        val ou = s.indexOf("ou")
        if (ou >= 0) return ou
        return s.indexOfLast { it in VOWELS }
    }
}
