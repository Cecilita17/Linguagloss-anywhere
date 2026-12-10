package com.linguagloss.anywhere.core

/** Tipo de unidad léxica. Solo [WORD] es interactiva (se puede tocar y consultar). */
enum class UnitType { WORD, SPACE, PUNCT, NEWLINE, SYMBOL }

/**
 * Unidad léxica de un texto: una palabra completa (超市, «Nachricht», «l'homme», «مرحبا»),
 * un espacio, una puntuación, un salto de línea o un símbolo (números, emojis).
 * [breakBefore] = se puede saltar de línea antes de ella (nunca dentro de una unidad).
 */
data class LexUnit(
    val text: String,
    val start: Int,
    val end: Int,
    val type: UnitType,
    val wordIndex: Int = -1,
    val breakBefore: Boolean = true,
    /** Expresión de varias palabras reconocida por el detector de frases (不好意思, 什么时候…). */
    val phrase: Boolean = false,
) {
    val isWord: Boolean get() = type == UnitType.WORD
}

/** Une segmentos consecutivos que forman una expresión conocida (detección complementaria de frases). */
class PhraseDetector(private val phrases: Set<String>, private val maxSegments: Int = 4) {
    private val maxLen = phrases.maxOfOrNull { it.length } ?: 0

    /** Devuelve los segmentos fusionados y, para cada uno, si es una expresión. */
    fun merge(segments: List<String>): List<Pair<String, Boolean>> {
        if (phrases.isEmpty()) return segments.map { it to false }
        val out = ArrayList<Pair<String, Boolean>>()
        var i = 0
        while (i < segments.size) {
            var merged: Pair<String, Int>? = null
            var acc = segments[i]
            for (k in i + 1 until minOf(segments.size, i + maxSegments)) {
                acc += segments[k]
                if (acc.length > maxLen) break
                if (acc in phrases) merged = acc to k
            }
            if (merged != null) { out += merged.first to true; i = merged.second + 1 }
            else { out += segments[i] to (segments[i] in phrases); i++ }
        }
        return out
    }
}

/**
 * Segmentación en unidades léxicas para TODOS los idiomas de la app:
 *  - chino: segmentación por palabras con [ChineseSegmenter] + [PhraseDetector] (nunca carácter a carácter
 *    salvo que falte el diccionario);
 *  - alfabéticos (polaco, búlgaro, ruso, alemán, francés, italiano, holandés, turco, inglés…): palabras
 *    = letras y marcas con apóstrofos/guiones internos («l'homme», «İstanbul'da», «e-mail»);
 *  - árabe: letras + diacríticos + tatweel juntos, de modo que la palabra nunca se parte.
 */
class TextSegmenter(
    private val chinese: ChineseSegmenter?,
    private val phrases: PhraseDetector? = null,
) {
    fun units(text: String): List<LexUnit> {
        val out = ArrayList<LexUnit>()
        var i = 0
        var wordIndex = 0
        var stickNext = false     // tras una puntuación de apertura, la siguiente unidad no puede empezar línea
        fun add(t: String, s: Int, type: UnitType, brk: Boolean, phrase: Boolean = false) {
            val isW = type == UnitType.WORD
            val canBreak = brk && !stickNext
            out += LexUnit(t, s, s + t.length, type, if (isW) wordIndex++ else -1, canBreak, phrase)
            stickNext = type == UnitType.PUNCT && t.isNotEmpty() && t[0] in OPENERS
        }
        fun prevAllowsBreak(): Boolean {
            val p = out.lastOrNull() ?: return true
            return p.type == UnitType.SPACE || p.type == UnitType.NEWLINE || isCjkUnit(p)
        }
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val len = Character.charCount(cp)
            when {
                cp == '\n'.code -> { add("\n", i, UnitType.NEWLINE, true); i++ }
                Character.isWhitespace(cp) || cp == 0x00A0 -> {
                    var j = i
                    while (j < text.length && text[j] != '\n' && (text[j].isWhitespace() || text[j] == ' ')) j++
                    add(text.substring(i, j), i, UnitType.SPACE, false)
                    i = j
                }
                PinyinConverter.isHan(cp) -> {
                    var j = i
                    while (j < text.length) {
                        val c = text.codePointAt(j)
                        if (!PinyinConverter.isHan(c)) break
                        j += Character.charCount(c)
                    }
                    val run = text.substring(i, j)
                    val segs = chinese?.segment(run) ?: run.codePoints().toArray().map { String(Character.toChars(it)) }
                    val merged = phrases?.merge(segs) ?: segs.map { it to false }
                    var p = i
                    for ((w, ph) in merged) { add(w, p, UnitType.WORD, true, ph); p += w.length }
                    i = j
                }
                isWordChar(cp) -> {
                    var j = i + len
                    while (j < text.length) {
                        val c = text.codePointAt(j)
                        if (isWordChar(c)) { j += Character.charCount(c); continue }
                        // Apóstrofo o guion entre letras: misma palabra.
                        if ((c == '\''.code || c == '’'.code || c == '-'.code || c == '‐'.code) && j + 1 < text.length &&
                            isWordChar(text.codePointAt(j + 1))
                        ) { j += 1; continue }
                        break
                    }
                    add(text.substring(i, j), i, UnitType.WORD, prevAllowsBreak())
                    i = j
                }
                Character.isDigit(cp) -> {
                    var j = i + len
                    while (j < text.length && (text[j].isDigit() || (text[j] in ".,:" && j + 1 < text.length && text[j + 1].isDigit()))) j++
                    add(text.substring(i, j), i, UnitType.SYMBOL, prevAllowsBreak())
                    i = j
                }
                isPunct(cp) -> {
                    val t = String(Character.toChars(cp))
                    val closing = PinyinConverter.isClosingPunctuation(t)
                    add(t, i, UnitType.PUNCT, !closing && prevAllowsBreak())
                    i += len
                }
                else -> {
                    // Emojis (incluidas secuencias con ZWJ y selectores de variante) y otros símbolos.
                    var j = i + len
                    while (j < text.length) {
                        val c = text.codePointAt(j)
                        if (c == 0x200D || c in 0xFE00..0xFE0F || c in 0x1F3FB..0x1F3FF) {
                            j += Character.charCount(c)
                            if (c == 0x200D && j < text.length) j += Character.charCount(text.codePointAt(j))
                        } else break
                    }
                    add(text.substring(i, j), i, UnitType.SYMBOL, prevAllowsBreak())
                    i = j
                }
            }
        }
        return out
    }

    private fun isCjkUnit(u: LexUnit): Boolean = u.text.isNotEmpty() && (PinyinConverter.isHan(u.text.codePointAt(0)) || u.text[0] in CJK_PUNCT)

    companion object {
        private const val OPENERS = "(（[「『《“‘¿¡«"
        private const val CJK_PUNCT = "，。！？、；：（）「」『』《》“”‘’…"
        fun isWordChar(cp: Int): Boolean {
            val t = Character.getType(cp)
            return (Character.isLetter(cp) && !PinyinConverter.isHan(cp)) ||
                t == Character.NON_SPACING_MARK.toInt() || t == Character.COMBINING_SPACING_MARK.toInt() ||
                t == Character.ENCLOSING_MARK.toInt()
        }
        fun isPunct(cp: Int): Boolean = when (Character.getType(cp)) {
            Character.CONNECTOR_PUNCTUATION.toInt(), Character.DASH_PUNCTUATION.toInt(), Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(), Character.INITIAL_QUOTE_PUNCTUATION.toInt(), Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt() -> true
            else -> false
        }
    }
}
