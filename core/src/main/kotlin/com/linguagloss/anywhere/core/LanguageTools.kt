package com.linguagloss.anywhere.core

import java.io.InputStream

/** Recursos del chino (segmentación, glosario curado, CC-CEDICT). Todo local. */
class ChineseResources(
    val segmenter: ChineseSegmenter?,
    val curated: CuratedGlossary?,
    val cedict: CedictDictionary?,
) {
    val phrases: PhraseDetector? = curated?.let { PhraseDetector(it.phrases) }

    companion object {
        const val SEGDICT = "/zh/segdict.tsv.gz"
        const val CURATED = "/zh/zh_es_core.tsv"
        const val CEDICT = "/zh/cedict.tsv.gz"

        /** Carga desde los recursos del classpath (dentro de la APK). Lo que falte queda en null. */
        fun loadFromClasspath(open: (String) -> InputStream? = { ChineseResources::class.java.getResourceAsStream(it) }): ChineseResources {
            val seg = runCatching { open(SEGDICT)?.let { ChineseSegmenter(LexiconFrequencies(SortedLexicon.load(it))) } }.getOrNull()
            val cur = runCatching { open(CURATED)?.use { CuratedGlossary.parse(it.readBytes().toString(Charsets.UTF_8)) } }.getOrNull()
            val ced = runCatching { open(CEDICT)?.let { CedictDictionary(SortedLexicon.load(it)) } }.getOrNull()
            return ChineseResources(seg, cur, ced)
        }
    }
}

/**
 * Fachada con caché de las herramientas léxicas: unidades por idioma y pinyin por palabra.
 * Segmentación, pinyin, diccionario, traducción contextual y renderizado están separados;
 * esta clase solo combina los dos primeros con caché LRU (solo en memoria).
 */
interface LexicalStorage {
    fun units(lang: Lang, text: String): List<LexUnit>?
    fun saveUnits(lang: Lang, text: String, units: List<LexUnit>)
    fun pinyin(text: String): List<String?>?
    fun savePinyin(text: String, readings: List<String?>)
}

class LanguageTools(private val zh: ChineseResources?, private val storage: LexicalStorage? = null) {
    private val chineseSegmenter = TextSegmenter(zh?.segmenter, zh?.phrases)
    private val genericSegmenter = TextSegmenter(null, null)
    private val unitCache = TranslationCache<List<LexUnit>>(maxEntries = 600)
    private val pinyinCache = TranslationCache<List<String?>>(maxEntries = 600)

    val hasChineseDictionary: Boolean get() = zh?.segmenter != null
    val resources: ChineseResources? get() = zh

    fun units(text: String, lang: Lang): List<LexUnit> {
        val key = TranslationCache.Key("units", lang.code, text)
        unitCache.get(key)?.let { return it }
        val containsChinese = lang == Lang.CHINESE || PinyinConverter.containsHan(text)
        val disk = storage?.takeIf { !containsChinese || zh != null }
        disk?.units(lang, text)?.let { unitCache.put(key, it); return it }
        // El chino (y cualquier texto con caracteres chinos) usa el segmentador por palabras.
        val seg = if (containsChinese) chineseSegmenter else genericSegmenter
        return seg.units(text).also { unitCache.put(key, it); disk?.saveUnits(lang, text, it) }
    }

    /** Pinyin numérico de cada unidad («chao1 shi4»), resuelto en contexto; null si no es chino. */
    fun pinyinNumeric(text: String, units: List<LexUnit>): List<String?> {
        val key = TranslationCache.Key("pinyin", "zh", text)
        pinyinCache.get(key)?.let { if (it.size == units.size) return it }
        val disk = storage?.takeIf { zh != null }
        disk?.pinyin(text)?.let { if (it.size == units.size) { pinyinCache.put(key, it); return it } }
        val perChar = PinyinConverter.numeric(text)
        val out = units.map { u ->
            if (u.type != UnitType.WORD || !PinyinConverter.containsHan(u.text)) null
            else WordPinyin.resolve(u.text, (u.start until u.end).map { perChar.getOrNull(it) }, zh?.curated, zh?.cedict)
                .let { syl -> if (syl.all { it == null }) null else syl.joinToString(" ") { it ?: "" }.trim() }
        }
        pinyinCache.put(key, out)
        disk?.savePinyin(text, out)
        return out
    }

    /** Pinyin con marcas tonales de cada unidad («chāoshì»). */
    fun pinyin(text: String, units: List<LexUnit>): List<String?> =
        pinyinNumeric(text, units).map { n -> n?.let { WordPinyin.join(it.split(' ')) } }

    fun clear() { unitCache.clear(); pinyinCache.clear() }
}
