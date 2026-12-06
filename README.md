# LinguaGloss Anywhere

App nativa de Android (Kotlin + Jetpack Compose) que convierte tus chats de **WhatsApp** en inmersión
lingüística: dibuja la **traducción encima de cada burbuja** (recibida o enviada) en el idioma que estás
aprendiendo. No modifica WhatsApp ni los mensajes reales; tus contactos siguen recibiendo lo que escribís en español.

> **Estado honesto:** la lógica pura (extracción, filtrado, caché, planificación del overlay, coordinación de
> traducciones) tiene tests que pasan. La integración real con WhatsApp **no está verificada en un dispositivo**:
> hay que probarla en tu Motorola Edge 50 (ver [Prueba de concepto](#prueba-de-concepto-en-tu-dispositivo)).
> No se afirma que funcione con WhatsApp hasta que lo compruebes.

## Qué hace

- `AccessibilityService` limitado a `com.whatsapp`: detecta la conversación abierta, extrae el texto visible y sus coordenadas.
- Overlay `TYPE_ACCESSIBILITY_OVERLAY` **no interactivo** (Canvas + `StaticLayout`) que cubre solo el texto original y dibuja la traducción:
  respeta alineación, modo claro/oscuro, RTL (árabe), CJK, y no tapa hora ni ticks.
- Traducción **local** con Google ML Kit (modelos descargados una vez; luego funciona sin conexión).
- Botón flotante independiente: toque = alternar traducido/original · pulsación larga = selector de idioma · arrastrar = mover.
- Modo **inmersivo** (por defecto) y **bilingüe** (original + traducción cuando hay espacio).
- Mensajes demasiado largos: versión recortada con «…» + botón `≡` que abre un panel con la traducción completa. Nunca se invade otra burbuja.
- Idiomas: polaco, búlgaro, ruso, alemán, holandés, francés, italiano, turco, chino simplificado, árabe, inglés, portugués (origen por defecto: español).
- Pantalla de **conversación simulada** con mensajes ficticios (incluye jerga cordobesa) para probar sin leer chats reales.

## Arquitectura

```
core/   Kotlin JVM puro (testeable sin Android): Box, MessageExtractor, TextClassifier, OverlayPlanner,
        TranslationCache (LRU), TranslationCoordinator, ScrollGate/StabilityDetector, PreservingTranslator
app/    Android: AccessibilityService, NodeFlattener, overlays (Canvas), ML Kit, DataStore, UI Compose, chat simulado
```

Flujo: evento de accesibilidad → debounce/throttle → `NodeFlattener` (árbol → lista plana, libera cada nodo) →
`MessageExtractor` (estructura/posición, **sin ids internos de WhatsApp**) → `TranslationCoordinator`
(caché + deduplicación + 2 tareas máx. + cancelación por generación) → `OverlayPlanner` → `OverlayCanvasView`.

Rendimiento y batería: sin escaneo continuo; con WhatsApp fuera de primer plano el servicio solo escucha cambios de ventana
(y solo mira el *nombre de paquete*); eventos de contenido/scroll se activan dinámicamente solo con WhatsApp abierto;
las traducciones se piden solo para mensajes visibles; el trabajo pesado corre en un hilo secundario.

## Compilar

Requisitos: JDK 17 y Android SDK (plataforma 36). Gradle wrapper incluido.

```bash
./gradlew :core:test :app:testDebugUnitTest   # tests
./gradlew :app:assembleDebug                  # APK en app/build/outputs/apk/debug/app-debug.apk
```

Sin Android SDK solo se puede probar el núcleo: `CORE_ONLY=1 ./gradlew :core:test`.

### Compilación en GitHub Actions (sin SDK local)

El workflow `.github/workflows/android.yml` ejecuta los tests, compila la APK y la deja:
- como **artefacto** `LinguaGlossAnywhere-debug-apk` de cada ejecución (pestaña *Actions*), y
- en el release **`latest-debug`** (pestaña *Releases*) para descargarla directo desde el teléfono.

La APK se firma con `app/debug.keystore` (clave de **depuración** versionada a propósito), así que las compilaciones sucesivas se pueden
instalar encima sin desinstalar. No es una clave para publicar.

## Instalación en el Motorola Edge 50 (Android 16)

Ver [`docs/INSTALACION.md`](docs/INSTALACION.md) (instalar APK, activar el servicio, «ajustes restringidos»).

## Prueba de concepto en tu dispositivo

1. Instalá la APK y completá el onboarding (idioma → descarga del modelo → activar accesibilidad).
2. **Sin WhatsApp:** Inicio › *Modo de prueba* ON › *Abrir conversación simulada*. Deberían aparecer traducciones sobre las burbujas, el botón flotante, y desaparecer al hacer scroll (reaparecen al detenerse). Probá *Grupo*, *Oscuro*, *+ 20* (scroll), y el teclado.
3. **Con WhatsApp:** abrí un chat. Revisá en Inicio › *Último análisis*:
   - `lista de mensajes: sí` y `mensajes detectados > 0` ⇒ WhatsApp expone el texto y se identifican las burbujas.
   - `0 nodos con texto` ⇒ esta versión de WhatsApp no expone el texto por accesibilidad (ver limitaciones).
   - Verificá alineación, que el scroll y los gestos no se bloqueen, y los colores de burbuja (claro/oscuro).
4. Si algo no cuadra, contame qué números muestra el diagnóstico (solo son contadores, nunca texto de mensajes).

## Tests

`core/src/test`: extracción y filtrado (individual, grupo, enviados/recibidos, nuevos mensajes, teclado abierto, árabe/chino, mensajes no expuestos),
caché LRU, planificación del overlay (mensajes largos, hora/ticks, bilingüe, RTL/CJK, nunca excede la burbuja), cambios de idioma,
desplazamiento rápido, funcionamiento sin modelo/offline, activación/desactivación (borrado de caché) y **guardas de privacidad**
(sin logs, sin analítica/servidores, permisos mínimos, el servicio nunca ejecuta acciones).

## Privacidad

Todo se procesa en el dispositivo; no hay servidores, cuentas, analítica ni logs de mensajes; la caché vive solo en RAM y se borra al
desactivar el servicio. Detalles y matices (p. ej. telemetría propia de ML Kit) en [`docs/LIMITACIONES.md`](docs/LIMITACIONES.md).
