package com.linguagloss.anywhere.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.UserSettings
import com.linguagloss.anywhere.linguaApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ModelUiState(
    val downloaded: Set<Lang> = emptySet(),
    val checked: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.linguaApp.settingsRepository
    private val models = app.linguaApp.modelManager

    /** null mientras se cargan las preferencias. */
    val settings: StateFlow<UserSettings?> =
        repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _models = MutableStateFlow(ModelUiState())
    val modelState: StateFlow<ModelUiState> = _models.asStateFlow()

    init { refreshModels() }

    fun update(transform: (UserSettings) -> UserSettings) {
        viewModelScope.launch { repo.update(transform) }
    }

    fun refreshModels() {
        viewModelScope.launch {
            try {
                _models.value = _models.value.copy(downloaded = models.downloadedLanguages(), checked = true)
            } catch (e: Exception) {
                _models.value = _models.value.copy(checked = true)
            }
        }
    }

    fun download(source: Lang, target: Lang) {
        if (_models.value.busy) return
        viewModelScope.launch {
            _models.value = _models.value.copy(busy = true, error = null)
            try {
                models.download(source, target)
                _models.value = _models.value.copy(downloaded = models.downloadedLanguages(), busy = false)
            } catch (e: Exception) {
                _models.value = _models.value.copy(
                    busy = false,
                    error = "No se pudo descargar el modelo. Revisa tu conexión a Internet e inténtalo de nuevo.",
                )
            }
        }
    }

    fun deleteAllModels() {
        viewModelScope.launch {
            _models.value = _models.value.copy(busy = true, error = null)
            models.deleteAll()
            _models.value = _models.value.copy(downloaded = runCatching { models.downloadedLanguages() }.getOrDefault(emptySet()), busy = false)
        }
    }
}
