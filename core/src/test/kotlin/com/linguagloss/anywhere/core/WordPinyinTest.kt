package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WordPinyinTest {
    private fun pinyinOf(text: String): Map<String, String?> {
        val units = ZhFx.tools.units(text, Lang.CHINESE)
        val p = ZhFx.tools.pinyin(text, units)
        return units.indices.filter { units[it].isWord }.associate { units[it].text to p[it] }
    }

    @Test fun pinyinIsPerWordWithToneMarks() {
        val p = pinyinOf("我今天想去超市。")
        assertEquals("jīntiān", p["今天"]); assertEquals("chāoshì", p["超市"]); assertEquals("wǒ", p["我"])
    }

    @Test fun polyphonesAreResolvedByTheSegmentedWord() {
        assertEquals("juéde", pinyinOf("我觉得很好")["觉得"])
        assertEquals("shuìjiào", pinyinOf("我要睡觉了")["睡觉"])
        assertEquals("yínháng", pinyinOf("我在银行工作")["银行"])
        assertEquals("zhǎngdà", pinyinOf("孩子长大了")["长大"])
        assertEquals("chángchéng", pinyinOf("我想去长城")["长城"])
        assertEquals("xíngzǒu", pinyinOf("他在路上行走")["行走"])
    }

    @Test fun sandhiAndNeutralTonesAreKept() {
        assertEquals("búkèqi", pinyinOf("不客气！")["不客气"])
        assertEquals("yìqǐ", pinyinOf("我们一起去")["一起"])
        assertEquals("péngyou", pinyinOf("我的朋友")["朋友"])
    }

    @Test fun apostropheSeparatesAmbiguousSyllables() {
        assertEquals("xī'ān", pinyinOf("我在西安")["西安"])
    }

    @Test fun nonChineseUnitsHaveNoPinyin() {
        val text = "我在WiFi"
        val units = ZhFx.tools.units(text, Lang.CHINESE)
        assertNull(ZhFx.tools.pinyin(text, units)[units.indexOfFirst { it.text == "WiFi" }])
    }

    @Test fun curatedGlossaryHasOneSyllablePerCharacter() {
        val text = javaClass.getResourceAsStream(ChineseResources.CURATED)!!.readBytes().toString(Charsets.UTF_8)
        for (line in text.lines().filter { it.isNotBlank() && !it.startsWith("#") }) {
            val f = line.split('\t')
            assertEquals(f[0].length, f[1].split(' ').size, "sílabas de ${f[0]}")
            assertTrue(f[2].isNotBlank())
        }
    }
}
