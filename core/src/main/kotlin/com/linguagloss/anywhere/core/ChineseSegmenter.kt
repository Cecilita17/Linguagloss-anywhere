package com.linguagloss.anywhere.core

import kotlin.math.ln

/** Frecuencias de palabras para la segmentación (jieba: ~300 000 palabras). */
interface WordFrequencies {
    /** Frecuencia de la palabra (0 = no está en el diccionario). */
    fun freq(word: String): Int
    val total: Long
}

class LexiconFrequencies(private val lexicon: SortedLexicon) : WordFrequencies {
    override val total: Long = lexicon.headers["total"]?.toLongOrNull() ?: 60_000_000L
    override fun freq(word: String): Int {
        val r = lexicon.find(word)
        return if (r.isEmpty()) 0 else lexicon.fields(r.first).getOrNull(1)?.toIntOrNull() ?: 0
    }
}

/**
 * Segmentación léxica del chino (el mismo algoritmo base que jieba): grafo de todas las
 * palabras del diccionario presentes en la frase y ruta de máxima probabilidad
 * (suma de log-frecuencias), resuelta por programación dinámica de derecha a izquierda.
 * El contexto de toda la frase decide: 研究/生命/的/起源, 结婚/的/和/尚未/结婚.
 * Después: separación de partículas finales pegadas (电影吧 → 电影 / 吧).
 * Solo trabaja con fragmentos íntegramente en caracteres chinos.
 */
class ChineseSegmenter(private val dict: WordFrequencies, private val maxWordLength: Int = 8) {
    private val logTotal = ln(dict.total.toDouble())

    fun segment(run: String): List<String> {
        val n = run.length
        if (n <= 1) return if (n == 0) emptyList() else listOf(run)
        val score = DoubleArray(n + 1)
        val next = IntArray(n + 1)
        for (i in n - 1 downTo 0) {
            var best = Double.NEGATIVE_INFINITY
            var bestJ = i + 1
            for (j in i + 1..minOf(n, i + maxWordLength)) {
                val f = if (j == i + 1) maxOf(1, dict.freq(run.substring(i, j))) else dict.freq(run.substring(i, j))
                if (f <= 0) continue
                val s = ln(f.toDouble()) - logTotal + score[j]
                if (s > best) { best = s; bestJ = j }
            }
            score[i] = best; next[i] = bestJ
        }
        val out = ArrayList<String>()
        var i = 0
        while (i < n) { out += run.substring(i, next[i]); i = next[i] }
        return splitFinalParticle(out)
    }

    /** «电影吧» (bar de cine) al final de la frase suele ser «电影 + 吧». Solo palabras de 3+ caracteres. */
    private fun splitFinalParticle(words: List<String>): List<String> {
        if (words.isEmpty()) return words
        val last = words.last()
        if (last.length < 3 || last.last() !in FINAL_PARTICLES) return words
        val stem = last.dropLast(1)
        if (dict.freq(stem) <= 0) return words
        return words.dropLast(1) + stem + last.last().toString()
    }

    companion object {
        const val FINAL_PARTICLES = "吧吗呢啊呀啦嘛哦哈了"
    }
}
