package com.linguagloss.anywhere.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.linguagloss.anywhere.core.Lang
import com.linguagloss.anywhere.core.ModelMissingException
import com.linguagloss.anywhere.core.SourceSpec
import com.linguagloss.anywhere.core.TranslationPipeline
import com.linguagloss.anywhere.data.ServiceStatus
import com.linguagloss.anywhere.linguaApp
import com.linguagloss.anywhere.translation.GroqMessage
import com.linguagloss.anywhere.translation.GroqModel
import com.linguagloss.anywhere.translation.LocalTranslationProvider
import com.linguagloss.anywhere.translation.MlKitLanguageDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
internal fun TranslationTestSettings(initial: Lang) {
    val app = LocalContext.current.linguaApp
    val options by app.groqSettings.state.collectAsState()
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var target by remember(initial) { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(emptyList<Pair<String, String>>()) }

    SectionCard("Probar traducción") {
        OutlinedTextField(text, {
            text = it
            results = emptyList()
        }, modifier = Modifier.fillMaxWidth(), label = { Text("Frase de prueba") }, enabled = !busy)
        LanguageDropdown("Idioma de destino", target, Lang.learningTargets, onSelected = {
            if (!busy) { target = it; results = emptyList() }
        })
        Text("La comparación con Groq envía solo el texto ingresado, usa tu límite mensual y muestra cada error sin respaldo.")
        if (!options.enabled) Text("Autorizá Groq en Motor de traducción para comparar los modelos.")
        val valid = text.isNotBlank() && text.length <= 8000
        if (text.length > 8000) Text("La prueba admite hasta 8.000 caracteres.")
        OutlinedButton(enabled = !busy && valid, onClick = {
            val input = text
            val destination = target
            val config = options
            val source = SourceSpec(true, Lang.SPANISH)
            results = emptyList()
            busy = true
            scope.launch {
                try {
                    val local = LocalTranslationProvider(app.modelManager)
                    val detector = MlKitLanguageDetector()
                    val start = System.nanoTime()
                    val localText = try {
                        TranslationPipeline(local, detector).translate(input, source, destination, false, null).target
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ModelMissingException) {
                        "Faltan modelos locales: " + e.languages.joinToString { it.spanishName }
                    } catch (_: Exception) {
                        "ML Kit no pudo traducir esta frase."
                    } finally {
                        detector.close()
                        local.close()
                    }
                    results = listOf("ML Kit" to "$localText\n${(System.nanoTime() - start) / 1_000_000} ms · Traducción local")
                    if (config.enabled) for (model in GroqModel.entries) {
                        val batch = app.groqProvider.translate(listOf(GroqMessage(input, emptyList())),
                            source, destination, config.copy(model = model), null)
                        val r = batch.report
                        val output = batch.translations[0]?.target ?: (r.error?.label ?: "Error de traducción")
                        val http = r.http?.let { " · HTTP $it" }.orEmpty()
                        val cost = String.format(Locale.US, "%.6f", r.costMicros / 1_000_000.0)
                        results = results + (model.id to "$output\n${r.elapsedMs} ms$http · ${r.input} entrada / ${r.output} salida · USD $cost")
                    }
                } finally {
                    busy = false
                }
            }
        }) { Text(if (busy) "Traduciendo…" else if (options.enabled) "Comparar los tres motores" else "Probar ML Kit") }
        for ((model, detail) in results) {
            Text(model, style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
            Text(detail)
        }
        OutlinedButton(onClick = { ServiceStatus.clearCaches() }) { Text("Limpiar caché de traducciones") }
    }
}
