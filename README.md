# LinguaGloss Anywhere

App nativa de Android (Kotlin + Jetpack Compose) que convierte tus chats de **WhatsApp** en inmersión
lingüística: dibuja la **traducción encima de cada burbuja** (recibida o enviada) en el idioma que estás
aprendiendo. No modifica WhatsApp ni los mensajes reales; tus contactos siguen recibiendo lo que escribís en español.

> **Estado honesto (v0.2.0):** la lógica pura (pinyin, maquetación, planificación de capas, detección de idioma, traducción por
> mensaje completo, extracción, caché, coordinación) tiene tests que pasan. La parte de Android (overlay, botón/menú, lector, muestreo de
> color, ML Kit) **solo se compila y se prueba en CI y con la conversación simulada**; la integración con **WhatsApp real no está verificada
> en un dispositivo por mí**. Tú la probaste en el Edge 50 con la v0.1 (el servicio funciona y superpone traducciones); lo nuevo de la v0.2
> sobre WhatsApp real (color de burbujas, citas/respuestas, lector, menú) hay que confirmarlo en tu teléfono.

## Novedades de la v0.2.0

- **Pinyin** para chino (local, sin red): lectura por contexto de polifónicos (了/的/得/地/只, 不/一…), con tonos; activable; por defecto ON en chino.
- **Interlineal**: 4 combinaciones — solo idioma de aprendizaje · pronunciación + aprendizaje · aprendizaje + español · pronunciación + aprendizaje + español.
  En chino: pinyin arriba, caracteres en el centro, español abajo (si el original ya era español, esa capa es el original).
- **Lector ampliado** (botón `≡` o menú): todos los mensajes visibles completos con las tres capas, sin perder el desplazamiento al actualizarse.
- **Detección automática de idioma por mensaje** (ML Kit Language Identification, local) + idioma de respaldo; los mensajes muy cortos/ambiguos usan el respaldo.
- **Traducción del mensaje completo** (no por fragmentos), con conservación de emojis, saltos de línea y nombres; arquitectura de **motor intercambiable**.
- **Modo oscuro** de la interfaz corregido (colores semánticos de Material 3, raíz `Surface`).
- **Integración visual**: el overlay toma el color real de cada burbuja (enviada/recibida, claro/oscuro), respeta hora y ticks, y trata citas/respuestas sin duplicar.
- **Menú rápido** en pulsación larga del botón flotante: idioma, pinyin, español, ver original, lector ampliado, desactivar.

## Arquitectura

```
core/   Kotlin JVM puro (testeable sin Android): Pinyin* (pinyin4j + reglas), RubyLayouter, LayeredPlanner/LayerBuilder,
        DetectionPolicy, TranslationPipeline/Coordinator/Cache, MessagePrep, MessageExtractor, BubbleColors, Stability…
app/    Android: AccessibilityService, NodeFlattener, overlays (Canvas), ML Kit (traducción + idioma), DataStore, UI Compose, chat simulado
```

Flujo: evento de accesibilidad → debounce/throttle → `NodeFlattener` → `MessageExtractor` (estructura/posición, **sin ids internos de WhatsApp**;
descarta citas duplicadas) → `TranslationCoordinator` (caché por mensaje+origen+destino, deduplicación, 2 tareas máx., cancelación por generación) →
`TranslationPipeline` (detecta idioma → traduce el mensaje entero con el `TranslationEngine` → capa en español) → `LayerBuilder` + `LayeredPlanner`
(qué capas caben) → `OverlayCanvasView`. El color de burbuja sale de `BubbleColorSampler` (ver Privacidad).

### Cambiar el motor de traducción
`TranslationEngine` (en `core`) = `translate(text, source, target)` + `missingModels(source, target)` + `id`. ML Kit (`MlKitTranslator`) es el único
motor incluido (local, gratis). Para probar otro, implementa la interfaz y construye tu motor en `WhatsAppAccessibilityService.onServiceConnected`
en lugar de `MlKitTranslator`; detección, caché, capas y overlay no cambian. **No hay ningún motor externo ni de pago en esta versión.**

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
2. **Sin WhatsApp:** Inicio › *Modo de prueba* ON › *Abrir conversación simulada*. Deberían aparecer traducciones sobre las burbujas, el botón flotante, y desaparecer al hacer scroll (reaparecen al detenerse). La conversación incluye mensajes en inglés, mezclados, chino, una respuesta con cita y mensajes largos. Probá *Grupo*, *Oscuro*, *+ 20* (scroll), el teclado, la pulsación larga del botón y el lector `≡`.
3. **Con WhatsApp:** abrí un chat. Revisá en Inicio › *Último análisis*:
   - `lista de mensajes: sí` y `mensajes detectados > 0` ⇒ WhatsApp expone el texto y se identifican las burbujas.
   - `0 nodos con texto` ⇒ esta versión de WhatsApp no expone el texto por accesibilidad (ver limitaciones).
   - Verificá alineación, que el scroll y los gestos no se bloqueen, y los colores de burbuja (claro/oscuro).
4. Si algo no cuadra, contame qué números muestra el diagnóstico (solo son contadores, nunca texto de mensajes).

## Tests

`core/src/test` (≈100 tests): pinyin y polifónicos, maquetación ruby, planificación por capas (incl. desbordamiento), detección multilingüe,
pipeline de traducción, modo oscuro (guardas sobre la UI), color de burbujas, extracción y filtrado (individual, grupo, enviados/recibidos, nuevos mensajes, teclado abierto, árabe/chino, mensajes no expuestos),
caché LRU, hora/ticks, RTL/CJK, citas/respuestas, cambios de idioma,
desplazamiento rápido, funcionamiento sin modelo/offline, activación/desactivación (borrado de caché) y **guardas de privacidad**
(sin logs, sin analítica/servidores, permisos mínimos, el servicio nunca ejecuta acciones, la captura de pantalla solo se usa para muestrear colores y nunca se guarda).

## Privacidad

Todo se procesa en el dispositivo; no hay servidores, cuentas, Supabase, analítica ni logs de mensajes; la caché vive solo en RAM y se borra al
desactivar el servicio. Para igualar el color de las burbujas se toma una captura puntual que se descarta al instante (ver `docs/LIMITACIONES.md`). Detalles y matices (p. ej. telemetría propia de ML Kit) en [`docs/LIMITACIONES.md`](docs/LIMITACIONES.md).
