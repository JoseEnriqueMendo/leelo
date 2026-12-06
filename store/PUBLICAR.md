# Cómo publicar la v1.0

## 1. Crear tu clave de firma (una sola vez)

La clave identifica la app para siempre: **si la pierdes, no podrás actualizarla**. Guárdala junto con sus contraseñas en un lugar seguro, fuera del proyecto o con copia de respaldo.

```bash
keytool -genkeypair -v -keystore leelo-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias leelo
```

Crea `keystore.properties` en la raíz del proyecto (ya está en `.gitignore`):

```properties
storeFile=leelo-release.jks
storePassword=TU_CONTRASEÑA
keyAlias=leelo
keyPassword=TU_CONTRASEÑA
```

## 2. Generar el bundle firmado

```bash
./gradlew bundleRelease
```

Sale en `app/build/outputs/bundle/release/app-release.aab`. Sin `keystore.properties` el bundle sale **sin firmar**, y Play no lo acepta.

Antes de subirlo, instala el release en el Redmi (`./gradlew installRelease`) y repasa la sección 6 del plan.

## 3. Google Play Console

1. Crea una cuenta de desarrollador (pago único de 25 USD).
2. *Crear app* → nombre "Leelo", gratis.
3. *Ficha de Play Store*: copia los textos de [ficha-tienda.md](ficha-tienda.md) (ES y EN) y sube los recursos gráficos.
4. *Política de privacidad*: publica [privacidad.md](privacidad.md) en una URL pública (por ejemplo GitHub Pages o Google Sites) y pega el enlace.
5. *Seguridad de los datos*: "No recopila datos" y "No comparte datos".
5b. *Permisos → Acceso a todos los archivos (MANAGE_EXTERNAL_STORAGE)*: Play exige una declaración. Elige el uso **"Gestión de documentos / búsqueda de archivos en el dispositivo"** y explica:
   > Leelo es un lector y gestor de PDF. Necesita encontrar todos los PDF del dispositivo (descargas, mensajería y otras carpetas) para listarlos, abrirlos, renombrarlos, eliminarlos y guardar anotaciones a petición del usuario. Storage Access Framework obliga a elegir carpetas una por una y no permite elegir la carpeta Descargas completa en Android 11+, lo que impide la función principal. No se lee ningún otro tipo de archivo ni se envía nada fuera del dispositivo.
   Graba un video corto mostrando el flujo: lista de PDF → abrir → renombrar. **Si Play lo rechaza:** quita el permiso del manifiesto y la app sigue funcionando con carpetas (ya implementado), o publica la versión completa en F-Droid.
6. *Clasificación de contenido*: completa el cuestionario (app de utilidad, sin contenido sensible).
7. *Público objetivo*: mayores de 13 años (así se evitan los requisitos extra de apps infantiles).
8. *Prueba cerrada* primero, con 12 o más testers durante 14 días (requisito de Play para cuentas personales nuevas), incluida al menos una persona que use TalkBack.
9. Con los comentarios atendidos, *Producción → Crear versión* → subir el `.aab`.

## 4. Opcional: F-Droid

La app no tiene anuncios, rastreadores ni librerías propietarias (PdfBox-Android es Apache 2.0), así que cumple los requisitos de F-Droid. Hace falta publicar el código en un repositorio público con licencia libre (por ejemplo GPL-3.0 o Apache-2.0) y abrir una solicitud en `gitlab.com/fdroid/rfp`.

## 5. Cada nueva versión

Sube `versionCode` (+1) y `versionName` en `app/build.gradle.kts`, ejecuta `./gradlew testDebugUnitTest lintDebug bundleRelease` y repite el paso 3.9.
