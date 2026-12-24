# CleanX – Smart Android Cleaner

Kotlin · Jetpack Compose · Material 3 · Android 8.0+ (objetivo API 35, pensado para Android 14).

> Estado: la lógica de `core/Logic.kt` se probó con JUnit. El código Android **no se ha compilado
> ni probado en un dispositivo** todavía.

## Obtener el APK

**Con Android Studio:** abre la carpeta `CleanX`, espera a que sincronice y pulsa *Run*.

**Sin Android Studio (GitHub):**
1. Crea un repositorio y sube el contenido de `CleanX` (incluida la carpeta oculta `.github`).
2. En *Actions → Compilar APK*, espera a que termine.
3. Descarga el artefacto `CleanX-apk`, descomprímelo e instala el APK.

El APK usa la firma de pruebas. Cada compilación en GitHub usa una firma nueva, así que
desinstala la versión anterior antes de instalar otra.

## Permisos

| Permiso | Para qué | Sin él |
|---|---|---|
| Multimedia | Fotos, vídeos, audio | No se analizan |
| Carpetas (SAF) | Documentos y subcarpetas elegidas | No se analizan |
| Acceso a todos los archivos (opcional) | Análisis completo y descargas | Android no deja elegir la raíz ni *Download* con SAF |
| Acceso de uso | Último uso, frecuencia, tamaño real | Solo tamaño del APK |
| Solicitar desinstalación | Abrir el diálogo oficial | No se puede desinstalar |

**Google Play:** `MANAGE_EXTERNAL_STORAGE` exige una declaración y suele rechazarse en
limpiadores. Para publicar, elimina esa línea del manifiesto y el botón correspondiente.

## Seguridad
- Nada se selecciona ni se borra automáticamente; siempre hay confirmación.
- Antes de borrar se comprueba que el archivo no haya cambiado.
- En Duplicados siempre se conserva una copia.
- No usa root, no entra en `Android/data` ni `Android/obb` y no modifica archivos del sistema.

## Límites de Android
- No se puede borrar en silencio la caché de otras apps.
- El historial de uso es limitado; "sin registro" no garantiza que nunca se usó.
- Solo se listan apps instaladas por el usuario que tienen icono.
- El análisis automático completo cubre el almacenamiento interno; la tarjeta SD se añade como carpeta.

## Lista de prueba en el Galaxy A13
1. Analizar sin permisos, luego con cada permiso.
2. Crear dos copias de un archivo de prueba y borrar una desde Duplicados.
3. Borrar una foto de prueba (Android debe pedir confirmación si no hay acceso completo).
4. Desinstalar dos apps de prueba y cancelar una.
5. Girar la pantalla y salir/volver durante un análisis.
