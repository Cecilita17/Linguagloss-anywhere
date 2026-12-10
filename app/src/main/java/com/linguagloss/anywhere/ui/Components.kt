package com.linguagloss.anywhere.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.UserSettings
import com.linguagloss.anywhere.data.ServiceStatus

/** Tarjeta con título, usada en toda la interfaz. */
@Composable
fun SectionCard(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
fun StatusDot(active: Boolean, color: androidx.compose.ui.graphics.Color? = null) {
    val c = color ?: if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    Box(Modifier.size(12.dp).clip(CircleShape).background(c))
}

@Composable
fun LanguageDropdown(
    label: String,
    selected: Lang,
    options: List<Lang>,
    onSelected: (Lang) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.size(4.dp))
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text("${selected.spanishName}  (${selected.buttonCode})")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (lang in options) {
                    DropdownMenuItem(
                        text = { Text("${lang.spanishName} · ${lang.nativeName}") },
                        onClick = { expanded = false; onSelected(lang) },
                    )
                }
            }
        }
    }
}

/** Idiomas cuyo modelo hace falta tener descargado (el inglés es el pivote de ML Kit y siempre cuenta como listo). */
fun UserSettings.neededModels(): List<Lang> =
    (listOf(target, source) + listOfNotNull(Lang.SPANISH.takeIf { showSpanish })).distinct()

/** Origen: «Detectar automáticamente» o un idioma fijo; con detección, un idioma de respaldo. */
@Composable
fun SourcePicker(s: UserSettings, onChange: ((UserSettings) -> UserSettings) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("Idioma original de los mensajes", style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(4.dp))
            Box {
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.autoDetect) "Detectar automáticamente" else "${s.source.spanishName}  (${s.source.buttonCode})")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Detectar automáticamente") },
                        onClick = { expanded = false; onChange { it.copy(autoDetect = true) } },
                    )
                    for (lang in Lang.entries.filter { it != s.target }) {
                        DropdownMenuItem(
                            text = { Text("${lang.spanishName} · ${lang.nativeName}") },
                            onClick = { expanded = false; onChange { it.copy(autoDetect = false, source = lang) } },
                        )
                    }
                }
            }
        }
        if (s.autoDetect) {
            LanguageDropdown(
                label = "Idioma de respaldo (si no se puede detectar)",
                selected = s.source,
                options = Lang.entries.filter { it != s.target },
                onSelected = { l -> onChange { it.copy(source = l) } },
            )
            Text(
                "Cada mensaje se analiza por separado en tu teléfono. Los muy cortos o ambiguos usan el idioma de respaldo.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Las cuatro combinaciones de capas. La pronunciación solo está disponible si el idioma de aprendizaje la tiene (chino). */
@Composable
fun InterlinearPicker(s: UserSettings, onSelect: (com.linguagloss.anywhere.core.InterlinearMode) -> Unit) {
    val pron = s.target.hasPronunciation
    val options = listOf(
        Triple(com.linguagloss.anywhere.core.InterlinearMode.TARGET_ONLY, "Solo idioma de aprendizaje", false),
        Triple(com.linguagloss.anywhere.core.InterlinearMode.TARGET_PRONUNCIATION, "Pronunciación + idioma de aprendizaje", true),
        Triple(com.linguagloss.anywhere.core.InterlinearMode.TARGET_SPANISH, "Idioma de aprendizaje + español", false),
        Triple(com.linguagloss.anywhere.core.InterlinearMode.FULL, "Pronunciación + aprendizaje + español", true),
    )
    Column {
        for ((mode, label, needsPron) in options) {
            val enabled = !needsPron || pron
            Row(
                Modifier.fillMaxWidth().selectable(
                    selected = s.interlinear == mode, enabled = enabled, role = Role.RadioButton,
                    onClick = { onSelect(mode) },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = s.interlinear == mode, onClick = null, enabled = enabled)
                Text(
                    label, Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
        }
        Text(
            if (pron) "En chino, el pinyin va arriba de cada palabra y el español debajo."
            else "La pronunciación (pinyin) solo está disponible para chino.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

data class ServiceUiState(val enabledInSystem: Boolean, val connected: Boolean)

/** Estado del servicio de accesibilidad; se refresca al volver a la app (tras visitar Ajustes). */
@Composable
fun rememberServiceState(): ServiceUiState {
    val ctx = LocalContext.current
    val connected by ServiceStatus.connected.collectAsState()
    var enabled by remember { mutableStateOf(ServiceStatus.isEnabledInSystem(ctx)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) enabled = ServiceStatus.isEnabledInSystem(ctx)
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return ServiceUiState(enabled, connected)
}

fun openAccessibilitySettings(ctx: Context) {
    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun openAppInfo(ctx: Context) {
    ctx.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

fun openWhatsApp(ctx: Context) = openChatApp(ctx, com.linguagloss.anywhere.core.ChatApp.WHATSAPP)

fun openChatApp(ctx: Context, app: com.linguagloss.anywhere.core.ChatApp) {
    val intent = ctx.packageManager.getLaunchIntentForPackage(app.packageName)
    if (intent == null) Toast.makeText(ctx, "${app.displayName} no está instalado", Toast.LENGTH_SHORT).show()
    else ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Fila con título, explicación e interruptor. */
@Composable
fun SwitchRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}
