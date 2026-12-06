# Instalar y activar LinguaGloss Anywhere (Motorola Edge 50, Android 16)

## 1. Obtener la APK
- En GitHub: pestaña **Releases › latest-debug** › `LinguaGlossAnywhere-debug.apk` (abrir desde el navegador del teléfono), o
- pestaña **Actions** › última ejecución › artefacto `LinguaGlossAnywhere-debug-apk` (viene en un .zip: descomprimirlo).

## 2. Instalar
1. Abrí el archivo descargado. Si Android lo pide: **Ajustes › Apps › Acceso especial › Instalar apps desconocidas** y permití al navegador / gestor de archivos.
2. Confirmá la instalación. Si Play Protect avisa de una app no verificada, elegí *Instalar de todos modos* (es una APK de depuración propia).
3. Si ya tenías una versión instalada, se actualiza encima (misma firma de depuración).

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
Abrí WhatsApp y entrá a un chat: aparecen las traducciones y un botón circular con el código del idioma (PL, RU, ZH, AR…).
Tocar = alternar traducido/original · mantener pulsado = cambiar de idioma · arrastrar = moverlo.
Para desactivar todo: interruptor principal de la app, o desactivar el servicio en Accesibilidad (se borra la caché).
