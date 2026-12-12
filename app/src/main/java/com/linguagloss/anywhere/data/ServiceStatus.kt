package com.linguagloss.anywhere.data

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.ExtractionStats
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.TranslationCache
import com.linguagloss.anywhere.core.Translated
import com.linguagloss.anywhere.service.WhatsAppAccessibilityService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Estado en memoria compartido entre el servicio y la interfaz (mismo proceso). */
object ServiceStatus {
    data class RenderMetrics(val canvasCreations: Long = 0, val layoutBuilds: Long = 0,
        val fullReplacements: Long = 0, val groqHits: Long = 0, val duplicates: Long = 0, val localHits: Long = 0)

    private val _renderMetrics = MutableStateFlow(RenderMetrics())
    val renderMetrics = _renderMetrics.asStateFlow()
    fun setRenderMetrics(metrics: RenderMetrics) { _renderMetrics.value = metrics }
    private val _cacheClear = MutableStateFlow(0L)
    val cacheClear = _cacheClear.asStateFlow()
    fun clearCaches() { SessionCache.cache.clear(); _cacheClear.value++ }

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _diagnostics = MutableStateFlow<Map<String, ExtractionStats>>(emptyMap())
    /** Solo contadores del último análisis de cada app (nunca texto de mensajes ni nombres). */
    val diagnostics: StateFlow<Map<String, ExtractionStats>> = _diagnostics.asStateFlow()

    private val _missing = MutableStateFlow<Set<Lang>>(emptySet())
    /** Idiomas detectados en mensajes para los que falta el modelo de traducción. */
    val missingModels: StateFlow<Set<Lang>> = _missing.asStateFlow()
    fun reportMissing(langs: List<Lang>) { if (langs.isNotEmpty()) _missing.value = _missing.value + langs }
    fun clearMissing() { _missing.value = emptySet() }
    /** Quita los idiomas cuyo modelo ya se descargó. */
    fun pruneMissing(have: Set<Lang>) { _missing.value = _missing.value - have }

    /** true mientras la pantalla de conversación simulada está visible (modo de prueba). */
    @Volatile var simChatVisible: Boolean = false

    /** Estilo de la conversación simulada (modo de prueba): imita WhatsApp o WeChat. */
    @Volatile var simStyle: ChatApp = ChatApp.WHATSAPP

    fun setConnected(value: Boolean) { _connected.value = value; if (!value) _diagnostics.value = emptyMap() }
    fun setDiagnostics(stats: ExtractionStats) { _diagnostics.value = _diagnostics.value + (stats.app to stats) }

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
    val cache = TranslationCache<Translated>(maxEntries = 600)
}
