# Limitaciones conocidas

## Qué se probó y qué no (v0.3.0)
- **Probado automáticamente (CI, simulado):** tests de lógica de la extracción de WeChat sobre árboles de accesibilidad **construidos a mano**
  (avatares, nombres, citas, horas, modo voz, Momentos), compatibilidad de WhatsApp a través de su adaptador, segmentación con el diccionario
  real (我今天想去超市, 朋友, 觉得, 喜欢, 已经, 怎么样, 为什么, 没关系, 不好意思), selección de cualquier carácter de una palabra, pinyin por
  palabra en contexto, consulta del diccionario (con un extracto de CC-CEDICT en local y el CC-CEDICT completo en CI), mensajes de varias
  líneas, regiones táctiles durante el desplazamiento, colores claro/oscuro de los paneles y tiempos de segmentación sin conexión.
- **Probado con la conversación simulada:** solo compilación en CI; la conversación simulada (estilo WhatsApp y estilo WeChat) está lista para
  que la pruebes en el teléfono. **Yo no ejecuté la app en un dispositivo ni en un emulador.**
- **NO probado en WhatsApp real ni en WeChat real:** nada de la v0.3. La estructura de WeChat se dedujo de su interfaz pública, no de un volcado
  real de su árbol de accesibilidad; si WeChat no expone el texto de las burbujas, sus mensajes quedarán sin traducir (*Último análisis* lo mostrará).

## WeChat (sin verificar en dispositivo)
- WeChat ofusca sus identificadores y cambia su interfaz: la detección se basa en la barra inferior (campo de texto o «按住 说话»), la lista
  desplazable y los **avatares**. Si los avatares no son accesibles, el lado se deduce por márgenes (menos fiable).
- Algunas versiones de WeChat dibujan los mensajes en vistas propias sin texto accesible: en ese caso no hay nada que traducir.
- Nombres de grupo, citas («引用») y horas se descartan por posición: es heurístico; fallar significa dejar el original.
- Mensajes de voz, imágenes, stickers, transferencias, mini programas y artículos compartidos no se traducen.

## Segmentación y diccionario
- La segmentación (jieba) es estadística: puede equivocarse con nombres propios, jerga de internet y palabras muy nuevas.
- CC-CEDICT está en inglés: sus definiciones se traducen al español con ML Kit en el teléfono (necesita el modelo de español). La traducción de
  definiciones sueltas puede ser literal o imprecisa. Si falta el modelo, el panel lo avisa y muestra la definición original marcada como inglés.
- El significado «según el contexto» se elige por la lectura de la palabra en la frase y por coincidencia con la traducción de la frase: es heurístico.
- La glosa por palabra (fila inferior) aparece unos instantes después que la traducción, a medida que se calcula; ocupa espacio y se quita primero si no cabe.
- La carga de los diccionarios chinos (~2 s en un teléfono medio, estimado) ocurre en segundo plano la primera vez que hace falta.

## Modo diccionario
- Usa regiones táctiles de ventana (Android 14+). Un toque que **empieza sobre una palabra traducida** lo recibe LinguaGloss, así que un
  desplazamiento que empiece justo sobre una palabra no mueve la conversación: empezalo fuera de las palabras o volvé al modo normal.
  Mientras la conversación se desplaza no hay regiones táctiles.
- No se usan clics automáticos, gestos simulados ni otras formas de eludir restricciones del sistema.
- En Android 13 o anterior el modo diccionario funciona dentro del lector ampliado `≡`.

## Qué se probó y qué no (v0.2.0)
- **Probado automáticamente (CI):** toda la lógica de `core` (≈100 tests) y la compilación de la app.
- **Probado a mano por el usuario (v0.1):** el servicio funciona y superpone traducciones en WhatsApp real (Motorola Edge 50, Android 16).
- **NO verificado en WhatsApp real:** lo nuevo de la v0.2 (muestreo de color de burbujas, pinyin sobre mensajes reales, citas/respuestas, lector, menú, detección).
  Solo hay pruebas con la **conversación simulada** y con tests de lógica. No se afirma que funcione en WhatsApp real hasta que lo confirmes en tu teléfono.

## Pinyin
- Es local (pinyin4j + reglas propias). La lectura de polifónicos se resuelve con un diccionario de frases y reglas (了, 的, 得, 地, 只, 不/一…), **no con un modelo de IA**:
  puede fallar en palabras raras, nombres propios y chino coloquial. Sin conversión de números a lectura ni de caracteres tradicionales/rarísimos (se dejan sin pinyin).
- Solo chino simplificado tiene pronunciación en esta versión; otros idiomas no muestran esa capa (las opciones con pronunciación aparecen desactivadas).
- El pinyin reduce el espacio útil: si no cabe en la burbuja se quita antes que la traducción (y queda completo en el lector `≡`).

## Detección de idioma
- ML Kit Language Identification es local pero **se equivoca con mensajes muy cortos** («ok», «jaja», nombres) o mezclados: en esos casos se usa el idioma de respaldo.
  Mensajes en idiomas sin modelo disponible se dejan sin traducir. Nombres propios, emojis y enlaces se conservan.
- Para traducir un idioma detectado hace falta su modelo (descargable desde Inicio); mientras tanto el botón muestra «!» y el mensaje queda en su original.

