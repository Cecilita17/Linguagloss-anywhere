package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Comprueba el CC-CEDICT completo que se empaqueta en la APK. Solo existe en CI (se genera con
 * tools/build_cedict.py antes de compilar); en local, sin el archivo, la prueba no hace nada.
 */
class FullCedictTest {
    @Test fun bundledCedictHasTheRequiredWords() {
        val cedict = ZhFx.real.cedict ?: return
        for (w in listOf("超市", "朋友", "觉得", "喜欢", "已经", "怎么样", "为什么", "没关系", "不好意思", "今天")) {
            assertTrue(cedict.lookup(w).isNotEmpty(), "falta $w en CC-CEDICT")
        }
        assertTrue(cedict.lookup("超市").any { e -> e.senses.any { it.contains("supermarket") } })
        assertTrue(cedict.lookup("超市").all { it.pinyin.startsWith("chao1 shi4") })
    }

    @Test fun loadingTheBundledDictionariesIsFast() {
        val t0 = System.nanoTime()
        val res = ChineseResources.loadFromClasspath()
        val ms = (System.nanoTime() - t0) / 1_000_000
        if (res.cedict == null) return
        assertTrue(ms < 8000, "carga en $ms ms")
    }
}
