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
- Con ML Kit los mensajes **se procesan en el teléfono** y la app no tiene logs, analítica ni servidores propios (hay tests que lo comprueban en el código).
- Permiso `INTERNET`: descargas de modelos y traducción externa si se autoriza Groq. El SDK de ML Kit/Google Play Services puede enviar a Google métricas técnicas propias del SDK
  (no el texto traducido, según su documentación); eso no está bajo control de esta app.
- **Captura de pantalla (`canTakeScreenshot`).** Se usa **solo** para leer el color de fondo de las burbujas (unos píxeles). La captura se copia, se muestrea y se libera de inmediato: no se guarda en disco,
  no se muestra, no se envía ni se reutiliza. Hay un test que impide guardarla o usarla desde otro archivo. Si prefieres no concederlo, desactiva y reactiva el servicio tras quitar la capacidad (no hay interruptor en la app).
- El servicio no declara `packageNames` para poder detectar cuándo salís de WhatsApp. Fuera de WhatsApp solo recibe eventos de cambio de ventana y
  lee el **nombre de paquete** de la ventana activa; nunca su contenido.
- La caché de traducciones usa RAM por defecto. La conservación cifrada opcional se describe en la sección 0.5.0. Los ajustes (idioma, tamaño, posición del botón) se guardan en DataStore; ningún texto de conversaciones.
- El panel `≡` muestra en pantalla traducciones de mensajes visibles; no se almacenan.

## Plataforma
- Pensado para Android 16 (API 36) en Motorola Edge 50 y compatible con Android 10+ (API 29), pero **solo se compiló en CI, no se probó en dispositivos**.
- Android 13+ restringe los servicios de accesibilidad de APK sideloaded (ver `INSTALACION.md`). Android 16 con *Protección avanzada* puede impedirlo.
- **Menú rápido / lector:** ventanas interactivas propias; un toque fuera las cierra y no llega a WhatsApp. *Desactivar traducción* apaga el servicio lógico: se reactiva desde la app.
- Los servicios de accesibilidad pueden no ser aceptados por Google Play; el proyecto está pensado para instalación directa de la APK.
- Las pruebas instrumentadas (en dispositivo) no están incluidas; las de `core` cubren la lógica sin Android, y la conversación simulada sirve para pruebas manuales.

## Desplazamiento, teclado y Groq (0.4)

El servicio anterior vaciaba el Canvas al recibir scroll y esperaba a que cesaran los
eventos. Combinaba esperas de 100–200 ms, comprobaciones de estabilidad y un borrado
adicional para muestrear colores. Al abrir el teclado, la raíz activa también podía
corresponder a la ventana del IME.

Ahora se agrupan las lecturas con Choreographer, se verifica el paquete de la ventana
y se recorta el área bajo el teclado. Cada lectura recoloca los bloques compatibles
con las coordenadas verificadas. Los bloques que ya no se pueden ubicar salen de la
capa. La nueva lista se aplica en el Canvas existente en una única actualización.
El diagnóstico muestra cuántos Canvas se crearon, cuántas maquetaciones se calcularon
y cuántas veces el conjunto dibujado se reemplazó sin conservar bloques.

Groq usa lotes de hasta ocho mensajes, con un máximo de 1.000 caracteres de origen por
lote, concurrencia de uno y validación de esquema e identificadores. La caché incluye
el modo de idioma de origen, destino, modelo, texto y contexto seleccionado. El
contexto está apagado por defecto y, cuando se activa, conserva hasta dos mensajes
vecinos visibles por texto. Las traducciones y las ayudas lingüísticas usan cachés
LRU en RAM. Las definiciones se consultan localmente, incluso con Groq seleccionado.

Los modelos GPT OSS 20B y 120B admiten salidas estructuradas. Los precios se estiman
con tarifas publicadas por millón de tokens (20B USD 0,17/0,36 y 120B USD 0,33/0,71
para entrada/salida). Se reserva una estimación antes de enviar el lote y se concilia
con los tokens que devuelve Groq. Un fallo ambiguo de red puede conservar la reserva.
El límite mensual local empieza en USD 1 y es independiente de la facturación de
Groq. La verificación de conexión consulta el catálogo de modelos y no traduce texto.

