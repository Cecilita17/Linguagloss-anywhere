package com.linguagloss.anywhere.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.linguagloss.anywhere.linguaApp
import com.linguagloss.anywhere.translation.GroqModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun TranslationEngineSettings() {
    val app = LocalContext.current.linguaApp
    val repository = app.groqSettings
    val options by repository.state.collectAsState()
    val usage by repository.usage.collectAsState()
    LaunchedEffect(repository) { withContext(Dispatchers.IO) { repository.refreshUsage() } }
    val metrics by com.linguagloss.anywhere.data.ServiceStatus.renderMetrics.collectAsState()
    val scope = rememberCoroutineScope()
    var consent by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var budget by remember(options.budgetMicros) { mutableStateOf((options.budgetMicros / 1_000_000.0).toString()) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun execute(task: suspend () -> String) {
        busy = true
        status = ""
        scope.launch {
            try {
                status = task()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = "No se pudo completar la operación."
            } finally {
                busy = false
            }
        }
    }

    SectionCard("Motor de traducción") {
        SwitchRow("Groq", if (options.enabled) "Traducción contextual con IA" else "Motor actual: ML Kit, local y sin conexión",
            options.enabled) { enabled ->
            if (enabled) consent = true else {
                key = ""
                repository.update { it.copy(enabled = false) }
            }
        }
        if (options.enabled) {
            SwitchRow("Groq en WhatsApp", "Procesa mensajes visibles de WhatsApp en Groq", options.whatsapp) { on ->
                repository.update { it.copy(whatsapp = on) }
            }
            SwitchRow("Groq en WeChat", "Procesa mensajes visibles de WeChat en Groq", options.wechat) { on ->
                repository.update { it.copy(wechat = on) }
            }
            OutlinedTextField(
                value = key, onValueChange = { key = it.take(512) },
                label = { Text(if (options.hasKey) "Reemplazar API Key guardada" else "API Key personal") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy,
            )
            OutlinedButton(enabled = !busy && key.isNotBlank(), onClick = {
                val entered = key.trim()
                key = ""
                execute {
                    withContext(Dispatchers.IO) { repository.saveKey(entered) }
                    "Clave guardada."
                }
            }) { Text("Guardar API Key") }
            OutlinedButton(enabled = !busy && options.hasKey, onClick = {
                execute {
                    if (app.groqProvider.verify(options.model)) "Conexión verificada. El modelo está disponible."
                    else "Verificá la clave, la conexión y el acceso al modelo."
                }
            }) { Text("Verificar conexión") }
            TextButton(enabled = !busy && options.hasKey, onClick = {
                execute {
                    withContext(Dispatchers.IO) { repository.deleteKey() }
                    "Clave eliminada."
                }
            }) { Text("Eliminar API Key") }
            if (status.isNotEmpty()) Text(status)

            Box {
                OutlinedButton(onClick = { models = true }) { Text("Modelo · ${options.model.id}") }
                DropdownMenu(expanded = models, onDismissRequest = { models = false }) {
                    GroqModel.entries.forEach { model ->
                        DropdownMenuItem(text = { Text(model.id) }, onClick = {
                            repository.update { it.copy(model = model) }
                            models = false
                        })
                    }
                }
            }
            SwitchRow("Contexto breve", "Envía hasta dos mensajes visibles cercanos por traducción", options.context) { on ->
                repository.update { it.copy(context = on) }
            }
            SwitchRow("Respaldo con ML Kit", "Usa los modelos locales si Groq no puede traducir", options.fallback) { on ->
                repository.update { it.copy(fallback = on) }
            }

            Text("Consumo de traducción · ${usage.today} solicitudes hoy · ${usage.month} este mes")
            Text("Tokens del mes · ${usage.input} de entrada · ${usage.output} de salida")
            Text("Costo mensual estimado · USD " + String.format(Locale.US, "%.4f", usage.costMicros / 1_000_000.0))
            Text("Aciertos en caché de Groq durante esta sesión · ${metrics.groqHits}")
            Text("Solicitudes duplicadas evitadas · ${metrics.duplicates}")
            val micros = budget.replace(',', '.').toBigDecimalOrNull()?.takeIf {
                it.signum() >= 0 && it <= java.math.BigDecimal.valueOf(100_000)
            }?.movePointRight(6)?.toLong()
            OutlinedTextField(value = budget, onValueChange = { budget = it.take(16) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                label = { Text("Límite mensual en USD") })
            OutlinedButton(enabled = micros != null, onClick = {
                micros?.let { value -> repository.update { it.copy(budgetMicros = value) } }
            }) { Text("Guardar límite") }
            Text("El límite local usa precios estimados y no sustituye los controles de facturación de Groq.")
        }
    }

    if (consent) AlertDialog(
        onDismissRequest = { consent = false },
        title = { Text("¿Activar Groq?") },
        text = { Text("Groq procesará el texto visible de los mensajes de las apps que habilites para este motor. " +
            "El texto se envía a un servicio externo usando tu clave personal. Podés desactivar esta opción en cualquier momento.") },
        confirmButton = {
            TextButton(onClick = {
                repository.update { it.copy(enabled = true) }
                consent = false
            }) { Text("Acepto el procesamiento externo") }
        },
        dismissButton = { TextButton(onClick = { consent = false }) { Text("Cancelar") } },
    )
}
