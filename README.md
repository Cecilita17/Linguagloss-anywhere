# LinguaGloss Anywhere

App nativa de Android (Kotlin + Jetpack Compose) que convierte tus chats de **WhatsApp** y **WeChat** en inmersión
lingüística: dibuja la **traducción encima de cada burbuja** (recibida o enviada) en el idioma que estás
aprendiendo. No modifica WhatsApp ni los mensajes reales; tus contactos siguen recibiendo lo que escribís en español.

> **Estado honesto (v0.2.0):** la lógica pura (pinyin, maquetación, planificación de capas, detección de idioma, traducción por
> mensaje completo, extracción, caché, coordinación) tiene tests que pasan. La parte de Android (overlay, botón/menú, lector, muestreo de
> color, ML Kit) **solo se compila y se prueba en CI y con la conversación simulada**; la integración con **WhatsApp real no está verificada
> en un dispositivo por mí**. Tú la probaste en el Edge 50 con la v0.1 (el servicio funciona y superpone traducciones); lo nuevo de la v0.2
> sobre WhatsApp real (color de burbujas, citas/respuestas, lector, menú) hay que confirmarlo en tu teléfono.

> **Estado honesto (v0.3.0):** WeChat, la segmentación del chino por palabras, el diccionario y el modo diccionario
> tienen tests de lógica que pasan en CI y se probaron solo con la **conversación simulada** (estilo WhatsApp y estilo WeChat).
> **Nada de la v0.3 se ha probado en WhatsApp ni en WeChat reales**: hay que confirmarlo en tu teléfono (ver `docs/LIMITACIONES.md`).

## Novedades de la v0.4.0

- WhatsApp y WeChat comparten una capa Canvas que recoloca los bloques al recibir coordenadas verificadas.
- En **Motor de traducción**, ML Kit sigue siendo la opción predeterminada. Groq usa una clave personal cifrada y requiere consentimiento y activación por app.
- Groq agrupa los mensajes visibles, reutiliza traducciones desde RAM y tiene un límite mensual estimado, inicialmente de USD 1.
- El contexto de conversación está desactivado por defecto. El diagnóstico muestra reconstrucciones de la capa, aciertos en caché y solicitudes duplicadas evitadas.

Ver causas, límites y matriz de pruebas manuales en [Limitaciones](docs/LIMITACIONES.md).

## Novedades de la v0.3.0

- **WeChat** (`com.tencent.mm`) además de WhatsApp (`com.whatsapp`), con **adaptadores independientes** por app (`ChatAppAdapter`:
  `WhatsAppAdapter`, `WeChatAdapter`) que reutilizan el mismo motor de traducción, pinyin, diccionario y dibujo.
  WeChat: lado enviado/recibido por la posición de los **avatares**; se descartan nombres de remitente, citas de respuestas, horas centradas,
  avisos del sistema, botones (voz, emoji, +) y el campo de escritura. Pantallas que no son chats (Momentos, perfil, ajustes…) se ignoran.
- **Ajustes › Aplicaciones compatibles**: interruptores independientes para WhatsApp y WeChat.
- **Segmentación léxica real del chino** (`ChineseSegmenter`): algoritmo de jieba (grafo de palabras + ruta de máxima probabilidad con el
  diccionario de frecuencias de jieba, ~308 000 palabras, MIT), totalmente local. `我今天想去超市` → `我 / 今天 / 想 / 去 / 超市`.
  Complemento de **detección de frases** (`PhraseDetector`: 不好意思, 没关系, 什么时候…). Se usa en traducciones y en mensajes originales en chino.
- **Mensajes originales en chino**: se conservan los caracteres y se añade pinyin y traducción al español.
- **Palabras interactivas y modo diccionario**: alternable desde el botón flotante (mantener pulsado). Tocar cualquier carácter de una palabra
  selecciona la palabra completa (超 o 市 → 超市), la resalta y abre un **panel flotante** junto a ella: palabra, pinyin con tonos, significado
  en español (el del contexto primero), otros significados plegables y ✕. No abre pantallas ni sale de WhatsApp/WeChat.
- **Diccionario local chino-español** (`WordLookup`): glosario chino-español propio → **CC-CEDICT** (definiciones en inglés traducidas al
  español en el teléfono con ML Kit y guardadas en caché) → traducción ML Kit de la palabra como respaldo.
- **Formato interlineal por palabras** (`WordLayouter`): pinyin arriba, palabra en el centro, significado breve abajo; alineados por palabra
  también en los saltos de línea, sin espacios artificiales dentro de una palabra. Interruptores independientes: pinyin · traducción por palabra ·
  traducción completa de la oración.
