package com.linguagloss.anywhere

import android.app.Application
import android.content.Context
import com.linguagloss.anywhere.data.SettingsRepository
import com.linguagloss.anywhere.translation.ModelManager

class LinguaGlossApp : Application() {
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val modelManager: ModelManager by lazy { ModelManager() }
}

val Context.linguaApp: LinguaGlossApp get() = applicationContext as LinguaGlossApp
