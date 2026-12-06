# Plan: Leelo, lector PDF accesible y gratuito (Android)

> Objetivo: un lector de PDF **gratis, sin anuncios, sin cuenta, offline y accesible**, tomando como referencia visual la app de la captura (barra roja, lista de archivos y navegación inferior), pero solo con lo esencial.

---

## 0. Dispositivo de prueba: Xiaomi Redmi Note 10S

| Dato | Valor | Impacto en el plan |
|---|---|---|
| SoC / RAM | Helio G95, 6-8 GB | Sobra para PdfRenderer. Aun así, limitar el tamaño de los bitmaps en PDF grandes |
| Pantalla | AMOLED 6.43", 1080×2400, 60 Hz | Tema oscuro con **negro puro** (`#000000`) para ahorrar batería |
| Android | Salió con Android 11 (MIUI 12.5) y se actualiza hasta Android 13 (MIUI 14) | Revisa tu versión en *Ajustes → Sobre el teléfono*. Con Android 13 o más el idioma por app es nativo; en 11-12 se usa el respaldo de AppCompat (ya está en el plan) |
| Capa | MIUI | Ver los ajustes específicos más abajo |

> Asumo que "Red 10 S" es el **Redmi Note 10S**. Si es otro modelo (por ejemplo Redmi 10), solo cambian los datos de la tabla, no el plan.

### Preparar el teléfono (una sola vez)
1. *Ajustes → Sobre el teléfono → Versión de MIUI*: tocar 7 veces para activar Opciones de desarrollador.
2. *Ajustes adicionales → Opciones de desarrollador* y activar:
   - **Depuración USB**
   - **Instalar vía USB** (MIUI lo exige; pide iniciar sesión con una cuenta Mi y a veces tener SIM)
   - **Depuración USB (ajustes de seguridad)**, para que funcionen los clics desde las herramientas de prueba
3. Conectar por USB, aceptar la huella RSA y comprobarlo con `adb devices`. También funciona la depuración inalámbrica (Android 11+), desde *Pair device* en Android Studio.
4. Instalar **Android Accessibility Suite** (TalkBack) desde Play Store si no viene en MIUI, y **Accessibility Scanner**.

### Problemas propios de MIUI que hay que prevenir
| Problema | Solución en el código |
|---|---|
| El "modo oscuro forzado" de MIUI recolorea la app y deja mal las miniaturas y las páginas | `android:forceDarkAllowed="false"` en el tema. Nuestro modo oscuro propio se encarga |
| MIUI muestra un diálogo de "Instalar vía USB" en cada deploy | Es normal. Si se rechaza, Android Studio da `INSTALL_FAILED_USER_RESTRICTED` y basta con repetir |
| Ahorro de batería agresivo | No nos afecta: la app no hace trabajo en segundo plano |
| El selector de archivos de MIUI puede ocultar carpetas | Probar `ACTION_OPEN_DOCUMENT_TREE` con Descargas, `Documents/` y la carpeta de Telegram/WhatsApp, que es donde suelen estar los PDF |
| Tamaño de fuente "Extra grande" de MIUI | Incluirlo en las pruebas de la v0.4 |

---

## 1. Alcance

### Qué tomamos de la referencia
| Elemento de la captura | Decisión |
|---|---|
| Barra superior roja con título, búsqueda y orden | ✅ Se mantiene |
| Lista: icono/miniatura, nombre, fecha y tamaño | ✅ Se mantiene, con **miniatura real de la página 1** |
| Menú ⋮ por archivo | ✅ Abrir, compartir, favorito, renombrar, eliminar, detalles |
| Navegación inferior | ✅ Documentos · Recientes · Favoritos · **Ajustes** |
| Pestañas Word / Excel | ❌ Fuera: la app se centra en PDF |
| Botón de chat con IA | ❌ Fuera: requiere servidor y cuenta, choca con "gratis y offline" |
| Escáner (botón rojo) | ⏸ Más adelante (v1.x), si se pide |
| Icono ⚡ (premium / boost) | ❌ Fuera: no hay versión premium |

