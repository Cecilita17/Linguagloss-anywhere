package com.linguagloss.anywhere.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.linguagloss.anywhere.data.CachePolicy
import com.linguagloss.anywhere.data.ServiceStatus
import com.linguagloss.anywhere.linguaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun TranslationCacheSettings() {
    val store = LocalContext.current.linguaApp.persistentTranslations
    val policy by store.policy.collectAsState()
    val stats by store.stats.collectAsState()
    val metrics by ServiceStatus.renderMetrics.collectAsState()
    val scope = rememberCoroutineScope()
    var consent by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }

    fun change(next: CachePolicy) {
        scope.launch {
            busy = true
            error = withContext(Dispatchers.IO) { runCatching { store.configure(next) }.isFailure }
            busy = false
        }
    }
    LaunchedEffect(store) { withContext(Dispatchers.IO) { store.refresh() } }

    SectionCard("Caché de traducciones") {
        SwitchRow("Guardar en el dispositivo", "Traducciones y ayudas lingüísticas cifradas", policy.enabled,
            enabled = !busy) { enabled ->
            if (enabled) consent = true else change(policy.copy(enabled = false))
        }
        if (!policy.enabled && stats.messages > 0) Text("Las entradas guardadas quedan disponibles al reactivar la caché.")
        if (policy.enabled) {
            CacheOption("Conservación", policy.days, linkedMapOf(7 to "7 días", 30 to "30 días",
                90 to "90 días", 0 to "Indefinidamente"), busy) { change(policy.copy(days = it)) }
            CacheOption("Límite de datos cifrados", policy.limitMiB, linkedMapOf(16 to "16 MiB",
                32 to "32 MiB", 128 to "128 MiB", 0 to "Sin límite"), busy) { change(policy.copy(limitMiB = it)) }
            if (policy.limitMiB > 0) Text("Al llegar al límite de espacio se eliminan las entradas más antiguas.")
        }
        Text("${stats.messages} mensajes guardados · ${String.format(Locale.US, "%.2f", stats.bytes / 1048576.0)} MiB de datos cifrados")
        Text("Recuperadas desde RAM en esta sesión · ${metrics.groqHits + metrics.localHits}")
        Text("Recuperadas desde almacenamiento · ${stats.hits}")
        Text("Mensajes de Groq recuperados sin volver a solicitarlos · ${stats.groqAvoided + metrics.groqHits}")
        Text("Ahorro estimado por recuperaciones del disco · USD ${String.format(Locale.US, "%.6f", stats.savedMicros / 1_000_000.0)}")
        OutlinedButton(enabled = !busy, onClick = { clear = true }) { Text("Borrar traducciones guardadas") }
        if (error) Text("No se pudo completar la operación de almacenamiento.")
    }

    if (consent) AlertDialog(onDismissRequest = { consent = false },
        title = { Text("¿Guardar traducciones en este dispositivo?") },
        text = { Text("Las traducciones pueden contener información privada. Se guardan cifradas en el teléfono y se excluyen de las copias de seguridad. Podés desactivar la caché o borrar sus datos desde Ajustes.") },
        confirmButton = { TextButton(onClick = { consent = false; change(policy.copy(enabled = true)) }) { Text("Autorizar") } },
        dismissButton = { TextButton(onClick = { consent = false }) { Text("Cancelar") } })

    if (clear) AlertDialog(onDismissRequest = { clear = false },
        title = { Text("¿Borrar las traducciones guardadas?") },
        text = { Text("Se borran traducciones y ayudas lingüísticas guardadas. Conservás tus preferencias, la clave y los modelos.") },
        confirmButton = { TextButton(onClick = {
            clear = false
            scope.launch {
                busy = true
                error = withContext(Dispatchers.IO) { runCatching { store.clear() }.isFailure }
                if (!error) ServiceStatus.clearCaches()
                busy = false
            }
        }) { Text("Borrar") } },
        dismissButton = { TextButton(onClick = { clear = false }) { Text("Cancelar") } })
}

@Composable
private fun CacheOption(title: String, selected: Int, items: Map<Int, String>, busy: Boolean, change: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(enabled = !busy, onClick = { open = true }) { Text("$title · ${items[selected]}") }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        for ((value, label) in items) DropdownMenuItem(text = { Text(label) }, onClick = { open = false; change(value) })
    }
}
