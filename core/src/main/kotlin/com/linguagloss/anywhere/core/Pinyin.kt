package com.linguagloss.anywhere.core

import net.sourceforge.pinyin4j.PinyinHelper
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType

/** Unidad para texto con anotación ("ruby"): [ruby] se dibuja encima de [base]; null = sin anotación. */
data class RubyToken(val base: String, val ruby: String?) {
    val isNewline: Boolean get() = base == "\n"
}

/**
 * Pinyin con marcas tonales, 100 % local. Lectura por carácter con pinyin4j; los
 * polífonos se resuelven con frases (coincidencia más larga) y reglas contextuales
 * (的/地/得, 了, 只, sandhi de 不 y 一). No es un analizador sintáctico: cuando el
 * contexto es ambiguo se usa la lectura más frecuente.
 */
object PinyinConverter {
    private val format = HanyuPinyinOutputFormat().apply {
        caseType = HanyuPinyinCaseType.LOWERCASE
        toneType = HanyuPinyinToneType.WITH_TONE_NUMBER
        vCharType = HanyuPinyinVCharType.WITH_V
    }

    private const val PRONOUNS = "我你他她它咱您们"
    private const val NUMERALS = "一二两三四五六七八九十几每这那哪半百千万"
    private val ADVERB_PREV = setOf(
        '然', '真', '心', '兴', '乐', '力', '细', '情', '单', '声', '敢', '好', '慢', '静', '悄', '默',
        '紧', '轻', '缓', '快', '渐', '步', '断', '常', '地',
    )
    /** Frases cuya lectura de 一 no cambia de tono (meses, números de piso...). */
    private val NO_SANDHI = setOf("一月", "一号", "一楼", "一层", "一年级", "一目了然")
    private const val CLOSERS = "，。！？、；：）」』》”’…,.!?;:)"

    fun isHan(cp: Int): Boolean = Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
    fun containsHan(text: String): Boolean = text.codePoints().anyMatch { isHan(it) }
    fun isClosingPunctuation(token: String): Boolean = token.isNotEmpty() && token[0] in CLOSERS

    /** Pinyin plano separado por espacios (solo caracteres chinos); útil para pruebas y accesibilidad. */
    fun plain(text: String): String = tokens(text).mapNotNull { it.ruby }.joinToString(" ")

    fun tokens(text: String): List<RubyToken> {
        val out = ArrayList<RubyToken>()
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (isHan(cp) && cp <= 0xFFFF) {
                var j = i
                while (j < text.length && text[j].code <= 0xFFFF && isHan(text[j].code)) j++
                val run = text.substring(i, j)
                val syllables = readRun(run)
                for (k in run.indices) out += RubyToken(run[k].toString(), syllables[k]?.let { PinyinFormat.toToneMarks(it) })
                i = j
            } else {
                var j = i
                while (j < text.length) {
                    val c = text.codePointAt(j)
                    if (isHan(c) && c <= 0xFFFF) break
                    j += Character.charCount(c)
                }
                splitPlain(text.substring(i, j), out)
                i = j
            }
        }
        return out
    }

    /** Pinyin numérico por posición (índice UTF-16) del texto; null en lo que no es chino. Usa las mismas reglas de contexto. */
    fun numeric(text: String): Array<String?> {
        val out = arrayOfNulls<String>(text.length)
        var i = 0
        while (i < text.length) {
            if (text[i].code <= 0xFFFF && isHan(text[i].code) && !Character.isSurrogate(text[i])) {
                var j = i
                while (j < text.length && !Character.isSurrogate(text[j]) && isHan(text[j].code)) j++
                val syl = readRun(text.substring(i, j))
                for (k in syl.indices) out[i + k] = syl[k]
                i = j
            } else i++
        }
        return out
    }

    /** Texto no chino: palabras con su espacio final; los saltos de línea son tokens propios. */
    private fun splitPlain(s: String, out: MutableList<RubyToken>) {
        var i = 0
        while (i < s.length) {
            if (s[i] == '\n') { out += RubyToken("\n", null); i++; continue }
            var j = i
            while (j < s.length && !s[j].isWhitespace()) j++
            while (j < s.length && s[j].isWhitespace() && s[j] != '\n') j++
            if (j == i) j = i + 1
            out += RubyToken(s.substring(i, j), null)
            i = j
        }
    }

    /** Sílabas numéricas por carácter (null si no hay lectura). */
    private fun readRun(run: String): Array<String?> {
        val res = arrayOfNulls<String>(run.length)
        val fixed = BooleanArray(run.length)
        var i = 0
        while (i < run.length) {
            var matched = false
            val maxLen = minOf(PolyphoneDictionary.maxLength, run.length - i)
            for (len in maxLen downTo 2) {
                val syl = PolyphoneDictionary.phrases[run.substring(i, i + len)]
                if (syl != null) {
                    val key = run.substring(i, i + len)
                    for (k in 0 until len) { res[i + k] = syl[k]; fixed[i + k] = key in NO_SANDHI }
                    i += len; matched = true; break
                }
            }
            if (matched) continue
            res[i] = contextual(run, i) ?: charDefault(run[i])
            i++
        }
        applySandhi(run, res, fixed)
        return res
    }

    private fun contextual(run: String, i: Int): String? {
        val c = run[i]
        val prev = run.getOrNull(i - 1)
        val next = run.getOrNull(i + 1)
        return when (c) {
            '了' -> if (prev == '不' && i >= 2) "liao3" else "le5"
            '得' -> if (next != null && (prev == null || prev in PRONOUNS)) "dei3" else "de5"
            '地' -> when {
                prev != null && (prev in ADVERB_PREV || (i >= 2 && run[i - 2] == prev)) && prev != '地' -> "de5"
                else -> "di4"
            }
            '只' -> if (prev != null && prev in NUMERALS) "zhi1" else "zhi3"
            else -> null
        }
    }

    private fun charDefault(c: Char): String? {
        PolyphoneDictionary.defaults[c]?.let { return it }
        val readings = try { PinyinHelper.toHanyuPinyinStringArray(c, format) } catch (e: Exception) { null }
        return readings?.firstOrNull()
    }

    /** 不 → bú ante tono 4; 一 → yí/yì ante tono 4 / 1-2-3 (salvo ordinales y números). */
    private fun applySandhi(run: String, syl: Array<String?>, fixed: BooleanArray) {
        for (i in run.indices) {
            if (fixed[i]) continue
            val s = syl[i] ?: continue
            val nextTone = syl.getOrNull(i + 1)?.let { PinyinFormat.toneOf(it) } ?: 0
            when {
                run[i] == '不' && s == "bu4" && nextTone == 4 -> syl[i] = "bu2"
                run[i] == '一' && s == "yi1" && i + 1 < run.length -> {
                    val prev = run.getOrNull(i - 1)
                    val ordinalOrNumber = prev != null && (prev == '第' || prev in "零〇一二三四五六七八九十百千万")
                    val nextIsDigit = run[i + 1] in "零〇一二三四五六七八九十"
                    if (!ordinalOrNumber && !nextIsDigit) {
                        when (nextTone) {
                            4 -> syl[i] = "yi2"
                            1, 2, 3 -> syl[i] = "yi4"
                        }
                    }
                }
            }
        }
    }
}
