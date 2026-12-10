package com.linguagloss.anywhere.core

/**
 * Pinyin por PALABRA (no por carácter), con marcas tonales y resuelto en contexto:
 *  1. reglas contextuales de [PinyinConverter] sobre la frase completa (了/的/得/地/只, sandhi de 不/一);
 *  2. si la palabra segmentada tiene una única lectura en el glosario curado → esa lectura;
 *  3. si no, si tiene una única lectura en CC-CEDICT → esa (salvo 一/不, que conservan el sandhi).
 * Así 觉得 = juéde, 睡觉 = shuìjiào, 银行 = yínháng, 长城 = Chángchéng (en minúsculas), 长大 = zhǎngdà.
 */
object WordPinyin {
    /** Pinyin (marcas tonales, sílabas unidas) de cada unidad; null si la unidad no contiene chino. */
    fun forUnits(text: String, units: List<LexUnit>, curated: ChineseDictionary?, cedict: ChineseDictionary?): List<String?> {
        val perChar = PinyinConverter.numeric(text)
        return units.map { u ->
            if (u.type != UnitType.WORD || !PinyinConverter.containsHan(u.text)) return@map null
            val base = (u.start until u.end).map { perChar.getOrNull(it) }
            val syl = resolve(u.text, base, curated, cedict)
            join(syl)
        }
    }

    /** Sílabas numéricas de una palabra con su contexto ya calculado. */
    fun resolve(word: String, contextual: List<String?>, curated: ChineseDictionary?, cedict: ChineseDictionary?): List<String?> {
        if (word.length < 2) return contextual
        unique(curated?.lookup(word), word.length)?.let { return it }
        val fromCedict = unique(cedict?.lookup(word), word.length) ?: return contextual
        return fromCedict.mapIndexed { i, s -> if (word[i] == '一' || word[i] == '不') contextual[i] ?: s else s }
    }

    private fun unique(entries: List<DictEntry>?, len: Int): List<String>? {
        if (entries.isNullOrEmpty()) return null
        val readings = entries.map { it.pinyin.lowercase().trim() }.distinct()
        if (readings.size != 1) return null
        val syl = readings[0].split(' ').filter { it.isNotEmpty() }
        if (syl.size != len || syl.any { s -> s.any { !it.isLetterOrDigit() } }) return null
        return syl
    }

    /** «xi1 an1» → «xī'ān»: unión estándar con apóstrofo ante sílaba que empieza por a/o/e. */
    fun join(numeric: List<String?>): String? {
        if (numeric.all { it == null }) return null
        val sb = StringBuilder()
        for ((i, s) in numeric.withIndex()) {
            val m = PinyinFormat.toToneMarks(s ?: continue)
            if (i > 0 && sb.isNotEmpty() && m.isNotEmpty() && m[0].lowercaseChar() in "aāáǎàoōóǒòeēéěè") sb.append('\'')
            sb.append(m)
        }
        return sb.toString()
    }

    /** Comparación de lecturas ignorando tonos y mayúsculas (para elegir la entrada del diccionario en contexto). */
    fun sameBase(a: String, b: String): Boolean =
        a.lowercase().split(' ').map { PinyinFormat.baseOf(it) } == b.lowercase().split(' ').map { PinyinFormat.baseOf(it) }

    fun sameExact(a: String, b: String): Boolean = a.lowercase().trim() == b.lowercase().trim()
}
