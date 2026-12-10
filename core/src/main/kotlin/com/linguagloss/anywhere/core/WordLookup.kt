package com.linguagloss.anywhere.core

/** De dónde sale el significado mostrado. */
enum class LookupSource { CURATED, DICTIONARY, MACHINE, NONE }

/** Resultado de consultar una palabra: significados en español (el del contexto primero). */
data class WordInfo(
    val word: String,
    val lang: Lang,
    /** Pinyin con marcas tonales (solo chino). */
    val pinyin: String?,
    /** Significados en español, el más adecuado al contexto primero. */
    val meanings: List<String>,
    /** Sentidos en inglés que no se pudieron traducir (solo se muestran junto con un aviso). */
    val untranslated: List<String>,
    val source: LookupSource,
    /** Falta el modelo de español para traducir las definiciones. */
    val spanishUnavailable: Boolean = false,
) {
    val primary: String? get() = meanings.firstOrNull() ?: untranslated.firstOrNull()
    val alternatives: List<String> get() = (meanings + untranslated).drop(1)
}

/** Contexto de la palabra: la frase donde aparece y su lectura en esa frase. */
data class WordContext(val sentence: String, val pinyinNumeric: String? = null, val spanishSentence: String? = null)

/**
 * Consulta de palabras SEPARADA de la segmentación, el pinyin y el renderizado.
 * Chino: glosario curado (español) → CC-CEDICT (inglés, traducido al español con el motor
 * local y guardado en caché) → traducción automática de la palabra (ML Kit) como respaldo.
 * Otros idiomas: traducción local de la palabra al español.
 * El contexto decide la entrada (por su lectura en la frase) y el orden de los sentidos
 * (coincidencia con la traducción de la frase). Nada sale del dispositivo; caché solo en RAM.
 */
