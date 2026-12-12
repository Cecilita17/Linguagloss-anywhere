package com.linguagloss.anywhere.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import android.widget.Toast
import com.linguagloss.anywhere.data.ServiceStatus

@Composable
fun PrivacyScreen(vm: MainViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TextButton(onClick = onBack) { Text("‹ Volver") }
        Text("Privacidad", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        SectionCard("Qué hace el permiso de accesibilidad") {
            Text("Android permite a este servicio ver lo que hay en pantalla. LinguaGloss lo usa únicamente cuando WhatsApp o WeChat " +
                "(las que actives en Ajustes) está abierto en una conversación, para leer los textos visibles de los mensajes y dibujar su traducción encima.")
        }
        SectionCard("Lo que NO hace") {
            Text(
                "• No envía mensajes, no escribe, no toca ni hace clics por ti.\n" +
                "• No modifica WhatsApp ni WeChat ni sus archivos: solo dibuja encima.\n" +
                "• No lee tu campo de escritura, contraseñas, notificaciones ni otras apps.\n" +
                "• No almacena nombres de contactos ni números telefónicos como metadatos.\n" +
                "• No escribe los mensajes en ningún registro (log).\n" +
                "• No usa analítica, cuentas, servidores propios ni procesamiento externo con ML Kit.",
            )
        }
        SectionCard("Dónde se procesa") {
            Text("ML Kit procesa los mensajes en tu teléfono y es el motor predeterminado. " +
                "Al autorizar Groq para una app, se envía el texto visible a ese servicio externo. El contexto adicional es opcional. " +
                "La clave personal se cifra con Android Keystore. El consumo se guarda como cifras. Las traducciones quedan en RAM por defecto. Si autorizás guardarlas, la caché local se cifra y se excluye de las copias de seguridad.")
        }
        SectionCard("Captura de pantalla puntual (solo colores)") {
            Text("Para que la traducción tenga el mismo color que cada burbuja, el servicio toma una captura momentánea con " +
                "la capa aún vacía y lee unos pocos píxeles junto a cada mensaje. La captura se descarta al instante: " +
                "no se guarda, no se muestra y no sale del teléfono. Si tu Android no lo permite, se usan colores estándar de la app.")
        }
        SectionCard("Modo diccionario") {
            Text("Al tocar una palabra, su significado se busca en diccionarios guardados dentro de la app y, si no está, " +
                "con el traductor local de ML Kit. Podés conservar las definiciones en la caché cifrada opcional. En modo diccionario la capa " +
                "solo recibe toques sobre las palabras traducidas; no hace clics ni gestos en WhatsApp o WeChat.")
        }
        SectionCard("Diccionarios y licencias") {
            Text("• CC-CEDICT (MDBG), licencia Creative Commons Atribución-CompartirIgual 4.0: definiciones chino-inglés, " +
                "traducidas al español en el teléfono.\n" +
                "• Diccionario de frecuencias de jieba (licencia MIT): segmentación de palabras en chino.\n" +
                "• pinyin4j (licencia BSD): lecturas de caracteres.\n" +
                "• Glosario chino-español básico escrito para LinguaGloss.")
        }
        SectionCard("Controles") {
            Button(onClick = { openAccessibilitySettings(ctx) }, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir ajustes de accesibilidad (activar / desactivar)")
            }
            OutlinedButton(
                onClick = { ServiceStatus.clearCaches(); Toast.makeText(ctx, "Caché de traducciones borrada", Toast.LENGTH_SHORT).show() },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Borrar caché en memoria") }
            OutlinedButton(onClick = { vm.deleteAllModels() }, modifier = Modifier.fillMaxWidth()) {
                Text("Eliminar modelos descargados")
            }
        }
    }
}
