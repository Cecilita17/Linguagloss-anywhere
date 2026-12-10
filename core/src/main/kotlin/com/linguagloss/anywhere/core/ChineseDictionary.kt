package com.linguagloss.anywhere.core

/** Entrada de diccionario: palabra, pinyin numérico en minúsculas («chao1 shi4») y sentidos. */
data class DictEntry(val word: String, val pinyin: String, val senses: List<String>)

/** Consulta de diccionario chino (sin traducción ni contexto: eso lo hace [WordLookup]). */
fun interface ChineseDictionary {
    fun lookup(word: String): List<DictEntry>
}

/** CC-CEDICT preprocesado (tools/build_cedict.py): «simplificado\tpinyin\tdef1/def2…». Sentidos en inglés. */
class CedictDictionary(private val lexicon: SortedLexicon) : ChineseDictionary {
    val size: Int get() = lexicon.size
    override fun lookup(word: String): List<DictEntry> = lexicon.find(word).map { i ->
        val f = lexicon.fields(i)
        DictEntry(f[0], f.getOrElse(1) { "" }, f.getOrElse(2) { "" }.split('/').filter { it.isNotBlank() })
    }
}

/**
 * Glosario chino-español curado (resources/zh/zh_es_core.tsv): palabras y expresiones frecuentes
 * con sentidos ya en español, el más habitual primero. Las marcadas «P» alimentan la detección
 * de expresiones de varias palabras.
 */
class CuratedGlossary(private val entries: Map<String, List<DictEntry>>, val phrases: Set<String>) : ChineseDictionary {
    val maxPhraseLength: Int = phrases.maxOfOrNull { it.length } ?: 0
    val size: Int get() = entries.size
    override fun lookup(word: String): List<DictEntry> = entries[word].orEmpty()

    companion object {
        fun parse(text: String): CuratedGlossary {
            val map = LinkedHashMap<String, MutableList<DictEntry>>()
            val phrases = HashSet<String>()
            for (raw in text.lineSequence()) {
                if (raw.isBlank() || raw.startsWith("#")) continue
                val f = raw.split('\t')
                if (f.size < 3) continue
                map.getOrPut(f[0]) { ArrayList() } += DictEntry(f[0], f[1].trim(), f[2].split('|').map { it.trim() }.filter { it.isNotEmpty() })
                if (f.getOrNull(3)?.trim() == "P") phrases += f[0]
            }
            return CuratedGlossary(map, phrases)
        }
    }
}

/** Limpieza de sentidos de CC-CEDICT para mostrarlos (y traducirlos) mejor. */
object SenseCleaner {
    private val PINYIN_REF = Regex("""\[[a-zA-Z0-9:,·\s]+\]""")
    private val TRAD_SIMP = Regex("""\S+\|(\S+)""")
    private val SKIP = listOf("cl:", "variant of", "old variant of", "japanese variant of", "used in ", "see also", "see ", "abbr. for ")

    /** Sentidos útiles, en orden; los clasificadores (CL:) y remisiones se descartan. */
    fun clean(senses: List<String>): List<String> = senses.mapNotNull { s ->
        val t = s.trim()
        if (t.isEmpty() || SKIP.any { t.lowercase().startsWith(it) }) return@mapNotNull null
        TRAD_SIMP.replace(PINYIN_REF.replace(t, ""), "$1").replace(Regex("""\s+"""), " ").trim().ifEmpty { null }
    }.distinct()

    /** Remisiones («variant of 甚麼|什么[shen2 me5]») → palabra a la que remiten. */
    fun referencedWord(sense: String): String? {
        val t = sense.trim().lowercase()
        if (!(t.startsWith("variant of") || t.startsWith("old variant of") || t.startsWith("see "))) return null
        val m = Regex("""(?:\S+\|)?(\p{IsHan}+)\[""").find(sense) ?: return null
        return m.groupValues[1]
    }

    /** Glosa breve: primer fragmento del sentido, sin paréntesis, máximo ~3 palabras. */
    fun brief(sense: String, maxChars: Int = 20): String {
        var t = sense.replace(Regex("""\([^)]*\)"""), "").replace(Regex("""\s+"""), " ").trim()
        t = t.split(';', ',').first().trim()
        t = t.removePrefix("to ").trim()
        val words = t.split(' ').filter { it.isNotEmpty() }
        t = words.take(3).joinToString(" ")
        return if (t.length > maxChars) t.take(maxChars - 1).trimEnd() + "…" else t
    }
}