- **Otros idiomas**: selección de palabras en polaco, búlgaro, ruso, alemán, francés, italiano, neerlandés, turco, árabe (RTL, palabras unidas) e inglés.
- **Último análisis** por app (incluye avatares detectados en WeChat); solo contadores, nunca texto.

### Evaluación de segmentadores

| Opción | Resultado |
|---|---|
| **jieba (algoritmo + diccionario MIT)** | **Elegido.** Local, preciso con palabras compuestas y contexto (ruta de máxima probabilidad); el diccionario comprimido ocupa ~1,5 MB. |
| ICU `BreakIterator` (Android) | Disponible sin coste, pero solo en la app (no en tests JVM) y sus reglas para chino son menos controlables; no permite añadir frases ni afinar partículas. |
| jieba-analysis (Java) / HanLP | Bibliotecas grandes (HanLP: decenas de MB de modelos) para un uso que el algoritmo propio cubre. |

### Diccionarios y licencias
- **CC-CEDICT** (MDBG) — CC BY-SA 4.0. Se descarga en CI con `tools/build_cedict.py` y se empaqueta en la APK (no se versiona en el repo).
- **Diccionario de frecuencias de jieba** — MIT (`tools/build_segdict.py` → `core/src/main/resources/zh/segdict.tsv.gz`).
- **Glosario chino-español** (`zh_es_core.tsv`) — escrito para este proyecto. No se encontró un diccionario chino-español abierto
  con licencia compatible y cobertura suficiente; por eso CC-CEDICT se traduce en el dispositivo y nunca se muestra el inglés como única opción
  sin avisarlo.
- **pinyin4j** — BSD.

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
        v0.3: ChatApps (adaptadores), WeChatExtractor, ChineseSegmenter + PhraseDetector + TextSegmenter (segmentación),
        WordPinyin (pinyin por palabra), ChineseDictionary/WordLookup (diccionario y traducción contextual),
        WordLayouter (interlineal por palabras + hit-test), TouchPolicy (regiones táctiles), AsyncMemo, PanelColors
app/    Android: AccessibilityService, NodeFlattener, overlays (Canvas), ML Kit (traducción + idioma), DataStore, UI Compose, chat simulado
```

Flujo: evento de accesibilidad → lectura agrupada con Choreographer → `NodeFlattener` → `MessageExtractor` (estructura/posición, **sin ids internos de WhatsApp**;
descarta citas duplicadas) → `TranslationCoordinator` (caché por mensaje+origen+destino, deduplicación, 2 tareas máx., cancelación por generación) →
`TranslationPipeline` (detecta idioma → traduce el mensaje entero con el `TranslationEngine` → capa en español) → `LayerBuilder` + `LayeredPlanner`
(qué capas caben) → `OverlayCanvasView`. El color de burbuja sale de `BubbleColorSampler` (ver Privacidad).

### Cambiar el motor de traducción
ML Kit (`LocalTranslationProvider`) traduce en el dispositivo con modelos descargados. Groq (`GroqTranslationProvider`)
recibe los lotes autorizados en la API oficial. Ambos motores entregan resultados al mismo sistema de pinyin, diccionario, lector y dibujo.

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
2. **Sin WhatsApp:** Inicio › *Modo de prueba* ON › *Abrir conversación simulada*. Deberían aparecer traducciones sobre las burbujas, el botón flotante, y actualizarse durante el scroll. La conversación incluye mensajes en inglés, mezclados, chino, una respuesta con cita y mensajes largos. Probá *Grupo*, *Oscuro*, *+ 20* (scroll), el teclado, la pulsación larga del botón y el lector `≡`.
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
(sin logs, sin analítica, conexión de traducción restringida a Groq, permisos mínimos, el servicio nunca ejecuta acciones, la captura de pantalla solo se usa para muestrear colores y nunca se guarda).

## Privacidad

ML Kit procesa el texto en el dispositivo. Groq procesa externamente el texto visible de las apps que autorices.
La clave personal está cifrada. La app no registra contenido ni incorpora analítica, y la caché vive en RAM por defecto, con almacenamiento cifrado local opcional. Para igualar el color de las burbujas se toma una captura puntual que se descarta al instante (ver `docs/LIMITACIONES.md`). Detalles y matices (p. ej. telemetría propia de ML Kit) en [`docs/LIMITACIONES.md`](docs/LIMITACIONES.md).
