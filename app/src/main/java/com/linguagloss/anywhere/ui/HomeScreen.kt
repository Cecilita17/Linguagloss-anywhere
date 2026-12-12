package com.linguagloss.anywhere.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.linguagloss.anywhere.R
import com.linguagloss.anywhere.core.ChatApp
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.OverlayTheme
import com.linguagloss.anywhere.core.UserSettings
import com.linguagloss.anywhere.data.ServiceStatus
import com.linguagloss.anywhere.sim.SimulatedChatActivity
import kotlin.math.roundToInt

@Composable
fun Logo(size: Int = 56) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size / 3).dp)).background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size((size * 1.5f).dp))
    }
}

@Composable
fun HomeScreen(
    s: UserSettings,
    vm: MainViewModel,
    onPrivacy: () -> Unit,
) {
    val ctx = LocalContext.current
    val service = rememberServiceState()
    val models by vm.modelState.collectAsState()
    val renderMetrics by ServiceStatus.renderMetrics.collectAsState()
    val diag by ServiceStatus.diagnostics.collectAsState()
    var confirmDelete by remember { mutableStateOf(false) }

    val needed = s.neededModels()
    val ready = needed.all { it in models.downloaded }
    val detectedMissing by ServiceStatus.missingModels.collectAsState()
    val missingNow = detectedMissing.filter { it !in models.downloaded }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Logo()
            Column {
                Text("LinguaGloss Anywhere", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Tus chats, en el idioma que aprendés", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Estado del servicio
        SectionCard("Servicio de accesibilidad") {
            val label = when {
                service.connected -> "Activo"
                service.enabledInSystem -> "Habilitado, conectando…"
                else -> "Desactivado"
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatusDot(service.connected)
                Text(label, style = MaterialTheme.typography.titleSmall)
            }
            if (!service.connected) {
                Text(
                    "Android necesita que lo actives manualmente en Ajustes › Accesibilidad.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = { openAccessibilitySettings(ctx) }) { Text("Abrir ajustes de accesibilidad") }
            }
        }

        // Interruptor principal
        SectionCard("Traducción") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Traducir chats", style = MaterialTheme.typography.titleSmall)
                    Text("Muestra las traducciones sobre los mensajes. No cambia nada en WhatsApp ni en WeChat.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = s.enabled, onCheckedChange = { v -> vm.update { it.copy(enabled = v) } })
            }
        }

        // Aplicaciones compatibles (interruptores independientes)
        SectionCard("Aplicaciones compatibles") {
            SwitchRow("WhatsApp", "com.whatsapp", s.whatsappEnabled) { v -> vm.update { it.withApp(ChatApp.WHATSAPP, v) } }
            SwitchRow("WeChat", "com.tencent.mm", s.wechatEnabled) { v -> vm.update { it.withApp(ChatApp.WECHAT, v) } }
            Text(
                "El servicio solo lee las apps activadas aquí. Desactivar una quita al instante sus superposiciones.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        TranslationEngineSettings()
        TranslationCacheSettings()
        TranslationTestSettings(s.target)

        // Idiomas
        SectionCard("Idiomas") {
            LanguageDropdown(
                label = "Idioma que quiero aprender",
                selected = s.target,
                options = Lang.learningTargets,
                onSelected = { l -> vm.update { it.copy(target = l, source = if (it.source == l) Lang.SPANISH else it.source) } },
            )
            SourcePicker(s) { f -> vm.update(f) }
        }

        // Modelo
        SectionCard("Modelo de traducción") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    models.busy -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else -> StatusDot(ready)
                }
                Text(
                    when {
                        models.busy -> "Descargando o procesando…"
                        !models.checked -> "Comprobando…"
                        ready -> "Listo · funciona sin conexión"
                        else -> "Falta descargar: " + needed.filter { it !in models.downloaded }.joinToString { it.spanishName }
                    },
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (models.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            models.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (!ready) {
                Button(onClick = { vm.download(needed) }, enabled = !models.busy) { Text("Descargar modelo") }
            }
            if (missingNow.isNotEmpty()) {
                Text(
                    "Se detectaron mensajes en " + missingNow.joinToString { it.spanishName } + " y falta su modelo.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
                Button(onClick = { vm.download(missingNow) }, enabled = !models.busy) { Text("Descargar idiomas detectados") }
            }
            OutlinedButton(onClick = { confirmDelete = true }, enabled = !models.busy && models.downloaded.size > 1) {
                Text("Eliminar modelos descargados")
            }
        }

        // Visualización
        SectionCard("Visualización") {
            SwitchRow("Superponer traducciones", "Cuando está apagado, podés traducir desde el lector ampliado (≡).",
                s.showTranslated) { show -> vm.update { it.copy(showTranslated = show) } }
            InterlinearPicker(s) { mode -> vm.setInterlinear(mode) }
            Text("Formato interlineal por palabras", style = MaterialTheme.typography.labelLarge)
            SwitchRow(
                "Mostrar pinyin", if (s.target.hasPronunciation) "Arriba de cada palabra, con marcas tonales" else "Solo disponible para chino",
                checked = s.showPronunciation && s.target.hasPronunciation, enabled = s.target.hasPronunciation,
            ) { v -> vm.update { it.copy(showPronunciation = v) } }
            SwitchRow("Mostrar traducción por palabra", "Significado breve en español debajo de cada palabra", s.showWordGloss) { v ->
                vm.update { it.copy(showWordGloss = v) }
            }
            SwitchRow("Mostrar traducción completa de la oración", "Traducción al español de todo el mensaje", s.showSpanish) { v ->
                vm.update { it.copy(showSpanish = v) }
            }
            SwitchRow(
                "Modo diccionario",
                if (com.linguagloss.anywhere.overlay.TranslationOverlay.supportsTouchRegions)
                    "Toca una palabra traducida para ver su significado. También se alterna desde el botón flotante (mantener pulsado)."
                else "En esta versión de Android se usa dentro del lector ampliado (≡).",
                s.dictionaryMode,
            ) { v -> vm.update { it.copy(dictionaryMode = v) } }
            Text("Tamaño de letra: ${(s.fontScale * 100).roundToInt()} %", style = MaterialTheme.typography.labelLarge)
            Slider(
                value = s.fontScale,
                onValueChange = { v -> vm.update { it.copy(fontScale = v) } },
                valueRange = UserSettings.MIN_FONT_SCALE..UserSettings.MAX_FONT_SCALE,
            )
            Text("Tema de respaldo de las superposiciones", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((theme, name) in listOf(OverlayTheme.AUTO to "Automático", OverlayTheme.LIGHT to "Claro", OverlayTheme.DARK to "Oscuro")) {
                    FilterChip(
                        selected = s.overlayTheme == theme,
                        onClick = { vm.update { it.copy(overlayTheme = theme) } },
                        label = { Text(name) },
                    )
                }
            }
            Text(
                "Solo se usa si no se puede leer el color real de las burbujas de WhatsApp o WeChat.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = { openChatApp(ctx, ChatApp.WHATSAPP) }, modifier = Modifier.weight(1f), enabled = s.whatsappEnabled) { Text("Abrir WhatsApp") }
            Button(onClick = { openChatApp(ctx, ChatApp.WECHAT) }, modifier = Modifier.weight(1f), enabled = s.wechatEnabled) { Text("Abrir WeChat") }
        }

        // Pruebas y diagnóstico
        SectionCard("Prueba sin chats reales") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Modo de prueba", style = MaterialTheme.typography.titleSmall)
                    Text("Permite que el servicio actúe también sobre la conversación simulada de esta app.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = s.testMode, onCheckedChange = { v -> vm.update { it.copy(testMode = v) } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { SimulatedChatActivity.open(ctx, ChatApp.WHATSAPP) }) { Text("Simular WhatsApp") }
                OutlinedButton(onClick = { SimulatedChatActivity.open(ctx, ChatApp.WECHAT) }) { Text("Simular WeChat") }
            }
            // «Último análisis»: solo contadores por app (nunca texto, nombres ni contenido).
            Text("Último análisis", style = MaterialTheme.typography.labelLarge)
            Text("Canvas creados: ${renderMetrics.canvasCreations} · maquetaciones: ${renderMetrics.layoutBuilds} · reemplazos completos: ${renderMetrics.fullReplacements}")
            if (diag.isEmpty()) {
                Text("Sin análisis todavía. Abre una conversación con el servicio activo.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for ((app, d) in diag.toSortedMap()) {
                Text(
                    "$app: ${d.nodes} nodos · ${d.textNodes} con texto · lista de mensajes: " +
                        (if (d.listFound) "sí" else "no (modo alternativo)") + " · campo de escritura: " +
                        (if (d.editableFound) "sí" else "no") +
                        (if (app.startsWith("WeChat")) " · avatares: ${d.avatars}" else "") +
                        " · mensajes detectados: ${d.messages} (${d.received} recibidos, ${d.sent} enviados)",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        OutlinedButton(onClick = onPrivacy, modifier = Modifier.fillMaxWidth()) { Text("Privacidad") }
        Spacer(Modifier.size(12.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("¿Eliminar los modelos?") },
            text = { Text("Se borrarán los modelos de traducción del dispositivo. Para volver a traducir tendrás que descargarlos de nuevo (necesita Internet).") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteAllModels() }) { Text("Eliminar") } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}
