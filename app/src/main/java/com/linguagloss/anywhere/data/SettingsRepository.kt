package com.linguagloss.anywhere.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.LegacySettings
import com.linguagloss.anywhere.core.OverlayTheme
import com.linguagloss.anywhere.core.UserSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** Preferencias del usuario. Solo ajustes: nunca se guarda contenido de conversaciones. */
class SettingsRepository(private val context: Context) {

    private object K {
        val enabled = booleanPreferencesKey("enabled")
        val showTranslated = booleanPreferencesKey("show_translated")
        val target = stringPreferencesKey("target")
        val source = stringPreferencesKey("source")
        val legacyMode = stringPreferencesKey("mode")        // v0.1: IMMERSIVE | BILINGUAL
        val autoDetect = booleanPreferencesKey("auto_detect")
        val showPronunciation = booleanPreferencesKey("show_pronunciation")
        val showSpanish = booleanPreferencesKey("show_spanish")
        val showWordGloss = booleanPreferencesKey("show_word_gloss")
        val dictionaryMode = booleanPreferencesKey("dictionary_mode")
        val whatsappEnabled = booleanPreferencesKey("app_whatsapp")
        val wechatEnabled = booleanPreferencesKey("app_wechat")
        val fontScale = floatPreferencesKey("font_scale")
        val theme = stringPreferencesKey("overlay_theme")
        val testMode = booleanPreferencesKey("test_mode")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val buttonX = intPreferencesKey("button_x")
        val buttonY = intPreferencesKey("button_y")
    }

    val settings: Flow<UserSettings> = context.dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it.toSettings() }

    suspend fun update(transform: (UserSettings) -> UserSettings) {
        context.dataStore.edit { prefs ->
            val n = transform(prefs.toSettings())
            prefs[K.enabled] = n.enabled
            prefs[K.showTranslated] = n.showTranslated
            prefs[K.target] = n.target.code
            prefs[K.source] = n.source.code
            prefs[K.autoDetect] = n.autoDetect
            prefs[K.showPronunciation] = n.showPronunciation
            prefs[K.showSpanish] = n.showSpanish
            prefs[K.showWordGloss] = n.showWordGloss
            prefs[K.dictionaryMode] = n.dictionaryMode
            prefs[K.whatsappEnabled] = n.whatsappEnabled
            prefs[K.wechatEnabled] = n.wechatEnabled
            prefs[K.fontScale] = n.fontScale
            prefs[K.theme] = n.overlayTheme.name
            prefs[K.testMode] = n.testMode
            prefs[K.onboardingDone] = n.onboardingDone
            prefs[K.buttonX] = n.buttonX
            prefs[K.buttonY] = n.buttonY
        }
    }

    private fun Preferences.toSettings(): UserSettings {
        val d = UserSettings()
        return UserSettings(
            enabled = this[K.enabled] ?: d.enabled,
            showTranslated = this[K.showTranslated] ?: d.showTranslated,
            target = Lang.fromCode(this[K.target]) ?: d.target,
            source = Lang.fromCode(this[K.source]) ?: d.source,
            autoDetect = this[K.autoDetect] ?: d.autoDetect,
            showPronunciation = this[K.showPronunciation] ?: d.showPronunciation,
            showSpanish = LegacySettings.showSpanish(this[K.showSpanish], this[K.legacyMode]),
            showWordGloss = this[K.showWordGloss] ?: d.showWordGloss,
            dictionaryMode = this[K.dictionaryMode] ?: d.dictionaryMode,
            whatsappEnabled = this[K.whatsappEnabled] ?: d.whatsappEnabled,
            wechatEnabled = this[K.wechatEnabled] ?: d.wechatEnabled,
            fontScale = (this[K.fontScale] ?: d.fontScale)
                .coerceIn(UserSettings.MIN_FONT_SCALE, UserSettings.MAX_FONT_SCALE),
            overlayTheme = runCatching { OverlayTheme.valueOf(this[K.theme] ?: "") }.getOrDefault(d.overlayTheme),
            testMode = this[K.testMode] ?: d.testMode,
            onboardingDone = this[K.onboardingDone] ?: d.onboardingDone,
            buttonX = this[K.buttonX] ?: d.buttonX,
            buttonY = this[K.buttonY] ?: d.buttonY,
        )
    }
}