El servicio depende de la geometría que exponen WhatsApp, WeChat y Android. Si la
geometría no puede verificarse o una burbuja cambia de tamaño, puede haber un intervalo
breve antes de que se vuelva a dibujar. La detección de cambios de conversación sin
identificadores estables es heurística. Los filtros de texto omiten patrones
reconocibles de datos sensibles, pero no pueden identificar todos los datos personales
que aparezcan en el cuerpo del mensaje.

Para validar en un teléfono, habilitar ambos adaptadores y recorrer el mismo tramo
varias veces a velocidad lenta y rápida, abrir y cerrar el teclado, recibir un mensaje
y cambiar de conversación. Revisar el pinyin, tocar palabras completas y comprobar los
contadores. Con Groq consentido por separado en cada app, repetir con texto multilingüe,
sin red, con una clave inválida y con un límite de USD 0, activando y desactivando el
respaldo. Al volver a mensajes en caché, deben aumentar los aciertos sin aumentar las
solicitudes. Las pruebas de CI y el chat simulado no verifican el comportamiento en
dispositivos físicos ni miden calidad o latencia de Groq.

## Auditoría de Groq y comparación de motores (0.4.1)

### Evidencia de la versión 0.4.0

- El indicador naranja `ZH!` procedía de `MODEL_MISSING`. Solo se asignaba
  cuando Groq no estaba activo para la app en primer plano y faltaba un modelo
  local requerido o quedaba un aviso de ML Kit en memoria. Groq requería
  habilitación general y autorización independiente por app. La prueba de
  conexión consultaba el catálogo, aunque no realizaba una traducción.
- Con Groq activo y respaldo habilitado, el servicio podía elegir una entrada
  previa de ML Kit antes de que Groq respondiera. El motor local y el remoto
  ya tenían cachés distintas. La mezcla ocurría al elegir qué resultado dibujar,
  y el resultado mostrado no registraba procedencia.
- El filtro remoto excluía los mensajes de más de 700 caracteres. Las respuestas
  con `finish_reason: length`, errores HTTP y errores de JSON podían acabar
  como un lote vacío seguido de respaldo local. Un solo ID inválido podía
  invalidar todo el lote. El parser leía `message.content`; no hay evidencia
  en el código de que leyera el campo separado de razonamiento. La reserva
  conservadora podía bloquear una solicitud sin explicar el motivo.
