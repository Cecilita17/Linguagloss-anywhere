package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ChineseSegmentationTest {
    private fun seg(s: String) = ZhFx.words(s)

    @Test fun realDictionaryIsBundled() {
        assertTrue(ZhFx.real.segmenter != null, "falta resources/zh/segdict.tsv.gz")
        assertTrue(ZhFx.real.curated != null && ZhFx.real.curated!!.size > 250)
    }

    @Test fun segmentsTheReferenceSentenceByWordsNotCharacters() {
        assertEquals(listOf("我", "今天", "想", "去", "超市"), seg("我今天想去超市。"))
    }

    @Test fun commonCompoundWordsStayWhole() {
        val cases = mapOf(
            "我的朋友很好" to "朋友", "我觉得不错" to "觉得", "我喜欢你" to "喜欢", "他已经走了" to "已经",
            "你觉得怎么样" to "怎么样", "你为什么不来" to "为什么", "没关系，下次吧" to "没关系", "不好意思，我迟到了" to "不好意思",
        )
        for ((sentence, word) in cases) assertTrue(word in seg(sentence), "$word debe ser una unidad en «$sentence»: ${seg(sentence)}")
    }

    @Test fun contextDecidesAmbiguousSplits() {
        assertEquals(listOf("研究", "生命", "的", "起源"), seg("研究生命的起源"))
        assertEquals(listOf("结婚", "的", "和", "尚未", "结婚", "的"), seg("结婚的和尚未结婚的"))
        assertEquals(listOf("我", "在", "银行", "工作"), seg("我在银行工作"))
    }

    @Test fun phraseDetectorMergesFrequentExpressions() {
        val units = ZhFx.tools.units("你什么时候到？没问题！", Lang.CHINESE)
        val w = units.filter { it.isWord }
        assertTrue(w.any { it.text == "什么时候" && it.phrase }, w.toString())
        assertTrue(w.any { it.text == "没问题" && it.phrase }, w.toString())
    }

    @Test fun sentenceFinalParticleIsSplitFromNoun() {
        assertEquals(listOf("我们", "一起", "去", "吃饭", "然后", "去", "看", "电影", "吧"), seg("我们一起去吃饭，然后去看电影吧。"))
    }

    @Test fun unitsCoverTheTextExactlyWithLatinNumbersAndPunctuation() {
        val text = "我7点在WiFi咖啡店等你，好吗？😊"
        val units = ZhFx.tools.units(text, Lang.CHINESE)
        assertEquals(text, units.joinToString("") { it.text })
        for (u in units) assertEquals(u.text, text.substring(u.start, u.end))
        assertTrue(units.any { it.text == "WiFi" && it.isWord })
        assertTrue(units.any { it.text == "咖啡店" || it.text == "咖啡" })
        assertTrue(units.first { it.text == "，" }.let { !it.breakBefore }, "la coma no puede empezar línea")
        assertEquals((0 until units.count { it.isWord }).toList(), units.filter { it.isWord }.map { it.wordIndex })
    }

    @Test fun withoutDictionaryFallsBackToCharactersButNeverCrashes() {
        val units = TextSegmenter(null, null).units("超市")
        assertEquals(listOf("超", "市"), units.map { it.text })
    }

    @Test fun segmentationIsFastEnoughForVisibleMessages() {
        val tools = LanguageTools(ZhFx.resources)
        val sentences = (0 until 300).map { "我们${it}点在市中心的那家新餐厅见面比较方便，大家觉得怎么样？如果有人想早一点到，也可以先去旁边的咖啡店坐一会儿。" }
        val t0 = System.nanoTime()
        for (s in sentences) tools.units(s, Lang.CHINESE)
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(ms < 3000, "300 mensajes largos tardaron $ms ms")
    }
}
