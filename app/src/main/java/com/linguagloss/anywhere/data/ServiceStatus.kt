package com.linguagloss.anywhere.data

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import com.linguagloss.anywhere.core.ExtractionStats
import com.linguagloss.anywhere.core.TranslationCache
import com.linguagloss.anywhere.service.WhatsAppAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado en memoria compartido entre el servicio y la interfaz (mismo proceso). */
object ServiceStatus {
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _diagnostics = MutableStateFlow<ExtractionStats?>(null)
    /** Solo contadores del último análisis (nunca texto de mensajes). */
    val diagnostics: StateFlow<ExtractionStats?> = _diagnostics.asStateFlow()

    /** true mientras la pantalla de conversación simulada está visible (modo de prueba). */
    @Volatile var simChatVisible: Boolean = false

    fun setConnected(value: Boolean) { _connected.value = value; if (!value) _diagnostics.value = null }
    fun setDiagnostics(stats: ExtractionStats) { _diagnostics.value = stats }

    fun isEnabledInSystem(context: Context): Boolean {
        val expected = ComponentName(context, WhatsAppAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
    }
}

/** Caché de traducciones en RAM. Se vacía al desactivar el servicio. Nunca se escribe a disco. */
object SessionCache {
    val cache = TranslationCache(maxEntries = 600)
}
