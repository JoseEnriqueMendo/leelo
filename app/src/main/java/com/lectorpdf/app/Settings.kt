package com.lectorpdf.app

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.LocaleList
import android.provider.DocumentsContract
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Delete
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

// ponytail: SharedPreferences (incluido en Android) en vez de DataStore; son 2 valores.
fun Context.prefs() = getSharedPreferences("prefs", Context.MODE_PRIVATE)

fun Context.loadSort(): Sort = runCatching { Sort.valueOf(prefs().getString("sort", null)!!) }.getOrDefault(Sort.DATE_DESC)
fun Context.saveSort(s: Sort) = prefs().edit().putString("sort", s.name).apply()

enum class ThemeMode(val label: Int) { SYSTEM(R.string.theme_system), LIGHT(R.string.theme_light), DARK(R.string.theme_dark) }

fun Context.loadTheme() = runCatching { ThemeMode.valueOf(prefs().getString("theme", null)!!) }.getOrDefault(ThemeMode.SYSTEM)
fun Context.saveTheme(m: ThemeMode) = prefs().edit().putString("theme", m.name).apply()

/** Estado global observable: cambiar el tema en Ajustes repinta toda la app al instante. */
object AppPrefs {
    var theme by mutableStateOf(ThemeMode.SYSTEM)
}

/** Filtro de color sobre las páginas: no cambia el PDF, solo cómo se ve. */
enum class ReadingMode(val label: Int, val filter: ColorFilter?, val background: Color) {
    NORMAL(R.string.mode_normal, null, Color(0xFFF8F8F8)), // separación clara entre páginas
    // Invierte, pero blanco → #121212 y negro → #E0E0E0: menos deslumbrante que un negativo puro.
    DARK(R.string.mode_dark, matrix(-0.808f, -0.808f, -0.808f, 224f, 224f, 224f), Color.Black),
    // Papel crema: blanco → (250, 235, 199); el texto negro sigue negro.
    SEPIA(R.string.mode_sepia, matrix(0.98f, 0.92f, 0.78f, 0f, 0f, 0f), Color(0xFF3B3226)),
}

private fun matrix(r: Float, g: Float, b: Float, ro: Float, go: Float, bo: Float) = ColorFilter.colorMatrix(
    ColorMatrix(floatArrayOf(r, 0f, 0f, 0f, ro, 0f, g, 0f, 0f, go, 0f, 0f, b, 0f, bo, 0f, 0f, 0f, 1f, 0f))
)

fun Context.loadReadingMode() = runCatching { ReadingMode.valueOf(prefs().getString("mode", null)!!) }.getOrDefault(ReadingMode.NORMAL)
fun Context.saveReadingMode(m: ReadingMode) = prefs().edit().putString("mode", m.name).apply()

/** Botones grandes Anterior/Siguiente, para quien tiene dificultad con el scroll fino. */
fun Context.loadPageButtons() = prefs().getBoolean("pageButtons", false)
fun Context.savePageButtons(on: Boolean) = prefs().edit().putBoolean("pageButtons", on).apply()

/** Lectura horizontal (página a página, deslizando) o vertical (scroll continuo). Se recuerda. */
fun Context.loadHorizontal() = prefs().getBoolean("horizontal", false)
fun Context.saveHorizontal(on: Boolean) = prefs().edit().putBoolean("horizontal", on).apply()

/** Pantalla girada a horizontal en el lector (como girar el teléfono). Se recuerda. */
fun Context.loadLandscape() = prefs().getBoolean("landscape", false)
fun Context.saveLandscape(on: Boolean) = prefs().edit().putBoolean("landscape", on).apply()

fun Context.loadTtsRate() = prefs().getFloat("ttsRate", 1f)
fun Context.saveTtsRate(r: Float) = prefs().edit().putFloat("ttsRate", r).apply()

