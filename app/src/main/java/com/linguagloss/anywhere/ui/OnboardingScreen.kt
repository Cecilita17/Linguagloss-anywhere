package com.linguagloss.anywhere.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.UserSettings

private const val LAST_STEP = 5

@Composable
fun OnboardingScreen(s: UserSettings, vm: MainViewModel) {
    val ctx = LocalContext.current
    val service = rememberServiceState()
    val models by vm.modelState.collectAsState()
    var step by rememberSaveable { mutableIntStateOf(0) }
    val needed = s.neededModels()
    val ready = needed.all { it in models.downloaded }

    BackHandler(enabled = step > 0) { step-- }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Logo(44)
            Column {
                Text("LinguaGloss Anywhere", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("Paso ${step + 1} de ${LAST_STEP + 1}", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        LinearProgressIndicator(progress = { (step + 1) / (LAST_STEP + 1f) }, modifier = Modifier.fillMaxWidth())

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (step) {
                0 -> {
                    Text("¿Qué idioma querés aprender?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Tus chats se mostrarán traducidos a este idioma. Podés cambiarlo cuando quieras.")
                    for (row in Lang.learningTargets.chunked(2)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (l in row) FilterChip(
                                selected = s.target == l,
                                onClick = { vm.update { st -> st.copy(target = l, source = if (st.source == l) Lang.SPANISH else st.source) } },
                                label = { Text("${l.buttonCode} · ${l.spanishName}") },
                            )
                        }
                    }
                    SourcePicker(s) { f -> vm.update(f) }
                }
                1 -> {
                    Text("Descargá el modelo de traducción", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("La traducción se hace en tu teléfono. Se descarga una sola vez (unas decenas de MB por idioma, mejor con Wi‑Fi) " +
                        "y después funciona sin conexión.")
                    Text(needed.joinToString(" · ") { it.spanishName }, style = MaterialTheme.typography.titleMedium)
                    if (models.busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Descargando… (puede tardar un poco)")
                        }
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    models.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (ready) Text("✓ Modelo listo", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    else Button(onClick = { vm.download(needed) }, enabled = !models.busy) { Text("Descargar modelo") }
                }
                2 -> {
                    Text("Sobre el permiso de accesibilidad", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Para dibujar traducciones sobre WhatsApp y WeChat, Android exige activar un servicio de accesibilidad. Esto es lo que hace y lo que no:")
                    Text(
                        "✓ Lee solo el texto visible de los mensajes de WhatsApp o WeChat mientras tenés una conversación abierta.\n" +
                        "✓ Dibuja la traducción encima, sin cambiar nada en la app.\n" +
                        "✓ Todo se procesa en tu teléfono; nada se envía a Internet.\n\n" +
                        "✗ No guarda tus conversaciones ni los nombres o números.\n" +
                        "✗ No lee tu campo de escritura, contraseñas ni notificaciones.\n" +
                        "✗ No envía mensajes ni hace clics por vos.\n\n" +
                        "Podés desactivarlo cuando quieras en Ajustes › Accesibilidad.",
                    )
                }
                3 -> {
                    Text("Activá el servicio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("1. Tocá el botón para abrir Ajustes de accesibilidad.\n" +
                        "2. Entrá en «Apps instaladas» (o «Servicios descargados») y elegí «LinguaGloss Anywhere».\n" +
                        "3. Activá el interruptor y aceptá el aviso.")
                    Button(onClick = { openAccessibilitySettings(ctx) }) { Text("Abrir ajustes de accesibilidad") }
                    Text("¿El interruptor está gris o dice «Ajuste restringido»?", fontWeight = FontWeight.SemiBold)
                    Text("Android bloquea este permiso en apps instaladas desde un archivo APK. Para permitirlo:\n" +
                        "1. Tocá «Abrir información de la app».\n" +
                        "2. Tocá el menú ⋮ (arriba a la derecha).\n" +
                        "3. Elegí «Permitir ajustes restringidos» y confirmá con tu huella o PIN.\n" +
                        "4. Volvé a Accesibilidad y activá el servicio.\n\n" +
                        "Si no ves ⋮, primero intentá activar el servicio una vez: Android muestra el aviso y habilita la opción.")
                    OutlinedButton(onClick = { openAppInfo(ctx) }) { Text("Abrir información de la app") }
                }
                4 -> {
                    Text("Verificando el servicio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatusDot(service.connected)
                        Text(
                            when {
                                service.connected -> "Servicio conectado ✓"
                                service.enabledInSystem -> "Habilitado, esperando conexión…"
                                else -> "Todavía no está activado"
                            },
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (!service.connected) {
                        Text("Activalo en Ajustes y volvé a esta pantalla; se actualiza sola.")
                        Button(onClick = { openAccessibilitySettings(ctx) }) { Text("Abrir ajustes de accesibilidad") }
                    }
                }
                else -> {
                    Text("¡Todo listo!", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Abrí una conversación de WhatsApp o WeChat: aparecerán las traducciones y un botón flotante con el código del idioma " +
                        "(tocá para alternar traducido/original, mantené pulsado para el menú rápido —idioma, pinyin, español, modo diccionario, lector ampliado—, arrastrá para moverlo).")
                    Button(onClick = { openWhatsApp(ctx) }) { Text("Abrir WhatsApp") }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) TextButton(onClick = { step-- }) { Text("Atrás") } else Spacer(Modifier.size(1.dp))
            if (step < LAST_STEP) {
                val canNext = when (step) { 1 -> ready; 4 -> service.connected; else -> true }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (step == 1 || step == 4) TextButton(onClick = { step++ }) { Text("Omitir") }
                    Button(onClick = { step++ }, enabled = canNext) { Text("Siguiente") }
                }
            } else {
                Button(onClick = { vm.update { it.copy(onboardingDone = true) } }) { Text("Finalizar") }
            }
        }
    }
}