### Requisitos que pediste
1. **Filtros de ordenamiento**: nombre (A-Z / Z-A), fecha (reciente / antiguo), tamaño (mayor / menor).
2. **Vista previa del PDF**: miniatura de la primera página en la lista y una hoja inferior con la página 1 en grande, número de páginas, tamaño y fecha.
3. **Búsqueda**: filtro por nombre en vivo; más adelante, búsqueda de texto dentro del PDF.
4. **Idiomas**: inglés y español, con selector dentro de la app.

---

## 2. Stack técnico

Nativo primero y pocas dependencias.

| Necesidad | Elección | Por qué |
|---|---|---|
| Lenguaje / UI | Kotlin + Jetpack Compose + Material 3 | Es el estándar actual de Android Studio |
| Renderizar PDF | `android.graphics.pdf.PdfRenderer` | Viene en Android, gratis y sin librerías |
| Acceso a archivos | Storage Access Framework (SAF) | No pide permisos peligrosos y Play Store lo acepta sin problemas |
| Recientes / favoritos | Room (una tabla) | Es la persistencia simple de siempre |
| Preferencias (orden, tema, idioma) | DataStore Preferences | Es nativo de Jetpack |
| Idiomas | `strings.xml` + `values-es/` + `locales_config.xml` | Selector de idioma por app (Android 13+), con AppCompat como respaldo |
| Lectura en voz alta | `TextToSpeech` de Android | Es nativo y ayuda mucho a la accesibilidad |
| minSdk / targetSdk | 26 / la última estable | Cubre más del 95 % de dispositivos |

**Decisión importante sobre los archivos:** la app de referencia lista *todos* los PDF del teléfono, y para eso usa el permiso `MANAGE_EXTERNAL_STORAGE`. Google Play lo restringe y pide justificarlo. Plan:
- **v0.x:** el usuario elige una o varias carpetas (SAF, con permiso persistente). La app también aparece en "Abrir con…" para cualquier PDF.
- **Opcional, más adelante:** una variante con "acceso a todos los archivos" si se publica en F-Droid o si Play la aprueba.

---

## 3. Estructura del proyecto (un solo módulo)

```
app/src/main/java/.../pdfreader/
  MainActivity.kt          // NavHost + barra inferior
  data/
    PdfFile.kt             // data class: uri, nombre, tamaño, fecha, páginas
    PdfRepository.kt       // escanea las carpetas SAF, ordena, filtra y guarda en caché las miniaturas
    AppDatabase.kt         // Room: recientes + favoritos (una sola tabla con flags)
    Settings.kt            // DataStore: orden, tema, idioma, carpetas
  ui/
    list/ListScreen.kt     // Documentos / Recientes / Favoritos (la misma pantalla con un filtro)
    list/PreviewSheet.kt   // hoja inferior con la vista previa
    viewer/ViewerScreen.kt // lector: scroll vertical, zoom, saltar a página
    settings/SettingsScreen.kt
    theme/Theme.kt
app/src/main/res/
  values/strings.xml       // inglés (por defecto)
  values-es/strings.xml    // español
  xml/locales_config.xml
```
Sin capas extra (use-cases, interfaces o DI) hasta que hagan falta. Un ViewModel por pantalla.

---

## 4. Fases e iteraciones

Cada fase termina con un **APK que se puede probar en un teléfono real**. No se pasa a la siguiente fase sin cumplir sus criterios de aceptación.

### v0.1 — Esqueleto (MVP técnico)
- [x] Crear el proyecto: paquete `com.lectorpdf.app`, AGP 8.7.3, Kotlin 2.1.0, Gradle 8.11.1, compileSdk 35.
- [x] Tema Material 3 con rojo primario (`#E0202B`), modo claro y oscuro con negro AMOLED.
- [x] Barra inferior con 4 destinos (solo Documentos funciona por ahora).
- [x] Botón "Agregar carpeta" (`ACTION_OPEN_DOCUMENT_TREE`) con permiso persistente.
- [x] Botón "Agregar archivos" (`ACTION_OPEN_DOCUMENT`). **Hallazgo:** desde Android 11, SAF no permite elegir la carpeta *Descargas* completa (solo sus subcarpetas), así que hace falta poder agregar archivos sueltos.
- [x] Listar los PDF de carpetas y archivos (recursivo): nombre, fecha y tamaño, de más reciente a más antiguo.
- [x] Al tocar un archivo se abre el lector básico (PdfRenderer, una página por fila en `LazyColumn`) con el indicador "X / Y".
- [x] Intent filter `application/pdf` para "Abrir con…".
- [x] Textos EN y ES desde el inicio, más `locales_config.xml` (idioma por app desde los Ajustes del sistema en Android 13+).
- [ ] Probar en el Redmi Note 10S.