class WordLookup(
    private val engine: TranslationEngine,
    private val zh: ChineseResources?,
) {
    /** Recursos con los que se creó (para recrearla al cargar o liberar los diccionarios). */
    val resources: ChineseResources? get() = zh

    private val infos = TranslationCache<WordInfo>(maxEntries = 2000)
    private val senseEs = TranslationCache<String>(maxEntries = 6000)
    private val english = TranslationCache<String>(maxEntries = 400)

    suspend fun lookup(word: String, lang: Lang, ctx: WordContext): WordInfo {
        val w = word.trim()
        val key = TranslationCache.Key(lang.code, ctx.pinyinNumeric ?: "", w + "\u0000" + ctx.sentence)
        infos.get(key)?.let { return it }
        val info = if (lang == Lang.CHINESE || PinyinConverter.containsHan(w)) chinese(w, ctx) else other(w, lang, ctx)
        // Solo se guarda si hubo resultado en español (si faltaba el modelo, se reintenta más tarde).
        if (!info.spanishUnavailable) infos.put(key, info)
        return info
    }

    /** Glosa breve en español para la fila inferior del formato interlineal. */
    suspend fun brief(word: String, lang: Lang, ctx: WordContext): String? {
        val info = lookup(word, lang, ctx)
        val first = info.meanings.firstOrNull() ?: return null
        return SenseCleaner.brief(first)
    }

    fun clear() { infos.clear(); senseEs.clear(); english.clear() }

    // ------------------------------------------------------------------ chino

    private suspend fun chinese(word: String, ctx: WordContext): WordInfo {
        val reading = ctx.pinyinNumeric
        val display = reading?.let { r -> WordPinyin.join(r.split(' ')) }

        val curated = pickEntries(zh?.curated?.lookup(word).orEmpty(), reading)
        val curatedSenses = rankSpanish(curated.flatMap { it.senses }.distinct(), ctx.spanishSentence)

        val cedictEntries = pickEntries(zh?.cedict?.lookup(word).orEmpty(), reading)
        var english = cedictEntries.flatMap { e ->
            e.senses.flatMap { s -> SenseCleaner.referencedWord(s)?.let { ref -> zh?.cedict?.lookup(ref)?.flatMap { it.senses }.orEmpty() } ?: listOf(s) }
        }.let { SenseCleaner.clean(it) }
        if (english.isNotEmpty()) english = rankEnglish(english, englishSentence(ctx.sentence, Lang.CHINESE))

        val translated = ArrayList<String>()
        val untranslated = ArrayList<String>()
        var spanishMissing = false
        if (english.isNotEmpty()) {
            spanishMissing = engine.missingModels(Lang.ENGLISH, Lang.SPANISH).isNotEmpty()
            for (sense in english.take(if (curatedSenses.isEmpty()) 5 else 3)) {
                val es = if (spanishMissing) null else toSpanish(sense)
                if (es != null) translated += es else untranslated += sense
            }
        }
        val meanings = (curatedSenses + translated).distinctBy { it.lowercase() }.take(8)
        val pinyin = display ?: curated.firstOrNull()?.pinyin?.let { WordPinyin.join(it.split(' ')) }
            ?: cedictEntries.firstOrNull()?.pinyin?.let { WordPinyin.join(it.split(' ')) }

        if (meanings.isNotEmpty() || untranslated.isNotEmpty()) {
            val source = if (curatedSenses.isNotEmpty()) LookupSource.CURATED else LookupSource.DICTIONARY
            return WordInfo(word, Lang.CHINESE, pinyin, meanings, if (meanings.isEmpty()) untranslated else emptyList(), source,
                spanishUnavailable = meanings.isEmpty() && spanishMissing)
        }
        // Sin entrada de diccionario: traducción automática local de la palabra.
        return machine(word, Lang.CHINESE, pinyin)
    }

    /** Entradas cuya lectura coincide con la del contexto (exacta, luego sin tonos); si ninguna, todas. */
    private fun pickEntries(entries: List<DictEntry>, reading: String?): List<DictEntry> {
        if (entries.isEmpty() || reading.isNullOrBlank()) return entries
        entries.filter { WordPinyin.sameExact(it.pinyin, reading) }.let { if (it.isNotEmpty()) return it }
        entries.filter { WordPinyin.sameBase(it.pinyin, reading) }.let { if (it.isNotEmpty()) return it }
        return entries
    }

    // ------------------------------------------------------------------ otros idiomas

    private suspend fun other(word: String, lang: Lang, ctx: WordContext): WordInfo {
        if (lang == Lang.SPANISH) return WordInfo(word, lang, null, listOf(word), emptyList(), LookupSource.NONE)
        return machine(word, lang, null, sentenceInitial = ctx.sentence.trimStart().startsWith(word))
    }

    private suspend fun machine(word: String, lang: Lang, pinyin: String?, sentenceInitial: Boolean = false): WordInfo {
        if (engine.missingModels(lang, Lang.SPANISH).isNotEmpty()) {
            return WordInfo(word, lang, pinyin, emptyList(), emptyList(), LookupSource.NONE, spanishUnavailable = true)
        }
        // Una mayúscula inicial al principio de la frase no indica nombre propio.
        val query = if (sentenceInitial && word.length > 1 && word[0].isUpperCase() && word.drop(1).all { !it.isUpperCase() })
            word.lowercase() else word
        val es = try { engine.translate(query, lang, Lang.SPANISH).trim() } catch (e: Exception) { "" }
        val useful = es.isNotEmpty() && !es.equals(query, ignoreCase = true)
        return WordInfo(word, lang, pinyin, if (useful) listOf(es) else emptyList(), emptyList(),
            if (useful) LookupSource.MACHINE else LookupSource.NONE)
    }

    // ------------------------------------------------------------------ contexto

    private suspend fun englishSentence(sentence: String, lang: Lang): String? {
        if (sentence.isBlank()) return null
        val key = TranslationCache.Key(lang.code, "en", sentence)
        english.get(key)?.let { return it }
        return try {
            if (engine.missingModels(lang, Lang.ENGLISH).isNotEmpty()) null
            else engine.translate(sentence, lang, Lang.ENGLISH).also { english.put(key, it) }
        } catch (e: Exception) { null }
    }

    private suspend fun toSpanish(sense: String): String? {
        val key = TranslationCache.Key("en", "es", sense)
        senseEs.get(key)?.let { return it }
        return try {
            engine.translate(sense, Lang.ENGLISH, Lang.SPANISH).trim().ifEmpty { null }?.also { senseEs.put(key, it) }
        } catch (e: Exception) { null }
    }

    companion object {
        private val STOP = setOf(
            "the", "a", "an", "to", "of", "and", "or", "in", "on", "at", "is", "are", "be", "it", "for", "with", "you", "i",
            "el", "la", "los", "las", "un", "una", "de", "del", "y", "o", "en", "a", "que", "es", "por", "con", "se", "lo",
        )

        private fun stems(text: String): Set<String> = text.lowercase().split(Regex("""[^\p{L}]+"""))
            .filter { it.length >= 2 && it !in STOP }.map { if (it.length > 5) it.take(5) else it }.toSet()

        /** Ordena sentidos ingleses por coincidencia con la traducción de la frase (estable: empate = orden del diccionario). */
        fun rankEnglish(senses: List<String>, englishSentence: String?): List<String> = rank(senses, englishSentence)

        fun rankSpanish(senses: List<String>, spanishSentence: String?): List<String> = rank(senses, spanishSentence)

        private fun rank(senses: List<String>, sentence: String?): List<String> {
            if (sentence.isNullOrBlank() || senses.size < 2) return senses
            val ctx = stems(sentence)
            return senses.withIndex().sortedWith(compareByDescending<IndexedValue<String>> { iv ->
                stems(iv.value).count { it in ctx }
            }.thenBy { it.index }).map { it.value }
        }
    }
}
