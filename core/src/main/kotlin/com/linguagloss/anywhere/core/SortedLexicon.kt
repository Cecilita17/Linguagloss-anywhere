package com.linguagloss.anywhere.core

import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Diccionario compacto en memoria: líneas «clave\tcampos…» ordenadas por bytes UTF-8 dentro de
 * un único ByteArray, con un índice de inicios de línea. Búsqueda binaria sin crear objetos por
 * entrada: un diccionario de ~300 000 palabras ocupa unos pocos MB y se carga en milisegundos.
 * Las líneas que empiezan por «#» son cabeceras (p. ej. «#total\t123»).
 */
class SortedLexicon private constructor(
    private val data: ByteArray,
    private val starts: IntArray,
    val headers: Map<String, String>,
) {
    val size: Int get() = starts.size

    private fun lineEnd(i: Int): Int = if (i + 1 < starts.size) starts[i + 1] - 1 else data.size.let { if (it > 0 && data[it - 1] == '\n'.code.toByte()) it - 1 else it }

    /** Compara la clave de la línea [i] (hasta el primer tabulador) con [key]. */
    private fun compareAt(i: Int, key: ByteArray): Int {
        var p = starts[i]
        val end = lineEnd(i)
        var k = 0
        while (true) {
            val lineDone = p >= end || data[p] == TAB
            val keyDone = k >= key.size
            if (lineDone && keyDone) return 0
            if (lineDone) return -1
            if (keyDone) return 1
            val a = data[p].toInt() and 0xFF
            val b = key[k].toInt() and 0xFF
            if (a != b) return a - b
            p++; k++
        }
    }

    /** Primer índice cuya clave es >= [key]. */
    private fun lowerBound(key: ByteArray): Int {
        var lo = 0; var hi = starts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareAt(mid, key) < 0) lo = mid + 1 else hi = mid
        }
        return lo
    }

    /** Índices de todas las líneas con clave exactamente [key] (vacío si no existe). */
    fun find(key: String): IntRange {
        val k = key.toByteArray(Charsets.UTF_8)
        val first = lowerBound(k)
        var last = first
        while (last < starts.size && compareAt(last, k) == 0) last++
        return first until last
    }

    fun contains(key: String): Boolean = !find(key).isEmpty()

    /** Campos de la línea [i] (incluida la clave en la posición 0). */
    fun fields(i: Int): List<String> = String(data, starts[i], lineEnd(i) - starts[i], Charsets.UTF_8).split('\t')

    companion object {
        private const val TAB = '\t'.code.toByte()

        fun load(input: InputStream, gzip: Boolean = true): SortedLexicon {
            val bytes = (if (gzip) GZIPInputStream(input, 1 shl 16) else input).use { it.readBytes() }
            return fromBytes(bytes)
        }

        /** Para pruebas: ordena las líneas por bytes UTF-8 y construye el índice. */
        fun fromLines(lines: List<String>): SortedLexicon {
            val (head, body) = lines.filter { it.isNotBlank() }.partition { it.startsWith("#") }
            val sorted = body.sortedWith { a, b -> compareUtf8(a.substringBefore('\t'), b.substringBefore('\t')) }
            return fromBytes((head + sorted).joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8))
        }

        private fun compareUtf8(a: String, b: String): Int {
            val x = a.toByteArray(Charsets.UTF_8); val y = b.toByteArray(Charsets.UTF_8)
            for (i in 0 until minOf(x.size, y.size)) {
                val d = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
                if (d != 0) return d
            }
            return x.size - y.size
        }

        private fun fromBytes(all: ByteArray): SortedLexicon {
            val headers = HashMap<String, String>()
            var pos = 0
            // Cabeceras al principio.
            while (pos < all.size && all[pos] == '#'.code.toByte()) {
                var e = pos
                while (e < all.size && all[e] != '\n'.code.toByte()) e++
                val parts = String(all, pos + 1, e - pos - 1, Charsets.UTF_8).split('\t')
                if (parts.size >= 2) headers[parts[0]] = parts[1]
                pos = e + 1
            }
            val data = if (pos == 0) all else all.copyOfRange(pos, all.size)
            var count = 0
            var lineStart = true
            for (b in data) {
                if (lineStart && b != '\n'.code.toByte()) count++
                lineStart = b == '\n'.code.toByte()
            }
            val starts = IntArray(count)
            var n = 0
            lineStart = true
            for (i in data.indices) {
                if (lineStart && data[i] != '\n'.code.toByte()) starts[n++] = i
                lineStart = data[i] == '\n'.code.toByte()
            }
            return SortedLexicon(data, starts, headers)
        }
    }
}