**Aceptación (en el Redmi Note 10S):** abro una carpeta con 50 PDF, aparecen en menos de 2 s y cualquiera se abre y se puede desplazar. El deploy desde Android Studio al teléfono funciona por USB.

### v0.2 — Requisitos principales
- [x] **Orden:** menú con las 6 opciones, guardado en SharedPreferences (DataStore no hacía falta para 2 valores). El nombre se ordena con `Collator`, así "Árbol" queda junto a "arbol".
- [x] **Búsqueda:** la lupa abre un campo que filtra por nombre sin distinguir mayúsculas ni tildes (`Normalizer`). Tiene prueba unitaria en `SearchTest.kt`.
- [x] **Miniaturas:** página 1 a 44 dp, caché en memoria (`LruCache` de 8 MB) y en disco (`cacheDir/thumbs`, la clave es SHA-1 de uri + fecha + tamaño), con máximo 2 renders a la vez.
- [x] **Vista previa:** pulsación larga sobre un archivo (o la acción "Vista previa" en TalkBack) abre una hoja con la página 1 grande, las páginas, la fecha, el tamaño y los botones Abrir / Compartir. *Favorito pasa a la v0.3, junto con su pestaña.*
- [x] **i18n:** selector Sistema / English / Español en Ajustes. En Android 13+ usa `LocaleManager` (sincronizado con los Ajustes del sistema) y en Android 8-12 se aplica en `attachBaseContext`. Split por idioma desactivado en el bundle de Play.
- [x] **Extra:** Ajustes muestra las carpetas y archivos agregados y permite quitarlos.
- [ ] Probar en el Redmi Note 10S.

**Aceptación:** cambio el idioma y toda la UI cambia sin reiniciar. El orden se mantiene al cerrar la app. Hacer scroll por la lista con miniaturas no se traba.

### v0.3 — Lector usable
- [x] Zoom con dos dedos (hasta 5x) y doble toque (1x ↔ 2.5x). Se re-maqueta el ancho de las páginas, así el scroll sigue 1:1 con el dedo, y al soltar se re-renderiza nítido (tope de 2048 px por página).
- [x] Indicador "X / Y": al tocarlo se abre "Ir a la página", con validación.
- [x] **Recordar la última página** de cada documento, en SharedPreferences (Room no hacía falta; el techo son unos miles de documentos).
- [x] Recientes (últimos 50, por fecha de apertura) y Favoritos (♡ en el lector o desde el menú ⋮).
- [x] Menú ⋮: vista previa, compartir, favorito, renombrar, detalles y eliminar (con confirmación). Las carpetas nuevas se agregan con permiso de escritura. Renombrar solo funciona en archivos dentro de una carpeta agregada, porque un archivo suelto perdería el permiso.
- [x] PDF con contraseña: mensaje claro (desde la v0.1).
- [x] Al volver del lector se conservan la pestaña, la búsqueda y la lista (sin esperar otra vez).
- [ ] Probar en el Redmi Note 10S. Las carpetas agregadas en la v0.1 o v0.2 solo tienen permiso de lectura: hay que quitarlas y agregarlas de nuevo para poder renombrar o eliminar.

**Aceptación:** abro un PDF de 300 páginas, salto a la 150, cierro la app y al volver sigue en la 150.

