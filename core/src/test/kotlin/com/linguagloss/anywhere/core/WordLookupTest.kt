package com.linguagloss.anywhere.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WordLookupTest {
    private val es = mapOf(
        "supermarket" to "supermercado", "to play (basketball etc)" to "jugar (baloncesto, etc.)", "to hit" to "golpear",
        "to beat" to "batir", "to strike" to "golpear", "to make (a phone call)" to "hacer (una llamada)", "to type" to "teclear",
        "longan fruit" to "fruta longan", "dragon eye" to "ojo de dragón", "row" to "fila", "line" to "línea",
        "commercial firm" to "empresa comercial", "profession" to "profesión", "to walk" to "caminar", "to go" to "ir",
        "what?" to "¿qué?", "something" to "algo", "anything" to "cualquier cosa",
        "我打篮球" to "I play basketball", "他打我" to "He hit me", "Nachricht" to "mensaje",
    )

    private fun ctx(sentence: String, word: String): WordContext {
        val units = ZhFx.tools.units(sentence, Lang.CHINESE)
        val per = PinyinConverter.numeric(sentence)
        val u = units.first { it.text == word }
        val res = WordPinyin.resolve(word, (u.start until u.end).map { per[it] }, ZhFx.resources.curated, ZhFx.resources.cedict)
        return WordContext(sentence, res.filterNotNull().joinToString(" "))
    }

    @Test fun curatedSpanishMeaningsComeFirst() = runTest {
        val l = WordLookup(MapEngine(es), ZhFx.resources)
        val info = l.lookup("朋友", Lang.CHINESE, ctx("我的朋友", "朋友"))
        assertEquals("amigo", info.primary); assertEquals("péngyou", info.pinyin); assertEquals(LookupSource.CURATED, info.source)
        assertEquals("supermercado", l.lookup("超市", Lang.CHINESE, ctx("我今天想去超市", "超市")).primary)
        assertEquals("qué tal", l.lookup("怎么样", Lang.CHINESE, ctx("你觉得怎么样", "怎么样")).primary)
        assertEquals("por qué", l.lookup("为什么", Lang.CHINESE, ctx("你为什么不来", "为什么")).primary)
        assertEquals("no importa", l.lookup("没关系", Lang.CHINESE, ctx("没关系", "没关系")).primary)
        assertEquals("disculpa", l.lookup("不好意思", Lang.CHINESE, ctx("不好意思", "不好意思")).primary)
        assertEquals("ya", l.lookup("已经", Lang.CHINESE, ctx("他已经走了", "已经")).primary)
        assertEquals("gustar", l.lookup("喜欢", Lang.CHINESE, ctx("我喜欢你", "喜欢")).primary)
        assertTrue(l.lookup("觉得", Lang.CHINESE, ctx("我觉得不错", "觉得")).meanings.containsAll(listOf("considerar", "parecer (a uno)")))
    }

    @Test fun cedictDefinitionsAreTranslatedToSpanishAndCached() = runTest {
        val engine = MapEngine(es)
        val l = WordLookup(engine, ZhFx.resources)
        val info = l.lookup("龙眼", Lang.CHINESE, ctx("我喜欢龙眼", "龙眼"))
        assertEquals(LookupSource.DICTIONARY, info.source)
        assertEquals(listOf("fruta longan", "ojo de dragón"), info.meanings)
        assertTrue(info.untranslated.isEmpty(), "nunca solo inglés si hay modelo de español")
        val calls = engine.calls.count { it.second == Lang.ENGLISH }
        l.lookup("龙眼", Lang.CHINESE, ctx("龙眼很甜", "龙眼"))          // otra frase: las definiciones ya están en caché
        assertEquals(calls, engine.calls.count { it.second == Lang.ENGLISH })
    }

    @Test fun contextRanksTheMatchingSenseFirst() = runTest {
        val l = WordLookup(MapEngine(es), ZhFx.resources)
        assertEquals("jugar (baloncesto, etc.)", l.lookup("打", Lang.CHINESE, WordContext("我打篮球", "da3")).primary)
        assertEquals("golpear", l.lookup("打", Lang.CHINESE, WordContext("他打我", "da3")).primary)
    }

    @Test fun readingInContextSelectsTheDictionaryEntry() = runTest {
        val l = WordLookup(MapEngine(es), ZhFx.resources)
        val walk = l.lookup("行", Lang.CHINESE, WordContext("行", "xing2"))
        val row = l.lookup("行", Lang.CHINESE, WordContext("行", "hang2"))
        assertTrue("caminar" in walk.meanings && "fila" !in walk.meanings, walk.toString())
        assertTrue("fila" in row.meanings && "caminar" !in row.meanings, row.toString())
    }

    @Test fun variantReferencesAreFollowed() = runTest {
        val info = WordLookup(MapEngine(es), ZhFx.resources).lookup("甚麼", Lang.CHINESE, WordContext("甚麼", "shen2 me5"))
        assertEquals("¿qué?", info.primary)
    }

    @Test fun unknownWordsFallBackToLocalMachineTranslation() = runTest {
        val engine = MapEngine(mapOf("咕噜" to "gorgoteo"))
        val info = WordLookup(engine, ZhFx.resources).lookup("咕噜", Lang.CHINESE, WordContext("咕噜", null))
        assertEquals(LookupSource.MACHINE, info.source); assertEquals("gorgoteo", info.primary)
    }

    @Test fun withoutSpanishModelEnglishIsNeverTheOnlyOptionSilently() = runTest {
        val l = WordLookup(MapEngine(es, missing = setOf(Lang.SPANISH)), ZhFx.resources)
        val dict = l.lookup("龙眼", Lang.CHINESE, ctx("我喜欢龙眼", "龙眼"))
        assertTrue(dict.spanishUnavailable, "debe avisar de que falta el modelo de español")
        // Las palabras del glosario curado siguen en español sin conexión ni modelos.
        assertEquals("supermercado", l.lookup("超市", Lang.CHINESE, ctx("我今天想去超市", "超市")).primary)
    }

    @Test fun otherLanguagesUseLocalWordTranslation() = runTest {
        val engine = MapEngine(es)
        val info = WordLookup(engine, null).lookup("Nachricht", Lang.GERMAN, WordContext("Ich habe die Nachricht gelesen."))
        assertEquals("mensaje", info.primary); assertEquals(LookupSource.MACHINE, info.source)
        assertEquals(Lang.SPANISH, engine.calls.single().third)
    }

    @Test fun briefGlossIsShort() = runTest {
        val l = WordLookup(MapEngine(es), ZhFx.resources)
        assertEquals("partícula posesiva", l.brief("的", Lang.CHINESE, WordContext("我的", "de5")))
        assertEquals("supermercado", l.brief("超市", Lang.CHINESE, WordContext("超市", "chao1 shi4")))
        assertEquals("supermarket", SenseCleaner.brief("supermarket (abbr.)"))
        assertEquals("grow up", SenseCleaner.brief("to grow up; to mature"))
    }

    @Test fun senseCleanerDropsClassifiersAndPinyinReferences() {
        assertEquals(listOf("bank"), SenseCleaner.clean(listOf("bank", "CL:家[jia1],個|个[ge4]")))
        assertEquals("什么", SenseCleaner.referencedWord("variant of 甚麼|什么[shen2 me5]"))
    }
}