- La documentación pública de [modelos](https://console.groq.com/docs/models),
  [salidas estructuradas](https://console.groq.com/docs/structured-outputs) y
  [razonamiento](https://console.groq.com/docs/reasoning) lista
  `openai/gpt-oss-20b` y `openai/gpt-oss-120b`, JSON de esquema estricto y
  `include_reasoning: false`. El razonamiento sigue consumiendo tokens de salida
  y omitirlo del JSON no elimina ese consumo.

### Comprobación con una clave personal

En **Probar traducción**, introducir una frase ficticia, seleccionar chino y
comparar ML Kit con ambos modelos. Cada resultado muestra el motor solicitado,
latencia, tokens y error si corresponde. La prueba Groq consume presupuesto
y envía únicamente el texto manual. El menú del botón flotante abre el
diagnóstico de la sesión y el lector muestra el modelo por mensaje.

La nueva versión distingue clave, autorización, presupuesto, red, HTTP,
respuesta incompleta y JSON inesperado. El respaldo se muestra únicamente
para un mensaje elegible que haya fallado o un mensaje excluido por privacidad.
El modelo, modo de origen, destino, contexto y versión del prompt identifican
la caché remota. El botón de reintento invalida entradas para los textos visibles.
La limpieza de caché conserva preferencias, clave y modelos descargados.

Las pruebas con respuestas simuladas verifican el protocolo y la selección
del motor. Confirmar con la API requiere una clave real y confirmar el
resultado de esa solicitud. Los datos de la sesión 0.4.0 no permiten atribuir
la calidad observada a un proveedor específico. La detección de mensajes largos
sigue dependiendo del texto que expone la app de chat por accesibilidad.

## Geometría y caché persistente (0.5.0)

### Qué se encontró en el código

La extracción y el dibujo usaban el mismo ejecutor de un hilo. Una maquetación
que midiera pinyin y glosas retrasaba la siguiente lectura de posiciones. La
reconciliación dependía de texto y forma, por lo que colapsaba copias idénticas
y soltaba bloques cuando cambiaba la geometría. Un viewport sin textos en común
se podía confundir con un cambio de conversación y cancelar solicitudes. Groq
operaba por separado y no era un requisito para actualizar posiciones.

La caché anterior vivía en RAM. Volver del inicio de Android no la borraba por
sí mismo si el servicio seguía vivo, pero el proceso o servicio que reiniciaba
perdía las entradas. También se descartaba el contexto elegido al salir de una
conversación, y una nueva selección de vecinos podía cambiar la clave del
mismo texto. El código previo ya deduplicaba los lotes concurrentes.

### Qué cambió

- La captura y reconciliación tienen un ejecutor independiente del dibujo y de la
  preparación lingüística. Los mensajes tienen identidades temporales por
  contenido, lado, hora cuando se expone y orden/desplazamiento para duplicados.
  Los bloques existentes se recolocan en una actualización del Canvas.
- Un delta vertical reciente y con origen en la lista visible permite una
  colocación provisional. Una lectura del árbol verifica esa posición; se
  descartan lecturas atravesadas por eventos de scroll. Si la verificación
  tarda, se ocultan los bloques cuya ubicación depende de esa lectura.
  La capa queda recortada al chat y excluye las imágenes y controles que se
  identifican geométricamente. Eso no equivale a conocer todos los píxeles
  ni todas las capas que muestran WhatsApp y WeChat.
- El diagnóstico flotante muestra duración de lectura, colocación y
  renderizado, edad de coordenadas, eliminaciones, ocultamientos,
  reemplazos completos, lotes y resultados descartados.
- Con consentimiento explícito, la RAM se complementa con SQLite local.
  Los índices usan HMAC y cada valor usa AES-GCM con claves distintas
  de Android Keystore. La base se excluye de copias y transferencias.
  La lectura de traducciones visibles se agrupa fuera del hilo principal.
  Se conservan resultados de cada modelo, segmentación china, pinyin,
  traducción interlineal, glosas y definiciones consultadas. Los textos
  usados como claves se autentican mediante HMAC; si una capa coincide
  exactamente con el original se puede reconstruir desde el mensaje visible.
- El contexto opcional usa como referencia la primera traducción válida de
  un mismo texto y configuración en cada app. Esto evita nuevas solicitudes
  por cambios de vecinos visibles; presenta el compromiso de que un texto
  ambiguo puede heredar su primera interpretación en otro chat de esa app.
  El reintento explícito permite actualizarla. Los modos con y sin contexto,
  los modelos, el prompt y los resultados locales tienen claves separadas.
- En Ajustes se eligen el plazo y el límite de datos cifrados por separado.
  «Indefinidamente» deshabilita la caducidad por fecha. Si se configura un
  límite de espacio puede haber expulsión por tamaño. Desactivar la lectura
  no borra entradas ya guardadas. El borrado explícito requiere confirmación
  y conserva la clave de Groq, las preferencias y los modelos.

### Límites y validación

AccessibilityService entrega snapshots y eventos asincrónicos. Los deltas
pueden faltar, llegar tarde o corresponder a otra vista. Si no hay geometría
fiable puede verse el original transitoriamente. No existe sincronización
directa con los fotogramas internos de las apps de chat. El ahorro de Groq
se estima por mensaje recuperado; un lote puede agrupar varios mensajes.
El tamaño mostrado mide los valores cifrados, sin contar páginas e índices SQLite.

Las pruebas automatizadas abarcan movimiento con cambios de dirección,
duplicados, altas de mensajes, recorte y recuperaciones simuladas con el
proveedor retrasado entre 2 y 10 segundos. La prueba de diez mensajes
recrea el coordinador y usa un almacén de prueba para comprobar cero lotes
nuevos al volver. La supervivencia a un reinicio real del dispositivo,
Android Keystore en ese modelo y la alineación durante scroll en WhatsApp
o WeChat de producción requieren pruebas físicas.
