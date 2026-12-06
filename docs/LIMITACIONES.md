# Limitaciones conocidas

## Integración con WhatsApp (sin verificar en dispositivo)
- **No se garantiza que WhatsApp exponga el texto.** WhatsApp cambia su UI con frecuencia. La app no usa ids internos: busca la lista desplazable,
  el campo de escritura inferior y nodos de texto por posición. Si una versión no expone ciertos mensajes, esos quedan en su estado original (nunca se inventa texto).
  La pantalla *Último análisis* muestra contadores para comprobarlo.
- **Lado enviado/recibido** se deduce por los márgenes de la burbuja. Los avisos centrados (fechas, cifrado) no se traducen.
- **Nombres de remitente en grupos** se descartan por adyacencia (texto de una línea pegado al mensaje de abajo). Es heurístico: una cita o un nombre
  podrían quedar sin traducir o, raramente, un mensaje corto muy pegado a otro podría omitirse. Fallar siempre significa «dejar el original».
- Mensajes con texto + vista previa de enlace, encuestas, stickers, imágenes con texto, mensajes de voz, mensajes eliminados: no se traducen.

## Overlay
- **Color de burbuja aproximado.** El overlay tapa el texto original con el color típico de WhatsApp (claro/oscuro). Con temas de chat de colores personalizados
  o fondos distintos puede notarse un parche. Elegí *Tema de las superposiciones* manualmente si el modo automático no coincide con el de WhatsApp.
- **No se puede cambiar la altura de las burbujas.** La traducción se ajusta al rectángulo del texto original (reduciendo la letra hasta ~65 %) y, si no cabe,
  se recorta con «…»; el texto completo está en el panel `≡`.
- **Durante el scroll el overlay desaparece** y reaparece ~150–300 ms después de que se detenga (por diseño: evita traducciones desalineadas). No hay seguimiento cuadro a cuadro.
- Nuevos mensajes: puede verse el original ~150 ms antes de que aparezca la traducción.
- El botón flotante y el panel `≡` son ventanas pequeñas interactivas; el resto del overlay deja pasar todos los toques.
- Con el teclado abierto las posiciones se recalculan tras el cambio de tamaño; puede haber un parpadeo breve.

## Traducción (ML Kit)
- Calidad de traducción automática en el dispositivo: menor que servicios en la nube. Localismos argentinos/cordobeses («fiera», «chango», «ni en pedo») pueden traducirse literalmente.
  El texto original nunca se modifica.
- ML Kit **no informa el porcentaje de descarga**: la app muestra progreso indeterminado.
- Los pares pasan por inglés como idioma pivote. Los modelos pesan decenas de MB cada uno.
- Los saltos de línea y los emojis iniciales/finales se restauran si el motor los pierde, pero no se garantiza en todos los casos.

## Privacidad: matices
- Los mensajes **no salen del teléfono** y la app no tiene logs, analítica ni servidores propios (hay tests que lo comprueban en el código).
- Permiso `INTERNET`: solo para descargar modelos. El SDK de ML Kit/Google Play Services puede enviar a Google métricas técnicas propias del SDK
  (no el texto traducido, según su documentación); eso no está bajo control de esta app.
- El servicio no declara `packageNames` para poder detectar cuándo salís de WhatsApp. Fuera de WhatsApp solo recibe eventos de cambio de ventana y
  lee el **nombre de paquete** de la ventana activa; nunca su contenido.
- La caché de traducciones está solo en RAM (máx. 600 entradas) y se borra al desactivar el servicio. Los ajustes (idioma, tamaño, posición del botón) se guardan en DataStore; ningún texto de conversaciones.
- El panel `≡` muestra en pantalla traducciones de mensajes visibles; no se almacenan.

## Plataforma
- Pensado para Android 16 (API 36) en Motorola Edge 50 y compatible con Android 10+ (API 29), pero **solo se compiló en CI, no se probó en dispositivos**.
- Android 13+ restringe los servicios de accesibilidad de APK sideloaded (ver `INSTALACION.md`). Android 16 con *Protección avanzada* puede impedirlo.
- Los servicios de accesibilidad pueden no ser aceptados por Google Play; el proyecto está pensado para instalación directa de la APK.
- Las pruebas instrumentadas (en dispositivo) no están incluidas; las de `core` cubren la lógica sin Android, y la conversación simulada sirve para pruebas manuales.