/**
 * Idioma de la app: "" = el del sistema, "en", "es".
 * Android 13+: LocaleManager (queda sincronizado con Ajustes del sistema → Idioma de la app).
 * Android 8-12 (el Redmi puede tener 11 o 12): se guarda y se aplica en attachBaseContext.
 */
object Lang {
    fun get(ctx: Context): String =
        if (Build.VERSION.SDK_INT >= 33) ctx.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()
        else ctx.prefs().getString("lang", "")!!

    fun set(activity: Activity, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales =
                if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
            // el sistema recrea la Activity solo
        } else {
            activity.prefs().edit().putString("lang", tag).commit() // commit: debe estar guardado antes de recrear
            activity.recreate()
        }
    }

    /** Solo Android < 13. */
    fun wrap(base: Context): Context {
        val tag = base.prefs().getString("lang", "")!!
        if (Build.VERSION.SDK_INT >= 33 || tag.isEmpty()) return base
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
        return base.createConfigurationContext(config)
    }
}

@Composable
fun SettingsScreen(onSourcesChanged: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    var sources by remember { mutableStateOf(cr.persistedUriPermissions.map { it.uri }) }
    // Las carpetas solo se gestionan aquí. Ojo: Android 11+ no deja elegir Descargas entera, solo sus subcarpetas.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            cr.persist(uri)
            sources = cr.persistedUriPermissions.map { it.uri }
            onSourcesChanged()
        }
    }
    val current = remember { Lang.get(context) }
    val languages = listOf("" to R.string.lang_system, "en" to R.string.lang_en, "es" to R.string.lang_es)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item { SectionTitle(stringResource(R.string.theme)) }
        item {
            Column(Modifier.selectableGroup()) {
                ThemeMode.entries.forEach { m ->
                    RadioRow(stringResource(m.label), m == AppPrefs.theme) { AppPrefs.theme = m; context.saveTheme(m) }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.language)) }
        item {
            Column(Modifier.selectableGroup()) {
                languages.forEach { (tag, label) ->
                    RadioRow(stringResource(label), tag == current) { if (tag != current) Lang.set(context as Activity, tag) }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.tts_title)) }
        item { VoiceSection() }
        item { SectionTitle(stringResource(R.string.sources)) }
        item { AccessRow(onSourcesChanged) }
        item {
            OutlinedButton(onClick = { pickFolder.launch(null) }, modifier = Modifier.padding(horizontal = 16.dp)) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.add_folder))
            }
        }
        if (sources.isEmpty()) item {
            Text(stringResource(R.string.sources_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(sources, key = { it.toString() }) { uri ->
            val label = sourceLabel(context, uri)
            ListItem(
                headlineContent = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text(stringResource(if (DocumentsContract.isTreeUri(uri)) R.string.source_folder else R.string.source_file))
                },
                trailingContent = {
                    IconButton(onClick = {
                        cr.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        sources = sources - uri
                        onSourcesChanged()
                    }) { Icon(Icons.Default.Delete, stringResource(R.string.remove_source, label)) }
                },
            )
        }
    }
}

@Composable
private fun voiceLabel(v: VoiceOption): String {
    val quality = stringResource(
        when {
            v.quality >= 500 -> R.string.q_very_high
            v.quality >= 400 -> R.string.q_high
            v.quality >= 300 -> R.string.q_normal
            else -> R.string.q_low
        }
    )
    return listOfNotNull(v.language, v.code.ifEmpty { null }, quality, if (v.network) stringResource(R.string.needs_internet) else null).joinToString(" · ")
}

