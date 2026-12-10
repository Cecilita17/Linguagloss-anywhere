# Instalar y activar LinguaGloss Anywhere (Motorola Edge 50, Android 16)

## 1. Obtener la APK
- En GitHub: pestaña **Releases › latest-debug** › `LinguaGlossAnywhere-debug.apk` (abrir desde el navegador del teléfono), o
- pestaña **Actions** › última ejecución › artefacto `LinguaGlossAnywhere-debug-apk` (viene en un .zip: descomprimirlo).

## 2. Instalar
1. Abrí el archivo descargado. Si Android lo pide: **Ajustes › Apps › Acceso especial › Instalar apps desconocidas** y permití al navegador / gestor de archivos.
2. Confirmá la instalación. Si Play Protect avisa de una app no verificada, elegí *Instalar de todos modos* (es una APK de depuración propia).
3. Si ya tenías una versión instalada, **se actualiza encima sin desinstalar** (mismo `applicationId` y misma firma de depuración; `versionCode` 2): se conservan tus preferencias (DataStore) y los modelos de traducción ya descargados (los gestiona ML Kit).
   Si el servicio de accesibilidad quedó activado, puede que Android lo desconecte al actualizar: reactívalo en Accesibilidad. Esta versión declara además la capacidad de captura (solo para leer colores); si el sistema no la aplica, desactiva y reactiva el servicio una vez.
   El modelo de identificación de idioma viene dentro de la app; los modelos de idiomas nuevos que se detecten (p. ej. inglés/chino) se descargan desde Inicio › *Descargar idiomas detectados*.

## 3. Activar el servicio de accesibilidad
1. Abrí **LinguaGloss Anywhere** y seguí el onboarding (idioma → descarga del modelo → permiso).
2. **Ajustes › Accesibilidad › Apps instaladas** (en algunas versiones: *Servicios descargados*) › **LinguaGloss Anywhere** › activar › *Permitir*.

### Si el interruptor está gris o dice «Ajuste restringido» (APK instalada fuera de Play Store)
Android 13+ bloquea el permiso de accesibilidad en apps instaladas desde APK:
1. **Ajustes › Apps › LinguaGloss Anywhere** (o mantener pulsado el ícono › *Información de la app*).
2. Menú **⋮** (arriba a la derecha) › **Permitir ajustes restringidos** › confirmar con huella/PIN.
3. Volver a **Accesibilidad** y activar el servicio.

Si el menú ⋮ no aparece, intentá activar el servicio una vez (falla con un aviso) y volvé a mirar el menú.
Con la *Protección avanzada* de Android 16 activada, el sistema puede impedir servicios de accesibilidad de apps sideloaded: desactivala para probar.

### Que el sistema no mate el servicio (opcional)
**Ajustes › Apps › LinguaGloss Anywhere › Batería › Sin restricciones**, para que Motorola no lo detenga en segundo plano.

## 4. Usar
En **Ajustes › Aplicaciones compatibles** elegí WhatsApp, WeChat o ambas.
Abrí WhatsApp o WeChat y entrá a un chat: aparecen las traducciones y un botón circular con el código del idioma (PL, RU, ZH, AR…).
Tocar = alternar traducido/original · arrastrar = moverlo · **mantener pulsado = menú rápido**: cambiar idioma, mostrar/ocultar pinyin (solo chino), mostrar/ocultar español, ver original, abrir lector ampliado, desactivar traducción.
**Modo diccionario** (menú del botón, o Ajustes): el borde del botón se vuelve ámbar; tocá cualquier palabra traducida para ver su panel
(pinyin, significado, otros significados, ✕). El desplazamiento, el teclado, los botones y todo lo que no sea una palabra siguen funcionando.
En Android 13 o anterior se usa dentro del lector ampliado `≡`.
Si aparece un botón `≡`, hay mensajes largos: tócalo para leer todo completo (pinyin / caracteres / español).
Para desactivar todo: interruptor principal de la app (o *Desactivar traducción* del menú; se reactiva desde la app), o desactivar el servicio en Accesibilidad (se borra la caché).
