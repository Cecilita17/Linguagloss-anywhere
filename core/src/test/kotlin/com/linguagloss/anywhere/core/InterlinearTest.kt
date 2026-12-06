package com.linguagloss.anywhere.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InterlinearTest {
    private val zhTranslated = Translated("你好吗", "Hola, ¿cómo estás?", Lang.SPANISH, true)

    @Test fun fourModesForChinese() {
        val s = UserSettings(target = Lang.CHINESE)
        assertEquals(InterlinearMode.TARGET_PRONUNCIATION, s.interlinear)               // pinyin activado por defecto
        assertEquals(InterlinearMode.TARGET_ONLY, s.copy(showPronunciation = false).interlinear)
        assertEquals(InterlinearMode.FULL, s.copy(showSpanish = true).interlinear)
        assertEquals(InterlinearMode.TARGET_SPANISH, s.copy(showPronunciation = false, showSpanish = true).interlinear)
    }

    @Test fun pronunciationOnlyCountsForChinese() {
        val s = UserSettings(target = Lang.RUSSIAN, showPronunciation = true)
        assertEquals(InterlinearMode.TARGET_ONLY, s.interlinear)
        assertEquals(InterlinearMode.TARGET_SPANISH, s.copy(showSpanish = true).interlinear)
    }

    @Test fun withInterlinearRoundTrips() {
        for (m in InterlinearMode.entries) assertEquals(m, UserSettings(target = Lang.CHINESE).withInterlinear(m).interlinear)
    }

    @Test fun layersFollowSettings() {
        val s = UserSettings(target = Lang.CHINESE)
        assertEquals(listOf(LayerKind.TARGET_RUBY), LayerBuilder.wanted(s, zhTranslated).map { it.kind })
        assertEquals(listOf(LayerKind.TARGET_RUBY, LayerKind.SPANISH), LayerBuilder.wanted(s.copy(showSpanish = true), zhTranslated).map { it.kind })
        assertEquals(listOf(LayerKind.TARGET), LayerBuilder.wanted(s.copy(showPronunciation = false), zhTranslated).map { it.kind })
        // el lector ampliado muestra siempre el español si existe
        assertEquals(2, LayerBuilder.wanted(s, zhTranslated, includeSpanish = true).size)
        // sin caracteres chinos no hay pinyin que dibujar
        assertEquals(LayerKind.TARGET, LayerBuilder.wanted(s, Translated("OK!", null, null, true)).first().kind)
    }

    @Test fun legacyBilingualModeMigratesToSpanishLayer() {
        assertTrue(LegacySettings.showSpanish(null, "BILINGUAL"))
        assertFalse(LegacySettings.showSpanish(null, "IMMERSIVE"))
        assertFalse(LegacySettings.showSpanish(null, null))
        assertFalse(LegacySettings.showSpanish(false, "BILINGUAL"))   // lo ya guardado manda
    }

    @Test fun autoDetectIsOnByDefaultWithSpanishFallback() {
        val s = UserSettings()
        assertTrue(s.autoDetect); assertEquals(Lang.SPANISH, s.source)
        assertEquals("auto:es", s.sourceSpec.keyCode); assertEquals("pt", SourceSpec(false, Lang.PORTUGUESE).keyCode)
    }
}