/** Voz, velocidad y prueba. La calidad depende del motor: con el de Google suena mucho más natural. */
@Composable
private fun VoiceSection() {
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    val scope = rememberCoroutineScope()
    var voices by remember { mutableStateOf<List<VoiceOption>?>(null) }
    var current by remember { mutableStateOf<String?>(null) }
    var rate by remember { mutableFloatStateOf(context.loadTtsRate()) }
    var picking by remember { mutableStateOf(false) }
    val sample = stringResource(R.string.tts_sample)
    LaunchedEffect(Unit) { voices = speaker.voices(); current = speaker.currentVoice() }
    fun play() { scope.launch { speaker.stop(); speaker.say(sample) } }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val list = voices
        when {
            list == null -> Text(stringResource(R.string.loading))
            list.isEmpty() -> Text(stringResource(R.string.no_tts))
            else -> {
                Text(stringResource(R.string.tts_voice_current, list.firstOrNull { it.name == current }?.let { voiceLabel(it) } ?: "—"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { picking = true }) { Text(stringResource(R.string.change_voice)) }
                    OutlinedButton(onClick = ::play) {
                        Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.test_voice))
                    }
                }
            }
        }
        // Sin voz del idioma de la app, el texto se lee con acento extranjero y suena poco claro: avisar.
        val appLang = LocalConfiguration.current.locales[0].language
        if (list != null && list.isNotEmpty() && list.none { it.lang == appLang && !it.network }) {
            Text(stringResource(R.string.tts_missing_language), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        val speed = stringResource(R.string.tts_speed, rate)
        Text(speed)
        Slider(
            value = rate, onValueChange = { rate = it }, onValueChangeFinished = { speaker.setRate(rate) },
            valueRange = 0.5f..2f, steps = 5, // pasos de 0.25
            modifier = Modifier.semantics { stateDescription = speed },
        )
        if (!speaker.usesGoogle) Text(stringResource(R.string.tts_get_google), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = {
            // 1) instalador de voces del motor (abre la descarga en Google TTS); 2) ajustes de voz del sistema.
            listOf(
                Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply { if (speaker.usesGoogle) setPackage(GOOGLE_TTS) },
                Intent("com.android.settings.TTS_SETTINGS"),
            ).firstOrNull { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
        }) { Text(stringResource(R.string.tts_system_settings)) }
    }

    if (picking) AlertDialog(
        onDismissRequest = { picking = false },
        title = { Text(stringResource(R.string.change_voice)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp).selectableGroup()) {
                items(voices.orEmpty(), key = { it.name }) { v ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(selected = v.name == current, role = Role.RadioButton) { speaker.setVoice(v.name); current = v.name },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = v.name == current, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(voiceLabel(v), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        IconButton(onClick = { speaker.setVoice(v.name); current = v.name; play() }) {
                            Icon(Icons.Default.PlayArrow, stringResource(R.string.test_voice))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { speaker.stop(); picking = false }) { Text(stringResource(R.string.done)) } },
    )
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected = selected, onClick = null) // la fila entera es el objetivo táctil
    Spacer(Modifier.width(16.dp))
    Text(label, style = MaterialTheme.typography.bodyLarge)
}

/** "Todos los PDF del teléfono": activado, o botón para permitirlo. Las carpetas de abajo quedan como alternativa. */
@Composable
private fun AccessRow(onChanged: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasAllFilesAccess(context)) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) { granted = hasAllFilesAccess(context); onChanged() }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val request = rememberAllFilesAccess { granted = true; onChanged() }
    ListItem(
        headlineContent = { Text(stringResource(R.string.all_pdfs)) },
        supportingContent = { Text(stringResource(if (granted) R.string.all_pdfs_on else R.string.all_pdfs_off)) },
        trailingContent = { if (!granted) Button(onClick = request) { Text(stringResource(R.string.allow_access)) } },
    )
}

@Composable
private fun SectionTitle(text: String) = Text(
    text,
    Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleSmall,
    color = MaterialTheme.colorScheme.primary,
)

/** "primary:Download/Libros" → "Download/Libros"; archivos sueltos → su nombre. */
private fun sourceLabel(ctx: Context, uri: Uri): String =
    if (DocumentsContract.isTreeUri(uri)) DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifEmpty { "/" }
    else displayName(ctx.contentResolver, uri) ?: uri.lastPathSegment.orEmpty()
