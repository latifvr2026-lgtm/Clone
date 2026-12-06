# Trazo · Proyecto Android

Aplicación de dibujo por cuadrículas. Toda la interfaz está en
`app/src/main/assets/www/index.html` y funciona sin conexión (la app no pide permiso de Internet).
La parte nativa (`MainActivity.java`) añade: elegir imágenes de la galería o de archivos,
guardar PDF/PNG en **Descargas/Trazo**, compartir, imprimir el PDF con el sistema de impresión
de Android, botón «atrás» y abrir imágenes con «Compartir → Trazo» desde la galería.

## Opción A · Android Studio (recomendada)
1. Instala Android Studio (versión Koala o más reciente).
2. *File → Open…* y elige esta carpeta `android`.
3. Espera a que termine la sincronización de Gradle (la primera vez descarga dependencias).
4. Conecta tu celular con la depuración USB activada y pulsa ▶ *Run*,
   o genera el instalador con *Build → Build App Bundle(s) / APK(s) → Build APK(s)*.
   El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

## Opción B · Sin instalar nada (GitHub)
1. Sube el contenido de esta carpeta a un repositorio nuevo de GitHub.
2. En la pestaña *Actions* se ejecuta «Generar APK de Trazo» automáticamente.
3. Al terminar, descarga el artefacto **Trazo-apk**, descomprímelo y abre `app-debug.apk`
   en tu celular (Android pedirá permitir «instalar apps de origen desconocido»).

## Línea de comandos
```
./gradlew assembleDebug
```
Requiere JDK 17 y el SDK de Android (variable `ANDROID_HOME`).

## Publicar en Google Play
Crea una clave de firma (*Build → Generate Signed Bundle / APK*) y genera un `.aab` de release.

## Actualizar la interfaz
Si cambias la app web, reemplaza `app/src/main/assets/www/index.html` y vuelve a compilar.