## Integración con WhatsApp (sin verificar en dispositivo)
- **No se garantiza que WhatsApp exponga el texto.** WhatsApp cambia su UI con frecuencia. La app no usa ids internos: busca la lista desplazable,
  el campo de escritura inferior y nodos de texto por posición. Si una versión no expone ciertos mensajes, esos quedan en su estado original (nunca se inventa texto).
  La pantalla *Último análisis* muestra contadores para comprobarlo.
- **Lado enviado/recibido** se deduce por los márgenes de la burbuja. Los avisos centrados (fechas, cifrado) no se traducen.
- **Nombres de remitente en grupos** se descartan por adyacencia (texto de una línea pegado al mensaje de abajo). Es heurístico: una cita o un nombre
  podrían quedar sin traducir o, raramente, un mensaje corto muy pegado a otro podría omitirse. Fallar siempre significa «dejar el original».
- Mensajes con texto + vista previa de enlace, encuestas, stickers, imágenes con texto, mensajes de voz, mensajes eliminados: no se traducen.

## Overlay
- **Color de burbuja muestreado.** Con Android 11+ el servicio toma una captura puntual (con las traducciones ocultas) y lee unos píxeles junto a cada mensaje para
  rellenar con el color real de la burbuja; si falla (Android 10, captura bloqueada, colores incoherentes) usa los colores estándar de WhatsApp (*Tema de respaldo* en Inicio).
  Con fondos degradados o temas muy personalizados puede notarse un parche. Hay un parpadeo breve la primera vez que se abre cada conversación.
- **No se puede cambiar la altura de las burbujas.** Las capas se ajustan al rectángulo del texto original: se reduce la letra hasta el 75 %, luego se quita el español,
  luego el pinyin, y por último se recorta con «…». El contenido completo está en el lector `≡`. No se garantiza que en WhatsApp real quepan todas las capas en mensajes cortos.
- Respuestas con cita: el bloque citado se deja en su original (no se traduce dos veces); la detección de ese bloque es heurística (posición/estructura).
- **Durante el scroll el overlay desaparece** y reaparece ~150–300 ms después de que se detenga (por diseño: evita traducciones desalineadas). No hay seguimiento cuadro a cuadro.
- Nuevos mensajes: puede verse el original ~150 ms antes de que aparezca la traducción.
- El botón flotante y el panel `≡` son ventanas pequeñas interactivas; el resto del overlay deja pasar todos los toques.
- Con el teclado abierto las posiciones se recalculan tras el cambio de tamaño; puede haber un parpadeo breve.

## Traducción (ML Kit)
- Calidad de traducción automática en el dispositivo: menor que servicios en la nube. Localismos argentinos/cordobeses («fiera», «chango», «ni en pedo») pueden traducirse literalmente.
  El texto original nunca se modifica.
- ML Kit **no informa el porcentaje de descarga**: la app muestra progreso indeterminado.
- Se traduce el mensaje **completo** (líneas separadas solo cuando son frases independientes). Calidad = ML Kit; no se usan motores externos ni de pago (la interfaz `TranslationEngine` permite añadir uno más adelante).
- Los pares pasan por inglés como idioma pivote. Los modelos pesan decenas de MB cada uno.
- Los saltos de línea y los emojis iniciales/finales se restauran si el motor los pierde, pero no se garantiza en todos los casos.

## Privacidad: matices
- Los mensajes **no salen del teléfono** y la app no tiene logs, analítica ni servidores propios (hay tests que lo comprueban en el código).
- Permiso `INTERNET`: solo para descargar modelos. El SDK de ML Kit/Google Play Services puede enviar a Google métricas técnicas propias del SDK
  (no el texto traducido, según su documentación); eso no está bajo control de esta app.
- **Captura de pantalla (`canTakeScreenshot`).** Se usa **solo** para leer el color de fondo de las burbujas (unos píxeles). La captura se copia, se muestrea y se libera de inmediato: no se guarda en disco,
  no se muestra, no se envía ni se reutiliza. Hay un test que impide guardarla o usarla desde otro archivo. Si prefieres no concederlo, desactiva y reactiva el servicio tras quitar la capacidad (no hay interruptor en la app).
- El servicio no declara `packageNames` para poder detectar cuándo salís de WhatsApp. Fuera de WhatsApp solo recibe eventos de cambio de ventana y
  lee el **nombre de paquete** de la ventana activa; nunca su contenido.
- La caché de traducciones está solo en RAM (máx. 600 entradas) y se borra al desactivar el servicio. Los ajustes (idioma, tamaño, posición del botón) se guardan en DataStore; ningún texto de conversaciones.
- El panel `≡` muestra en pantalla traducciones de mensajes visibles; no se almacenan.

## Plataforma
- Pensado para Android 16 (API 36) en Motorola Edge 50 y compatible con Android 10+ (API 29), pero **solo se compiló en CI, no se probó en dispositivos**.
- Android 13+ restringe los servicios de accesibilidad de APK sideloaded (ver `INSTALACION.md`). Android 16 con *Protección avanzada* puede impedirlo.
- **Menú rápido / lector:** ventanas interactivas propias; un toque fuera las cierra y no llega a WhatsApp. *Desactivar traducción* apaga el servicio lógico: se reactiva desde la app.
- Los servicios de accesibilidad pueden no ser aceptados por Google Play; el proyecto está pensado para instalación directa de la APK.
- Las pruebas instrumentadas (en dispositivo) no están incluidas; las de `core` cubren la lógica sin Android, y la conversación simulada sirve para pruebas manuales.