### v0.4 — Accesibilidad (la diferencia del producto)
- [x] `contentDescription` en iconos con acción, iconos decorativos ocultos a TalkBack, títulos de sección marcados como *heading*, acción personalizada "Vista previa" y el indicador de página se lee como "Página 3 de 120. Ir a la página".
- [x] Áreas táctiles de al menos 48 dp (filas de 72 dp, botones de página de 64 dp) y rojo con contraste 4.8:1. *Falta comprobarlo con Accessibility Scanner en el Redmi.*
- [x] El tamaño de fuente del sistema se respeta: los textos no tienen alturas fijas.
- [x] **Modos de lectura** (menú ⋮ del lector, se recuerda): normal, oscuro (invertido suave, blanco a #121212) y sepia (papel crema).
- [x] **Lectura en voz alta** con el TTS del sistema: empieza en la página actual, pasa de página sola, salta las páginas sin texto y tiene una barra "Leyendo página X · Detener". El texto se extrae con **PdfBox-Android** (decisión adelantada desde la v0.5, porque PdfRenderer solo extrae texto en Android 15+). APK release: **7.6 MB**.
- [x] Botones grandes "Anterior / Siguiente", que se activan desde el menú ⋮.
- [x] Colores de la marca en los FAB y en la pestaña activa (antes salía el morado por defecto de Material).
- [ ] Probar con TalkBack, fuente "Extra grande" de MIUI y Accessibility Scanner en el Redmi.

**Aceptación:** puedo usar toda la app con TalkBack activado y sin mirar la pantalla. Accessibility Scanner no reporta errores.

### v0.5 — Búsqueda dentro del PDF
- [x] Buscar texto dentro del documento (lupa en el lector): sin distinguir mayúsculas ni tildes. Empieza en la página actual y da la vuelta, y muestra resultados a medida que los encuentra ("Buscando… página X de Y").
- [x] Resaltado exacto sobre la página (la coincidencia actual en naranja, las demás en amarillo), correcto a cualquier zoom y en cualquier modo de lectura. Flechas para anterior/siguiente; el contador "2 de 5" se anuncia a TalkBack (*live region*).
- [x] Decidido en la v0.4: PdfBox-Android (release de 7.3 MB). Prueba unitaria de `findRanges` (índices originales con tildes).
- [x] **Tema de la app Claro / Oscuro / Sistema** en Ajustes (antes solo seguía al sistema y no se podía ver en el emulador).
- [x] El ♡ de favoritos pasó al menú ⋮ del lector para dejar sitio a la lupa.
- *Techo conocido:* las páginas con `/Rotate` resaltarían desplazado (marcado en el código).

### v1.0 — Publicación
- [x] Ícono adaptativo propio (hoja blanca sobre rojo, con versión monocromática para Android 13+).
- [x] Textos de la tienda ES/EN en [store/ficha-tienda.md](store/ficha-tienda.md), dentro de los límites de Play.
- [x] Política de privacidad ES/EN en [store/privacidad.md](store/privacidad.md). *Contacto: el autor en GitHub (issues del repositorio). Ya tiene URL pública: https://github.com/JoseEnriqueMendo/leelo/blob/main/store/privacidad.md*
- [x] Release con R8 y reducción de recursos: **APK de 7.3 MB**, `.aab` listo. Versión 1.0.
- [x] Firma lista para leer `keystore.properties` (fuera de git). *Falta que tú crees la clave* (pasos en [store/PUBLICAR.md](store/PUBLICAR.md)).
- [x] Control de accesibilidad en todas las pantallas: 0 nodos sin nombre (NAF).
- [ ] Capturas de la tienda con PDF de ejemplo (no documentos personales).
- [ ] Probar el release en el Redmi Note 10S, hacer la prueba cerrada en Play (12+ testers, 14 días) y publicar.
- [ ] Opcional: código abierto en GitHub + F-Droid.

---

## 5. Qué más se puede agregar (backlog priorizado)

| Prioridad | Idea | Valor |
|---|---|---|
| Alta | Modo oscuro / sepia de lectura | Accesibilidad y comodidad |
| Alta | Continuar donde lo dejé | Lo esperan casi todos los usuarios |
| Alta | Lectura en voz alta (TTS) | Personas con baja visión o dislexia |
| Media | Marcadores por página | Útil en libros (tus PDF son novelas ligeras) |
| Media | Modo libro: pasar página horizontal | Lectura de novelas |
| Media | Fuente para dislexia en la UI (OpenDyslexic, opcional) | Accesibilidad |
| Media | Más idiomas (portugués, francés), traducción comunitaria | Alcance "para todo el mundo" |
| Baja | Escáner a PDF (CameraX + `PdfDocument`) | Lo tiene la referencia |
| Baja | Unir y dividir PDF | Herramientas |
| No | IA en la nube, cuentas, anuncios | Va contra la misión de la app |

---

## 6. Ciclo de iteración (cómo mejoramos el producto)

1. **Construir** la fase actual (lista de tareas de arriba).
2. **Probar** en el **Redmi Note 10S** (dispositivo principal): en claro y oscuro, EN y ES, con TalkBack y con fuente "Extra grande". Opcional: un emulador con Android 8 (API 26) para el mínimo soportado.
3. **Medir:** tiempo de carga de la lista, fluidez del scroll (perfil de GPU), tamaño del APK y fallos (Play Console / Logcat).
4. **Recoger feedback:** prueba cerrada en Play con 5-10 personas, incluida al menos una que use lector de pantalla.
5. **Priorizar:** mover los hallazgos al backlog (sección 5) y reordenar.
6. **Repetir** con la siguiente versión.

Registra cada iteración aquí:

| Versión | Fecha | Qué se hizo | Qué aprendimos | Siguiente paso |
|---|---|---|---|---|
| v0.1 | 2026-11-29 | Esqueleto, lista SAF y lector básico. `assembleDebug` compila | La carpeta Descargas no se puede elegir completa (Android 11+), así que se agregó "Agregar archivos" | Probar en el Redmi y pasar a v0.2 |
| v0.2 | 2026-11-29 | Orden, búsqueda, miniaturas, vista previa, idioma y gestión de carpetas. Compila, la prueba pasa y lint da 0 errores | El selector de idioma necesita desactivar el split por idioma en Play. Lint de Compose da un falso positivo con Kotlin 2 (desactivado en `app/lint.xml`) | Probar en el Redmi y pasar a v0.3 (zoom, recientes, favoritos, última página) |
| v0.3 | 2026-11-29 | Zoom, ir a página, última página, Recientes, Favoritos y menú ⋮. Compila, la prueba pasa y lint da 0 errores | Renombrar cambia la uri: un archivo suelto pierde el permiso, así que solo se permite dentro de carpetas | **Probar v0.1-v0.3 en el Redmi** antes de la v0.4 (accesibilidad) |
| v0.4 | 2026-11-29 | Modos de lectura, voz alta, botones grandes y revisión de accesibilidad. Instalada y abierta en el emulador. Pruebas (4), lint 0 errores, release de 7.6 MB | PdfRenderer no extrae texto antes de Android 15, así que se usa PdfBox (que también sirve para la búsqueda de la v0.5). Material pintaba de morado los FAB | Probar en el Redmi con TalkBack y pasar a la v0.5 (búsqueda dentro del PDF) |
| v0.4.1 | 2026-11-29 | Prueba en el emulador con 11 recibos reales (Download/Recibos): lista, miniaturas, visor, modo oscuro y voz alta funcionan | **3 hallazgos corregidos:** (1) los botones flotantes no tenían nombre para TalkBack (uiautomator los marcaba NAF); (2) al ordenar por nombre, "E001-10" iba antes que "E001-7", así que ahora hay orden natural con prueba; (3) al cambiar el orden la lista no volvía arriba (las claves de LazyColumn anclaban la posición) | Repetir el volcado de accesibilidad (`uiautomator dump`, buscar `NAF`) en cada versión |
| v0.5 | 2026-11-29 | Búsqueda dentro del PDF con resaltado y tema Claro/Oscuro. Probado en el emulador con los recibos | El teclado tapaba los resultados (ahora se cierra al buscar). El tema oscuro no se podía ver sin cambiar el sistema | — |
| v1.0 | 2026-11-29 | Ícono, firma, ficha de la tienda, privacidad, guía de publicación. 10 pruebas OK, lint 0 errores, APK de 7.3 MB | AAPT exige `mipmap-anydpi-v26` aunque minSdk sea 26 (aviso de lint silenciado) | Clave de firma, capturas, prueba en el Redmi, prueba cerrada y publicar (ver `store/PUBLICAR.md`) |
| v1.1 | 2026-11-29 | **Nombre propio: Leelo** (id `app.leelo.reader`) para no copiar el "PDF Reader" de la referencia. Carpetas solo en Ajustes; se quitan los botones flotantes y "Agregar archivos". **Subrayado amarillo** guardado en la app (arrastrar, tocar para quitar, lista por página, "Subrayar este resultado" accesible desde la búsqueda). 12 pruebas OK | Verificado: al cerrar la app por completo, el PDF de 120 páginas reabre en la 36. El subrayado empezaba unos mm tarde (umbral de arrastre): ahora empieza donde baja el dedo | Igual que v1.0 + probar el subrayado con dedo real en el Redmi |
| v1.2 | 2026-11-29 | Accesos rápidos arriba en el lector: **oscuro/normal** y **horizontal/vertical** (se recuerdan); el indicador de página pasa a una etiqueta flotante. **Lectura horizontal** página a página. **Guardar subrayados en el PDF** como anotaciones estándar (copia de seguridad + temporal verificado antes de reemplazar). **Voz:** motor de Google preferido, elección de voz y velocidad en Ajustes, aviso si falta la voz del idioma y acceso al instalador de voces. Renombrar con el nombre preseleccionado. 12 pruebas OK, lint 0 errores, release de 7.4 MB | Faltaba `<queries>` para motores de voz (Android 11+). La voz "poco clara" era texto en español leído con voz en inglés, porque no había voz en español instalada. PyMuPDF dibuja los subrayados guardados en su sitio | Probar en el Redmi: descargar la voz en español de Google y elegirla en Ajustes |
| v1.3 | 2026-11-29 | **Girar la pantalla** a horizontal desde la barra del lector (como girar el teléfono, aunque la rotación automática esté apagada; solo en el lector; se recuerda). "Pasar páginas deslizando" pasa al menú ⋮. **Quitar subrayados del PDF** (misma escritura segura). Al abrir, se **importan los subrayados que ya tiene el archivo**, también los de otras apps, con su texto. La etiqueta de página se desvanece a los 2 s. Girar ya no recrea la pantalla (`configChanges`). 12 pruebas OK, lint 0 errores, release de 7.4 MB | Había entendido "horizontal" como pasar páginas de lado; lo pedido era rotar la pantalla. Verificado con PyMuPDF: quitar deja solo el otro resaltado, y un resaltado hecho fuera de Leelo se muestra y se puede quitar | Probar el giro y el subrayado en el Redmi (MIUI puede tener su propio bloqueo de rotación) |
| v1.4 | 2026-11-29 | **Lectura sin distracciones:** cabecera y barras del sistema se ocultan a los 3,5 s y vuelven al tocar, al retroceder o al pasar páginas rápido; la cabecera se superpone (el texto no salta). Nunca se ocultan con TalkBack. **Todos los PDF del teléfono** sin elegir carpetas, con "Acceso a todos los archivos" (MediaStore, rápido); las carpetas quedan como alternativa y renombrar, eliminar y guardar subrayados funcionan en ambos casos. Aviso en la lista mientras no haya acceso; la lista se actualiza al volver a la app. 12 pruebas OK, lint 0 errores, release de 7.4 MB | Un PDF visto por las dos vías debe conservar la uri de la carpeta (si no, perdería su última página y subrayados). Play exige declarar el permiso: justificación en `store/PUBLICAR.md` | Probar en el Redmi: dar el permiso y descargar un PDF por el navegador o Telegram |

---

## 7. Riesgos

| Riesgo | Mitigación |
|---|---|
| Play rechaza el permiso de todos los archivos | Se usa SAF por defecto (ya está planeado) |
| PDF grandes consumen mucha memoria | Renderizar solo las páginas visibles, liberar los bitmaps y bajar la resolución cuando no hay zoom |
| PDF corruptos o con contraseña | `try/catch` alrededor de `PdfRenderer` y mensaje amigable |
| Extraer texto pesa mucho | Se decide en v0.5 con medición, no antes |
