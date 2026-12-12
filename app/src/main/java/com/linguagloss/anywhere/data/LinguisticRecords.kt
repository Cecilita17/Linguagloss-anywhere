package com.linguagloss.anywhere.data

import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.LexUnit
import com.linguagloss.anywhere.core.LexicalStorage
import com.linguagloss.anywhere.core.LookupSource
import com.linguagloss.anywhere.core.UnitType
import com.linguagloss.anywhere.core.WordInfo
import org.json.JSONArray
import org.json.JSONObject

internal class LinguisticRecords(private val cache: PersistentTranslations) : LexicalStorage {
    private fun address(kind: String, lang: String, text: String) =
        CacheAddress(kind, listOf("jieba-1-cedict-1-format-1", lang, text))

    override fun units(lang: Lang, text: String): List<LexUnit>? =
        cache.read(address("segments", lang.code, text))?.let { record ->
            runCatching {
                val a = record.getJSONArray("units")
                List(a.length()) { i ->
                    val u = a.getJSONArray(i)
                    val start = u.getInt(0)
                    val end = u.getInt(1)
                    LexUnit(text.substring(start, end), start, end, UnitType.valueOf(u.getString(2)),
                        u.getInt(3), u.getBoolean(4), u.getBoolean(5))
                }
            }.getOrNull()
        }

    override fun saveUnits(lang: Lang, text: String, units: List<LexUnit>) {
        if (!cache.policy.value.enabled) return
        cache.write(address("segments", lang.code, text), JSONObject().put("units", JSONArray(units.map {
            JSONArray(listOf(it.start, it.end, it.type.name, it.wordIndex, it.breakBefore, it.phrase))
        })))
    }

    override fun pinyin(text: String): List<String?>? = cache.read(address("pinyin", "zh", text))?.let {
        val a = it.optJSONArray("readings") ?: return@let null
        List(a.length()) { i -> if (a.isNull(i)) null else a.optString(i) }
    }

    override fun savePinyin(text: String, readings: List<String?>) {
        if (!cache.policy.value.enabled) return
        cache.write(address("pinyin", "zh", text), JSONObject().put("readings", JSONArray(readings)))
    }
}

internal fun WordInfo.record() = JSONObject().put("pinyin", pinyin ?: JSONObject.NULL)
    .put("meanings", JSONArray(meanings)).put("untranslated", JSONArray(untranslated))
    .put("source", source.name).put("missing", spanishUnavailable)

internal fun JSONObject.wordInfo(word: String, lang: Lang) = runCatching {
    fun strings(name: String) = getJSONArray(name).let { a -> List(a.length()) { a.getString(it) } }
    WordInfo(word, lang, nullableString("pinyin"), strings("meanings"), strings("untranslated"),
        LookupSource.valueOf(getString("source")), getBoolean("missing"))
}.getOrNull()
