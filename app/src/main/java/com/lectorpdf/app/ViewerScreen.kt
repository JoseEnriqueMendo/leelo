package com.lectorpdf.app

import java.io.File
import androidx.compose.animation.core.animate
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlin.math.abs
import kotlin.math.max
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.derivedStateOf
import android.graphics.Bitmap
import android.net.Uri
import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.delay
import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Done
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.graphics.BlendMode
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Una coincidencia: página y rectángulos en fracciones 0..1 de la página. */
data class Hit(val page: Int, val rects: List<Rect>)

private const val MAX_ZOOM = 5f
private const val MIN_ZOOM = 0.5f // alejar: varias páginas a la vista
private const val MAX_RENDER_PX = 2048 // ~24 MB por página; con más zoom se escala (algo borroso)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewerScreen(uri: Uri, onBack: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    // Mientras se guarda en el PDF el renderer se cierra (no leer un archivo a medio escribir) y luego se reabre.
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var docVersion by remember { mutableIntStateOf(0) }
    // PDF con contraseña: PdfRenderer no los abre, así que se lee una copia descifrada en caché (se borra al salir).
    var password by remember(uri) { mutableStateOf<String?>(null) }
    var unlocked by remember(uri) { mutableStateOf<Uri?>(null) }
    val docResult = remember(uri, docVersion, saving, unlocked) {
        if (saving) Result.failure(IllegalStateException()) else runCatching { PdfDoc(cr, unlocked ?: uri) }
    }
    val doc = docResult.getOrNull()
    val needsPassword = !saving && unlocked == null && docResult.exceptionOrNull() is SecurityException
    DisposableEffect(doc) { onDispose { doc?.close() } }
    DisposableEffect(uri) { onDispose { File(context.cacheDir, "unlocked.pdf").delete() } }
    var passwordError by remember { mutableStateOf(false) }
    var lockSheet by remember { mutableStateOf(false) }
    fun tryPassword(pwd: String) {
        scope.launch {
            val u = withContext(Dispatchers.IO) { runCatching { unlockToCache(context, uri, pwd) }.getOrNull() }
            if (u == null) passwordError = true else { passwordError = false; password = pwd; unlocked = u; docVersion++ }
        }
    }
    val title = remember(uri) { displayName(cr, uri) ?: "" }

    // Continuar donde lo dejé.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = remember(uri) { Library.lastPage(context, uri) })
    val page by remember { derivedStateOf { listState.firstVisibleItemIndex } } // recompone solo al cambiar de página
    LaunchedEffect(uri) { if (doc != null) Library.markOpened(context, uri) }
    LaunchedEffect(page) { if (doc != null) Library.setLastPage(context, uri, page) }

    var fav by remember(uri) { mutableStateOf(Library.isFavorite(context, uri)) }
    var jumping by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(context.loadReadingMode()) }
    var pageButtons by remember { mutableStateOf(context.loadPageButtons()) }
    var horizontal by remember { mutableStateOf(context.loadHorizontal()) }
    // Girar la pantalla como si giraras el teléfono (aunque la rotación automática esté apagada). Solo en el lector.
    var landscape by remember { mutableStateOf(context.loadLandscape()) }
    val activity = context as? Activity
    DisposableEffect(landscape) {
        activity?.requestedOrientation =
            if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    // Un solo PdfText (PdfBox) para voz, búsqueda y subrayado; se abre la primera vez que hace falta.
    val text = remember(uri, unlocked) { lazy { PdfText(cr, unlocked ?: uri) } }
    DisposableEffect(text) { onDispose { if (text.isInitialized()) runCatching { text.value.close() } } }

    // Subrayados: se guardan en la app al instante (no se modifica el PDF).
    val highlights = remember(uri) { mutableStateListOf<Highlight>().apply { addAll(Library.highlights(context, uri)) } }
    fun saveHighlights() = Library.setHighlights(context, uri, highlights.toList())
    var marking by remember { mutableStateOf(false) }
    var toRemove by remember { mutableStateOf<Highlight?>(null) }
    var listOpen by remember { mutableStateOf(false) }
    var confirmSave by remember { mutableStateOf(false) }
    BackHandler(marking) { marking = false }
    /** Escribe en el archivo (añadir y/o quitar subrayados) con el renderer cerrado; `onOk` actualiza la lista. */
    fun editPdf(add: List<Highlight>, remove: List<Highlight>, okMsg: Int, onOk: () -> Unit) {
        scope.launch {
            saving = true
            withFrameNanos { }; withFrameNanos { } // deja que se cierre el renderer antes de escribir
            val result = withContext(Dispatchers.IO) {
                runCatching { updatePdfHighlights(context, uri, password, add, remove); password?.let { unlocked = unlockToCache(context, uri, it) } }
            }
            if (result.isSuccess) {
                onOk(); saveHighlights(); toast(context, okMsg)
            } else {
                toast(context, if (result.exceptionOrNull() is SecurityException) R.string.save_no_permission else R.string.save_error)
            }
            saving = false
            docVersion++
        }
    }
    fun changePassword(newPassword: String?) {
        scope.launch {
            saving = true
            withFrameNanos { }; withFrameNanos { }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    setPdfPassword(context, uri, password, newPassword)
                    newPassword?.let { unlockToCache(context, uri, it) }
                }
            }
            result.onSuccess { u -> password = newPassword; unlocked = u; toast(context, if (newPassword != null) R.string.locked_ok else R.string.unlocked_ok) }
                .onFailure { toast(context, if (it is SecurityException) R.string.save_no_permission else R.string.save_error) }
            saving = false
            docVersion++
        }
    }
    fun saveToPdf() {
        val pending = highlights.filter { !it.saved }
        editPdf(pending, emptyList(), R.string.saved_to_pdf) { highlights.replaceAll { if (it in pending) it.copy(saved = true) else it } }
    }
    /** Si está guardado en el PDF, se quita también del archivo (si no, volvería a aparecer al reabrirlo). */
    fun removeHighlight(h: Highlight) {
        if (h.saved) editPdf(emptyList(), listOf(h), R.string.removed_from_pdf) { highlights.remove(h) }
        else { highlights.remove(h); saveHighlights() }
    }
    // Al abrir: mostrar los subrayados que ya tiene el archivo (hechos en Leelo o en otras apps).
    LaunchedEffect(uri, unlocked) {
        val inFile = withContext(Dispatchers.IO) { runCatching { text.value.pdfHighlights() }.getOrDefault(emptyList()) }
        val missing = inFile.filter { f -> highlights.none { sameHighlight(it, f) } }
        if (missing.isNotEmpty()) { highlights += missing; saveHighlights() }
    }

    // Lectura en voz alta: desde la página actual hasta el final, pasando de página sola.
    val speaker = remember { Speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    var reading by remember { mutableStateOf<Job?>(null) }
    var readingPage by remember { mutableIntStateOf(0) }
    fun startReading(d: PdfDoc) {
        reading = scope.launch {
            try {
                if (!speaker.available()) { toast(context, R.string.no_tts); return@launch }
                var spoken = 0
                withContext(Dispatchers.IO) { text.value }.let { text ->
                    for (p in page until d.pageCount) {
                        readingPage = p
                        listState.animateScrollToItem(p)
                        val t = withContext(Dispatchers.IO) { text.page(p) }
                        if (t.isBlank()) continue // ilustración o página en blanco
                        speaker.say(t)
                        spoken++
                    }
                }
                if (spoken == 0) toast(context, R.string.no_text)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, R.string.no_text)
            } finally {
                reading = null
            }
        }
    }

    // Búsqueda: empieza en la página actual y da la vuelta, así el primer resultado aparece cerca de donde lees.
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf<String?>(null) } // última búsqueda lanzada
    val hits = remember { mutableStateListOf<Hit>() }
    var hitIndex by remember { mutableIntStateOf(-1) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var searchProgress by remember { mutableIntStateOf(0) }
    fun goToHit(i: Int) {
        hitIndex = i
        scope.launch { listState.animateScrollToItem(hits[i].page) }
    }
    fun runSearch(d: PdfDoc) {
        searchJob?.cancel(); hits.clear(); hitIndex = -1
        val q = query.trim()
        searched = q.ifEmpty { null }
        if (q.isEmpty()) return
        searchJob = scope.launch {
            try {
                withContext(Dispatchers.IO) { text.value }.let { text ->
                    val start = page
                    for (k in 0 until d.pageCount) {
                        val p = (start + k) % d.pageCount
                        searchProgress = k + 1
                        withContext(Dispatchers.IO) { text.find(p, q) }.forEach { hits += Hit(p, it) }
                        if (hitIndex < 0 && hits.isNotEmpty()) goToHit(0)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, R.string.no_text)
            } finally {
                searchJob = null
            }
        }
    }
    fun closeSearch() { searchJob?.cancel(); searchOpen = false; query = ""; searched = null; hits.clear(); hitIndex = -1 }
    BackHandler(searchOpen) { closeSearch() }

    // Cabecera y barra inferior: un toque en la página las muestra u oculta (no se van solas).
    // En horizontal se ocultan al girar (pantalla completa) y vuelven al girar a vertical.
    // Nunca se ocultan con TalkBack (quien no ve la pantalla no podría encontrarlas) ni mientras se busca, subraya o usa el menú.
    val talkBack = remember {
        (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled
    }
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var barsVisible by remember { mutableStateOf(!isLandscape) }
    // Un solo estado (no remember(isLandscape)): el gesto de toque guarda la referencia y dejaría de funcionar al girar.
    LaunchedEffect(isLandscape) { barsVisible = !isLandscape }
    // Barras bajas como el original (cabecera ~56dp sin título; barra inferior ~44dp con icono sobre texto).
    val topBarH = if (isLandscape) 48.dp else 56.dp
    val bottomBarH = 48.dp
    val keepBars = talkBack || searchOpen || marking || menu || doc == null || saving || lockSheet
    val showBars = barsVisible || keepBars
    val window = activity?.window
    LaunchedEffect(showBars) {
        val w = window ?: return@LaunchedEffect
        val bars = WindowCompat.getInsetsController(w, w.decorView)
        if (showBars) bars.show(WindowInsetsCompat.Type.systemBars())
        else {
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(Unit) {
        onDispose { window?.let { WindowCompat.getInsetsController(it, it.decorView).show(WindowInsetsCompat.Type.systemBars()) } }
    }

    Scaffold(
        // La cabecera se dibuja encima de la página (no la empuja): al ocultarse, el texto no salta.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            AnimatedVisibility(
                visible = showBars,
                enter = slideInVertically(tween(200)) { -it },
                exit = slideOutVertically(tween(200)) { -it },
            ) {
            TopAppBar(
                title = {
                    if (searchOpen && doc != null) SearchField(query, R.string.search_in_pdf, onSearch = { runSearch(doc) }) { query = it }
                    // Como el original: dentro de la lectura no se muestra el nombre del archivo (está en la hoja de opciones).
                },
                navigationIcon = {
                    if (searchOpen) IconButton(onClick = { closeSearch() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_search))
                    } else IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (doc != null && searchOpen) {
                        IconButton(onClick = { runSearch(doc) }) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
                    } else if (doc != null) {
                        IconButton(onClick = { searchOpen = true }) { Icon(Icons.Default.Search, stringResource(R.string.search_in_pdf)) }
                        // Acceso rápido: oscuro ↔ normal (sepia sigue en el menú).
                        val dark = mode == ReadingMode.DARK
                        IconButton(onClick = {
                            mode = if (dark) ReadingMode.NORMAL else ReadingMode.DARK; context.saveReadingMode(mode)
                        }) {
                            Icon(if (dark) LeeloIcons.Sun else LeeloIcons.Moon, stringResource(if (dark) R.string.dark_mode_off else R.string.dark_mode_on))
                        }
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.reading_options)) }
                    }
                },
                expandedHeight = topBarH,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ViewerBar, titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                ),
            )
            }
        },
        bottomBar = {
            val showResults = searchOpen && searched != null
            if (doc != null && (reading != null || pageButtons || showResults || marking)) Surface(tonalElevation = 3.dp) {
                Column(Modifier.navigationBarsPadding().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (marking) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.highlight_hint), Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Button(onClick = { marking = false }) { Text(stringResource(R.string.done)) }
                    }
                    if (showResults) Row(verticalAlignment = Alignment.CenterVertically) {
                        val status = when {
                            hits.isEmpty() && searchJob != null -> stringResource(R.string.searching, searchProgress, doc.pageCount)
                            hits.isEmpty() -> stringResource(R.string.no_matches)
                            searchJob != null -> stringResource(R.string.match_of_searching, hitIndex + 1, hits.size)
                            else -> stringResource(R.string.match_of, hitIndex + 1, hits.size)
                        }
                        Text(
                            status, Modifier.weight(1f).padding(start = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        IconButton(onClick = { goToHit((hitIndex - 1 + hits.size) % hits.size) }, enabled = hits.size > 1) {
                            Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.previous_match))
                        }
                        IconButton(onClick = { goToHit((hitIndex + 1) % hits.size) }, enabled = hits.size > 1) {
                            Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.next_match))
                        }
                        // Camino accesible (TalkBack): subrayar sin arrastrar el dedo.
                        IconButton(onClick = {
                            val h = hits[hitIndex]
                            if (highlights.none { it.page == h.page && it.rects == h.rects }) {
                                highlights += Highlight(h.page, h.rects, searched.orEmpty()); saveHighlights()
                            }
                            toast(context, R.string.highlighted)
                        }, enabled = hitIndex >= 0) { Icon(Icons.Default.Edit, stringResource(R.string.highlight_result)) }
                    }
                    if (reading != null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.reading_page, readingPage + 1), Modifier.weight(1f).padding(start = 8.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Button(onClick = { reading?.cancel() }) {
                            Icon(Icons.Default.Close, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.stop))
                        }
                    }
                    if (pageButtons) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val big = Modifier.weight(1f).heightIn(min = 64.dp)
                        FilledTonalButton(
                            onClick = { scope.launch { listState.animateScrollToItem((page - 1).coerceAtLeast(0)) } },
                            enabled = page > 0, modifier = big,
                        ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, null); Text(stringResource(R.string.previous)) }
                        FilledTonalButton(
                            onClick = { scope.launch { listState.animateScrollToItem(page + 1) } },
                            enabled = page < doc.pageCount - 1, modifier = big,
                        ) { Text(stringResource(R.string.next)); Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) }
                    }
                }
            }
        },
    ) { pad ->
        if (saving) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(); Spacer(Modifier.height(12.dp)); Text(stringResource(R.string.saving))
                }
            }
            return@Scaffold
        }
        if (doc == null) {
            if (!needsPassword) Box(Modifier.padding(pad)) { Message(stringResource(R.string.open_error)) }
            return@Scaffold
        }
        Box(Modifier.fillMaxSize()) {
        ZoomablePages(
            doc, listState, mode, horizontal, hits, hits.getOrNull(hitIndex), highlights, marking,
            loadText = { i -> withContext(Dispatchers.IO) { runCatching { text.value.pageText(i) }.getOrNull() } },
            onAdd = { highlights += it; saveHighlights() },
            onTapHighlight = { toRemove = it },
            onTapPage = { barsVisible = !barsVisible },
            modifier = Modifier.padding(bottom = pad.calculateBottomPadding()),
            topInset = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding() + topBarH, // fijo: el texto no salta al ocultar las barras
        )
            // Pestaña con el número de página pegada al borde derecho: tocarla abre "Ir a la página" y
            // arrastrarla recorre el documento (su altura en la pista = progreso de lectura).
            val indicatorDesc = stringResource(R.string.page_indicator_desc, page + 1, doc.pageCount)
            val chipTop by animateDpAsState(if (showBars) topBarH else 0.dp, tween(200), label = "chipTop")
            val chipBottom by animateDpAsState(
                if (showBars && !searchOpen && !marking) bottomBarH else 0.dp, tween(200), label = "chipBottom",
            )
            var dragging by remember { mutableStateOf(false) }
            var dragFraction by remember { mutableFloatStateOf(0f) }
            val progress by remember(doc) {
                derivedStateOf {
                    val first = listState.layoutInfo.visibleItemsInfo.firstOrNull()
                    val within = if (first == null || first.size == 0) 0f else (-first.offset).toFloat() / first.size
                    ((listState.firstVisibleItemIndex + within.coerceIn(0f, 1f)) / (doc.pageCount - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                }
            }
            // Se oculta 2 s después de dejar de moverse (salvo con las barras visibles o TalkBack).
            var chipVisible by remember { mutableStateOf(true) }
            LaunchedEffect(listState.isScrollInProgress, dragging, showBars) {
                if (listState.isScrollInProgress || dragging || showBars) chipVisible = true
                else { delay(2000); chipVisible = false }
            }
            val darkPage = mode == ReadingMode.DARK
            BoxWithConstraints(
                Modifier.align(Alignment.TopEnd).fillMaxHeight()
                    .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
                    .padding(top = chipTop + 8.dp, bottom = pad.calculateBottomPadding() + chipBottom + 8.dp),
            ) {
                val chipH = 32.dp
                val trackPx = with(LocalDensity.current) { (maxHeight - chipH).toPx() }.coerceAtLeast(1f)
                val shown = if (dragging) dragFraction else progress
                AnimatedVisibility(
                    visible = chipVisible || talkBack, enter = fadeIn(), exit = fadeOut(),
                    modifier = Modifier.offset { IntOffset(0, (shown * trackPx).roundToInt()) },
                ) {
                    Surface(
                        onClick = { jumping = true },
                        shape = RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50),
                        color = if (darkPage) Color(0xFF2E2E2E) else Color(0xFFF2F2F2),
                        contentColor = if (darkPage) Color.White else Color(0xFF212121),
                        border = BorderStroke(1.dp, if (darkPage) Color(0xFF3A3A3A) else Color(0xFFE0E0E0)),
                        shadowElevation = if (dragging) 4.dp else 0.dp,
                        modifier = Modifier.offset(x = 1.dp) // el borde derecho queda fuera de la pantalla
                            .height(chipH).widthIn(min = 44.dp)
                            .pointerInput(doc) {
                                detectVerticalDragGestures(
                                    onDragStart = { dragFraction = progress; dragging = true },
                                    onDragEnd = { dragging = false },
                                    onDragCancel = { dragging = false },
                                ) { change, dy ->
                                    change.consume()
                                    dragFraction = (dragFraction + dy / trackPx).coerceIn(0f, 1f)
                                    val target = (dragFraction * (doc.pageCount - 1)).roundToInt()
                                    if (target != listState.firstVisibleItemIndex) scope.launch { listState.scrollToItem(target) }
                                }
                            }
                            .semantics { contentDescription = indicatorDesc },
                    ) {
                        Box(Modifier.padding(start = 14.dp, end = 12.dp), contentAlignment = Alignment.Center) {
                            Text("${page + 1}", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            // Barra de acciones inferior: se desliza junto con la cabecera, encima de la página (no la empuja).
            AnimatedVisibility(
                visible = showBars && !searchOpen && !marking,
                enter = slideInVertically(tween(200)) { it },
                exit = slideOutVertically(tween(200)) { it },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = pad.calculateBottomPadding()),
            ) {
                val sepia = mode == ReadingMode.SEPIA
                Row(
                    Modifier.fillMaxWidth().background(ViewerBottomBar)
                        // En horizontal llega hasta el borde (como el original): la barra de gestos queda encima.
                        .then(if (pad.calculateBottomPadding() == 0.dp && !isLandscape) Modifier.navigationBarsPadding() else Modifier),
                ) {
                    val locked = password != null
                    BarAction(if (locked) Icons.Default.Lock else LeeloIcons.LockOpen, stringResource(if (locked) R.string.bar_unlock else R.string.bar_lock), active = locked) {
                        lockSheet = true
                    }
                    BarAction(LeeloIcons.Rotate, stringResource(if (landscape) R.string.bar_vertical else R.string.bar_horizontal)) {
                        landscape = !landscape; context.saveLandscape(landscape)
                    }
                    BarAction(LeeloIcons.Eye, stringResource(R.string.bar_sepia), active = sepia) {
                        mode = if (sepia) ReadingMode.NORMAL else ReadingMode.SEPIA; context.saveReadingMode(mode)
                    }
                    BarAction(Icons.AutoMirrored.Filled.List, stringResource(R.string.highlights)) { listOpen = true }
                    BarAction(
                        if (reading != null) Icons.Default.Close else Icons.Default.PlayArrow,
                        stringResource(if (reading != null) R.string.stop else R.string.bar_listen), active = reading != null,
                    ) { reading?.cancel() ?: startReading(doc) }
                }
            }
        }
    }

    // Opciones de lectura en una hoja inferior (solo las que Leelo ya tenía en el menú).
    if (menu && doc != null) ModalBottomSheet(onDismissRequest = { menu = false }) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { fav = !fav; Library.setFavorite(context, uri, fav) }) {
                    Icon(
                        if (fav) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        stringResource(if (fav) R.string.remove_favorite else R.string.add_favorite),
                        tint = if (fav) BrandRed else LocalContentColor.current,
                    )
                }
            }
            // Opción elegida como píldora clara sobre fondo oscuro (invertido en tema claro).
            val segColors = SegmentedButtonDefaults.colors(
                activeContainerColor = MaterialTheme.colorScheme.onSurface, activeContentColor = MaterialTheme.colorScheme.surface,
                inactiveContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                activeBorderColor = Color.Transparent, inactiveBorderColor = Color.Transparent,
            )
            // Dirección para pasar páginas: vertical (scroll) u horizontal (deslizar).
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to R.string.bar_vertical, true to R.string.bar_horizontal).forEachIndexed { i, (h, label) ->
                    SegmentedButton(
                        selected = horizontal == h,
                        onClick = {
                            if (horizontal != h) {
                                horizontal = h; context.saveHorizontal(h)
                                val keep = page
                                scope.launch { listState.scrollToItem(keep) }
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(i, 2),
                        colors = segColors, icon = {},
                    ) { Text(stringResource(label)) }
                }
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                ReadingMode.entries.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = mode == m,
                        onClick = { mode = m; context.saveReadingMode(m) },
                        shape = SegmentedButtonDefaults.itemShape(i, ReadingMode.entries.size),
                        colors = segColors, icon = {},
                    ) { Text(stringResource(m.label), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
        }
        SheetRow(Icons.Default.Edit, stringResource(R.string.highlight_mode)) { menu = false; marking = true; closeSearch() }
        SheetRow(Icons.AutoMirrored.Filled.List, stringResource(R.string.highlights_count, highlights.size)) { menu = false; listOpen = true }
        SheetRow(Icons.Default.Done, stringResource(R.string.save_to_pdf), enabled = highlights.any { !it.saved }) {
            menu = false; confirmSave = true
        }
        SheetRow(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.page_buttons), checked = pageButtons) {
            pageButtons = !pageButtons; context.savePageButtons(pageButtons)
        }
        Spacer(Modifier.navigationBarsPadding())
    }

    if (needsPassword) PasswordSheet(
        stringResource(R.string.locked_title), title, stringResource(R.string.open), passwordError, onDismiss = onBack, onConfirm = ::tryPassword,
    )
    if (lockSheet && doc != null) {
        val locked = password != null
        PasswordSheet(
            stringResource(if (locked) R.string.unlock_title else R.string.lock_title), title,
            stringResource(if (locked) R.string.unlock_it else R.string.lock_it), passwordError,
            onDismiss = { lockSheet = false; passwordError = false },
        ) { pwd ->
            if (locked && pwd != password) passwordError = true // quitarla exige la contraseña actual
            else { lockSheet = false; passwordError = false; changePassword(if (locked) null else pwd) }
        }
    }
    if (jumping && doc != null) JumpDialog(doc.pageCount, onDismiss = { jumping = false }) { n ->
        jumping = false
        scope.launch { listState.scrollToItem(n - 1) }
    }

    toRemove?.let { h ->
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text(stringResource(R.string.remove_highlight_title)) },
            text = {
                Column {
                    Text("“${h.text}”", maxLines = 4, overflow = TextOverflow.Ellipsis)
                    if (h.saved) { Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.saved_in_pdf_note), style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { TextButton(onClick = { toRemove = null; removeHighlight(h) }) { Text(stringResource(R.string.remove)) } },
            dismissButton = { TextButton(onClick = { toRemove = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (confirmSave) AlertDialog(
        onDismissRequest = { confirmSave = false },
        title = { Text(stringResource(R.string.save_confirm_title)) },
        text = { val n = highlights.count { !it.saved }; Text(pluralStringResource(R.plurals.save_confirm_msg, n, n)) },
        confirmButton = { TextButton(onClick = { confirmSave = false; saveToPdf() }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = { confirmSave = false }) { Text(stringResource(R.string.cancel)) } },
    )

    if (listOpen) AlertDialog(
        onDismissRequest = { listOpen = false },
        title = { Text(stringResource(R.string.highlights)) },
        text = {
            if (highlights.isEmpty()) Text(stringResource(R.string.no_highlights))
            else LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(highlights.sortedBy { it.page }) { h ->
                    ListItem(
                        overlineContent = { Text(stringResource(R.string.page_n, h.page + 1)) },
                        headlineContent = { Text(h.text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        trailingContent = {
                            IconButton(onClick = { toRemove = h }) { // confirma; si está en el PDF también se quita del archivo
                                Icon(Icons.Default.Delete, stringResource(R.string.remove_highlight_title))
                            }
                        },
                        modifier = Modifier.clickable { listOpen = false; scope.launch { listState.scrollToItem(h.page) } },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { listOpen = false }) { Text(stringResource(R.string.close)) } },
    )
}

/**
 * Zoom re-maquetando el ancho de las páginas (no con graphicsLayer): así el scroll vertical y
 * horizontal siguen siendo 1:1 con el dedo. Un dedo = scroll; dos dedos = zoom + desplazamiento.
 */
val ViewerBar = Color(0xFF1C1C1C)
val ViewerBottomBar = Color(0xFF2E2E2E)

/** Botón con icono y etiqueta de la barra inferior del lector. */
@Composable
private fun RowScope.BarAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val tint = if (active) BrandRed else Color(0xFFC1C1C1)
    Column(
        Modifier.weight(1f).clickable(onClick = onClick, role = Role.Button).heightIn(min = 48.dp).padding(vertical = 4.dp)
            .semantics { if (active) selected = true },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Hoja para pedir una contraseña (abrir un PDF protegido, bloquearlo o quitarle la contraseña). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PasswordSheet(title: String, fileName: String, confirm: String, error: Boolean, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(fileName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            OutlinedTextField(
                value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.password)) },
                isError = error, supportingText = if (error) { { Text(stringResource(R.string.wrong_password)) } } else null,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (value.isNotEmpty()) onConfirm(value) }),
                trailingIcon = {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(if (visible) LeeloIcons.EyeOff else LeeloIcons.Eye, stringResource(if (visible) R.string.hide_password else R.string.show_password))
                    }
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = onDismiss, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
                Button(
                    onClick = { onConfirm(value) }, enabled = value.isNotEmpty(), modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandRed, contentColor = Color.White),
                ) { Text(confirm) }
            }
        }
    }
}

/** Fila de la hoja de opciones; con `checked` muestra un interruptor. */
@Composable
private fun SheetRow(icon: ImageVector, label: String, enabled: Boolean = true, checked: Boolean? = null, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        leadingContent = { Icon(icon, null) },
        trailingContent = checked?.let { { Switch(checked = it, onCheckedChange = null) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.alpha(if (enabled) 1f else 0.38f).then(
            if (checked != null) Modifier.toggleable(checked, enabled, Role.Switch) { onClick() }
            else Modifier.clickable(enabled, role = Role.Button, onClick = onClick)
        ),
    )
}

@Composable
private fun ZoomablePages(
    doc: PdfDoc, listState: LazyListState, mode: ReadingMode, horizontal: Boolean, hits: List<Hit>, current: Hit?,
    highlights: List<Highlight>, marking: Boolean, loadText: suspend (Int) -> PageText?,
    onAdd: (Highlight) -> Unit, onTapHighlight: (Highlight) -> Unit, onTapPage: () -> Unit, modifier: Modifier,
    topInset: Dp = 0.dp,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(mode.background)) {
        val viewportPx = constraints.maxWidth.toFloat()
        var scale by remember(horizontal) { mutableFloatStateOf(1f) }   // en vivo, durante el gesto
        var settled by remember(horizontal) { mutableFloatStateOf(1f) } // al soltar: se re-renderiza nítido
        val viewportH = maxHeight
        val hScroll = rememberScrollState()
        val zoomScope = rememberCoroutineScope()
        // Porcentaje respecto al tamaño original: aparece al cambiar el zoom y se desvanece al quedarse quieto.
        var showPct by remember { mutableStateOf(false) }
        LaunchedEffect(horizontal) {
            snapshotFlow { scale }.drop(1).collectLatest { showPct = true; delay(1200); showPct = false }
        }

        // ponytail: el ancla horizontal se queda corta en el primer frame (el máximo del scroll se actualiza tras maquetar).
        fun zoomTo(target: Float, focus: Offset) {
            val s = target.coerceIn(MIN_ZOOM, MAX_ZOOM)
            val ratio = s / scale
            if (ratio == 1f) return
            scale = s
            if (horizontal) {
                listState.dispatchRawDelta((listState.firstVisibleItemScrollOffset + focus.x) * (ratio - 1))
            } else {
                listState.dispatchRawDelta((listState.firstVisibleItemScrollOffset + focus.y) * (ratio - 1))
                hScroll.dispatchRawDelta((hScroll.value + focus.x) * (ratio - 1))
            }
        }

        val pageWidth = with(LocalDensity.current) { (viewportPx * scale).toDp() }
        val listWidth = with(LocalDensity.current) { (viewportPx * max(scale, 1f)).toDp() } // alejado: páginas centradas
        val renderPx = (viewportPx * settled).toInt().coerceIn(1, MAX_RENDER_PX)

        Box(
            Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            // Pase Initial: los dos dedos se atrapan antes de que el LazyColumn los use para scroll.
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.changes.count { it.pressed } >= 2) {
                                zoomTo(scale * event.calculateZoom(), event.calculateCentroid())
                                val pan = event.calculatePan()
                                if (horizontal) listState.dispatchRawDelta(-pan.x)
                                else { listState.dispatchRawDelta(-pan.y); hScroll.dispatchRawDelta(-pan.x) }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        settled = scale
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onTapPage() }, // un toque muestra u oculta la cabecera
                        // Como el original: 100% → 200% → 300% → 100% (alejado, vuelve a 100%).
                        onDoubleTap = { p ->
                            val target = when { scale < 0.99f -> 1f; scale < 1.95f -> 2f; scale < 2.95f -> 3f; else -> 1f }
                            zoomScope.launch { animate(scale, target, animationSpec = tween(250)) { v, _ -> zoomTo(v, p) }; settled = scale }
                        },
                    )
                }
                // subrayando: un dedo marca, dos se mueven
                .then(if (horizontal) Modifier else Modifier.horizontalScroll(hScroll, enabled = scale > 1f && !marking)),
        ) {
            val snap = rememberSnapFlingBehavior(listState)
            if (horizontal) LazyRow(
                // Página a página: sin zoom encaja en cada página al deslizar; con zoom el desplazamiento es libre.
                state = listState,
                userScrollEnabled = !marking,
                flingBehavior = if (scale == 1f) snap else ScrollableDefaults.flingBehavior(),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(doc.pageCount) { i ->
                    Box(Modifier.width(pageWidth).fillParentMaxHeight().verticalScroll(rememberScrollState(), enabled = !marking)) {
                        Box(Modifier.fillMaxWidth().heightIn(min = viewportH).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                            PageImage(
                                doc, i, renderPx, mode, hits.filter { it.page == i }, current,
                                highlights.filter { it.page == i }, marking, loadText, onAdd, onTapHighlight,
                            )
                        }
                    }
                }
            } else LazyColumn(
                state = listState,
                userScrollEnabled = !marking,
                modifier = Modifier.width(listWidth).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                // La primera página empieza bajo la cabecera; luego la cabecera flota encima sin mover el texto.
                contentPadding = PaddingValues(top = topInset, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(doc.pageCount) { i ->
                    Box(Modifier.width(pageWidth)) {
                        PageImage(
                            doc, i, renderPx, mode, hits.filter { it.page == i }, current,
                            highlights.filter { it.page == i }, marking, loadText, onAdd, onTapHighlight,
                        )
                    }
                }
            }
        }
        val pct = (scale * 100).roundToInt()
        AnimatedVisibility(
            showPct, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 72.dp),
            enter = fadeIn(), exit = fadeOut(),
        ) {
            val desc = stringResource(R.string.zoom_level, pct)
            Text(
                "$pct%", color = Color.White, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.background(Color(0xCC5F5F5F), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp)
                    .semantics { contentDescription = desc; liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun PageImage(
    doc: PdfDoc, index: Int, widthPx: Int, mode: ReadingMode, hits: List<Hit>, current: Hit?,
    highlights: List<Highlight>, marking: Boolean, loadText: suspend (Int) -> PageText?,
    onAdd: (Highlight) -> Unit, onTapHighlight: (Highlight) -> Unit,
) {
    val context = LocalContext.current
    // Texto con posiciones: solo se carga al entrar en modo subrayar.
    var pageText by remember(index) { mutableStateOf<PageText?>(null) }
    LaunchedEffect(marking, index) {
        if (marking && pageText == null) {
            pageText = loadText(index)
            if (pageText?.boxes?.all { it == null } != false) toast(context, R.string.highlight_no_text)
        }
    }
    var selStart by remember { mutableStateOf<Int?>(null) }
    var selEnd by remember { mutableStateOf<Int?>(null) }
    var downAt by remember { mutableStateOf(Offset.Zero) }
    val pt = pageText
    val a = selStart
    val z = selEnd
    val selection = if (pt != null && a != null && z != null) pt.rectsFor(minOf(a, z)..maxOf(a, z)) else emptyList()
    val gestures = if (marking && pt != null) Modifier
        .pointerInput(pt, highlights) {
            detectTapGestures(onTap = { o ->
                val f = Offset(o.x / size.width, o.y / size.height)
                highlights.firstOrNull { h -> h.rects.any { it.contains(f) } }?.let(onTapHighlight)
            })
        }
        // detectDragGestures avisa al superar el umbral de arrastre (unos mm después del toque):
        // se guarda dónde bajó el dedo para que el subrayado empiece justo ahí.
        .pointerInput(pt) {
            awaitEachGesture { downAt = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position }
        }
        .pointerInput(pt) {
            fun at(o: Offset) = nearestChar(pt.boxes, Offset(o.x / size.width, o.y / size.height))
            detectDragGestures(
                onDragStart = { selStart = at(downAt); selEnd = selStart },
                onDrag = { c, _ -> c.consume(); selEnd = at(c.position) },
                onDragEnd = {
                    val s0 = selStart
                    val s1 = selEnd
                    if (s0 != null && s1 != null) {
                        val r = minOf(s0, s1)..maxOf(s0, s1)
                        val t = pt.text.substring(r).trim()
                        if (t.isNotEmpty()) onAdd(Highlight(index, pt.rectsFor(r), t))
                    }
                    selStart = null; selEnd = null
                },
                onDragCancel = { selStart = null; selEnd = null },
            )
        } else Modifier

    // Se conserva el bitmap anterior mientras se re-renderiza con otro zoom (sin parpadeo).
    // Vive solo mientras la página está en pantalla (LazyColumn descarta el resto).
    var bitmap by remember(doc, index) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(doc, index, widthPx) { bitmap = withContext(Dispatchers.IO) { doc.render(index, widthPx) } ?: bitmap }
    val desc = stringResource(R.string.page_n, index + 1)
    val b = bitmap
    if (b == null) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(1 / 1.414f).background(Color.White).semantics { contentDescription = desc },
            contentAlignment = Alignment.Center,
        ) { CircularProgressIndicator() }
    } else {
        Image(
            b.asImageBitmap(), desc,
            Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height).then(gestures).drawWithContent {
                drawContent() // lo que se dibuja encima no lo afecta el filtro del modo de lectura
                fun mark(r: Rect, c: Color, blend: BlendMode = BlendMode.SrcOver) = drawRect(
                    c, Offset(r.left * size.width, r.top * size.height), Size(r.width * size.width, r.height * size.height), blendMode = blend,
                )
                // Amarillo "resaltador": en página clara se multiplica (el texto sigue negro); en modo oscuro, translúcido.
                val dark = mode == ReadingMode.DARK
                for (h in highlights) for (r in h.rects) {
                    if (dark) mark(r, Color(0x66FFEB3B)) else mark(r, Color(0xFFFFEB3B), BlendMode.Multiply)
                }
                for (r in selection) mark(r, Color(0x99FFEB3B))
                // Búsqueda en azul (la actual en naranja) para no confundirla con los subrayados.
                for (h in hits) for (r in h.rects) mark(r, if (h == current) Color(0x99FF9800) else Color(0x5539A0FF))
            },
            colorFilter = mode.filter,
        )
    }
}

@Composable
private fun JumpDialog(pageCount: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val n = text.toIntOrNull()?.takeIf { it in 1..pageCount }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.go_to_page)) },
        text = {
            OutlinedTextField(
                text, { text = it.filter(Char::isDigit).take(6) }, singleLine = true,
                label = { Text(stringResource(R.string.page_range, pageCount)) },
                isError = text.isNotEmpty() && n == null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            )
        },
        confirmButton = { TextButton(onClick = { n?.let(onGo) }, enabled = n != null) { Text(stringResource(R.string.go)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
