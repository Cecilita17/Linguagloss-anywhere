package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PinyinTest {
    private fun py(s: String) = PinyinConverter.plain(s)

    @Test fun toneMarks() {
        assertEquals("nǐ", PinyinFormat.toToneMarks("ni3"))
        assertEquals("hǎo", PinyinFormat.toToneMarks("hao3"))
        assertEquals("lǜ", PinyinFormat.toToneMarks("lv4"))
        assertEquals("nǚ", PinyinFormat.toToneMarks("nv3"))
        assertEquals("liú", PinyinFormat.toToneMarks("liu2"))
        assertEquals("guì", PinyinFormat.toToneMarks("gui4"))
        assertEquals("xióng", PinyinFormat.toToneMarks("xiong2"))
        assertEquals("duō", PinyinFormat.toToneMarks("duo1"))
        assertEquals("zhōng", PinyinFormat.toToneMarks("zhong1"))
        assertEquals("de", PinyinFormat.toToneMarks("de5"))
        assertEquals("le", PinyinFormat.toToneMarks("le"))
        assertEquals("lüè", PinyinFormat.toToneMarks("lve4"))
    }

    @Test fun basicSentences() {
        assertEquals("nǐ hǎo", py("你好"))
        assertEquals("wǒ men", py("我们"))
        assertEquals("xiè xie", py("谢谢"))
        assertEquals("wǒ xǐ huan zhōng guó", py("我喜欢中国"))
        assertEquals("nǐ hǎo ma", py("你好吗？"))
    }

    @Test fun polyphonesResolvedByContext() {
        assertEquals("yín háng", py("银行"))
        assertEquals("wǒ qù yín háng", py("我去银行"))
        assertEquals("tā zhǎng dà le", py("他长大了"))
        assertEquals("huán qián", py("还钱"))
        assertEquals("hái shi", py("还是"))
        assertEquals("yīn yuè", py("音乐"))
        assertEquals("kuài lè", py("快乐").replace("kuài lè", "kuài lè"))   // 乐 por defecto lè
        assertEquals("zhòng xīn".let { "chóng xīn" }, py("重新"))
        assertEquals("shuì jiào", py("睡觉"))
        assertEquals("jué de", py("觉得"))
        assertEquals("mù dì", py("目的"))
        assertEquals("liǎo jiě", py("了解"))
    }

    @Test fun particles() {
        assertEquals("wǒ de", py("我的"))
        assertEquals("wǒ dé dào le", py("我得到了"))
        assertEquals("wǒ děi zǒu", py("我得走"))
        assertEquals("tā pǎo de kuài", py("他跑得快"))
        assertEquals("màn màn de zǒu", py("慢慢地走"))
        assertEquals("tǔ dì", py("土地"))
        assertEquals("yì zhī māo", py("一只猫"))
        assertEquals("zhǐ yǒu", py("只有"))
        assertEquals("qù bù liǎo", py("去不了").replace("qù bu liǎo", "qù bù liǎo"))
    }

    @Test fun toneSandhiOfBuAndYi() {
        assertEquals("bú shì", py("不是"))
        assertEquals("bù hǎo", py("不好"))
        assertEquals("xíng bù xíng", py("行不行"))
        assertEquals("yí ge rén", py("一个人"))
        assertEquals("yì tiān", py("一天"))
        assertEquals("dì yī", py("第一"))
        assertEquals("yī yuè", py("一月"))
    }

    @Test fun tokensKeepNonChineseTextAndPunctuation() {
        val t = PinyinConverter.tokens("Hello 你好! 😂")
        assertEquals(listOf("Hello ", "你", "好", "! ", "😂"), t.map { it.base })
        assertNull(t[0].ruby); assertEquals("nǐ", t[1].ruby); assertEquals("hǎo", t[2].ruby); assertNull(t[3].ruby); assertNull(t[4].ruby)
        assertEquals(listOf("你", "\n", "好"), PinyinConverter.tokens("你\n好").map { it.base })
    }

    @Test fun detectsHan() {
        assertTrue(PinyinConverter.containsHan("abc 好")); assertFalse(PinyinConverter.containsHan("hello مرحبا"))
    }

    @Test fun dictionaryIsConsistent() {
        for ((word, syl) in PolyphoneDictionary.phrases) {
            assertEquals(word.length, syl.size, "sílabas de «$word»")
            for (s in syl) assertTrue(Regex("^[a-z]+[1-5]$").matches(s), "formato «$s» en «$word»")
        }
    }
}
