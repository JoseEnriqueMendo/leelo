package com.lectorpdf.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.Date

private var lastScan: List<PdfFile>? = null

private val tabs = listOf(
    R.string.tab_documents to Icons.Default.Home,
    R.string.tab_recent to Icons.Default.DateRange,
    R.string.tab_favorites to Icons.Default.Favorite,
    R.string.tab_settings to Icons.Default.Settings,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (Uri) -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Se muestra la última lista al instante y se re-escanea en segundo plano.
    var files by remember { mutableStateOf(lastScan) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { files = withContext(Dispatchers.IO) { loadAll(context) }.also { lastScan = it } }
    // Al volver a la app (p. ej. tras dar el permiso o descargar un PDF) la lista se actualiza sola.
    var hasAccess by remember { mutableStateOf(hasAllFilesAccess(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { hasAccess = hasAllFilesAccess(context); reload++ } }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val requestAccess = rememberAllFilesAccess { hasAccess = true; reload++ }

    // Recientes / Favoritos: uris guardadas → archivos que siguen existiendo.
    var libVersion by remember { mutableIntStateOf(0) }
    var tabFiles by remember { mutableStateOf<List<PdfFile>?>(null) }
    LaunchedEffect(tab, files, libVersion) {
        val all = files ?: return@LaunchedEffect
        tabFiles = when (tab) {
            1 -> withContext(Dispatchers.IO) { resolve(cr, Library.recents(context), all) }
            2 -> withContext(Dispatchers.IO) { resolve(cr, Library.favorites(context), all) }
            else -> all
        }
    }
    val onChanged: () -> Unit = { libVersion++; reload++ }

    var sort by remember { mutableStateOf(context.loadSort()) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var preview by remember { mutableStateOf<PdfFile?>(null) }
    // Filtro por tipo (Todos, PDF, Word…): -1 = todos; se guarda el índice para sobrevivir a girar la pantalla.
    var filterIdx by rememberSaveable { mutableIntStateOf(-1) }
    val filter = DocType.entries.getOrNull(filterIdx)
    val shown = remember(tabFiles, sort, query, tab, filter) {
        tabFiles?.filter { matchesQuery(it.name, query) && (filter == null || it.type == filter) }
            ?.let { if (tab == 1) it else it.sortedWith(sort.comparator) } // Recientes: siempre por fecha de apertura
    }
    BackHandler(searching) { searching = false; query = "" }
    // Al cambiar orden, búsqueda o pestaña se vuelve arriba. Se hace *después* de que cambie la lista:
    // con claves, LazyColumn mantiene a la vista el archivo que se veía y anularía un scroll previo.
    // `lastView` se inicializa con el estado actual, así al volver del lector no salta arriba.
    val listState = rememberLazyListState()
    var lastView by remember { mutableStateOf(listOf(sort, query, tab, filter)) }
    LaunchedEffect(shown) {
        val now = listOf(sort, query, tab, filter)
        if (now != lastView) { lastView = now; listState.scrollToItem(0) }
    }

    Scaffold(
        topBar = {
          Column {
            TopAppBar(
                title = {
                    if (searching) SearchField(query) { query = it }
                    else Text(stringResource(if (tab == 3) R.string.tab_settings else R.string.app_name))
                },
                navigationIcon = {
                    if (searching) IconButton(onClick = { searching = false; query = "" }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close_search))
                    }
                },
                actions = {
                    if (tab != 3) {
                        if (!searching) IconButton(onClick = { searching = true }) {
                            Icon(Icons.Default.Search, stringResource(R.string.search))
                        }
                        if (tab != 1) SortMenu(sort) { sort = it; context.saveSort(it) }
                    }
                },
                colors = redBarColors(),
            )
            if (tab != 3) FilterTabs(filterIdx) { filterIdx = it }
          }
        },
        bottomBar = {
            NavigationBar {
                // Pestaña activa en rojo (icono y texto), sin la píldora de Material.
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = BrandRed, selectedTextColor = BrandRed, indicatorColor = Color.Transparent,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                    unselectedTextColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                )
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i; searching = false; query = "" },
                        icon = { Icon(icon, contentDescription = null) }, // la etiqueta ya lo describe
                        label = { Text(stringResource(label)) },
                        colors = navColors,
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                tab == 3 -> SettingsScreen(onSourcesChanged = { reload++ })
                shown == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                tabFiles.isNullOrEmpty() && tab == 0 && !hasAccess -> Message(stringResource(R.string.access_hint)) {
                    Button(onClick = requestAccess) { Text(stringResource(R.string.allow_access)) }
                    TextButton(onClick = { tab = 3 }) { Text(stringResource(R.string.or_choose_folders)) }
                }
                tabFiles.isNullOrEmpty() && tab == 0 -> Message(stringResource(R.string.no_docs_found))
                tabFiles.isNullOrEmpty() -> Message(stringResource(if (tab == 1) R.string.empty_recent else R.string.empty_favorites))
                shown.isEmpty() -> Message(stringResource(R.string.no_results, query))
                else -> LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 8.dp)) {
                    // Con solo carpetas, invitar a ver todos los PDF (así aparecen solas las descargas).
                    if (tab == 0 && !hasAccess) item(key = "access") {
                        Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(R.string.access_banner), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = requestAccess) { Text(stringResource(R.string.allow_access)) }
                            }
                        }
                    }
                    items(shown, key = { it.uri.toString() }) { f ->
                        FileRow(f, onOpen = { onOpen(f.uri) }, onPreview = { preview = f }, onChanged = onChanged)
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    preview?.let { f -> PreviewSheet(f, onDismiss = { preview = null }, onOpen = { preview = null; onOpen(f.uri) }) }
}

@Composable
fun SearchField(query: String, hint: Int = R.string.search_hint, onSearch: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    val white = Color.White
    TextField(
        value = query, onValueChange = onChange, singleLine = true,
        placeholder = { Text(stringResource(hint)) },
        keyboardOptions = KeyboardOptions(imeAction = if (onSearch != null) ImeAction.Search else ImeAction.Done),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); onSearch?.invoke() }), // deja ver los resultados
        trailingIcon = {
            if (query.isNotEmpty()) IconButton(onClick = { onChange("") }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
        },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
            focusedTextColor = white, unfocusedTextColor = white, cursorColor = white,
            focusedIndicatorColor = white, unfocusedIndicatorColor = white.copy(alpha = .6f),
            focusedPlaceholderColor = white.copy(alpha = .75f), unfocusedPlaceholderColor = white.copy(alpha = .75f),
            focusedTrailingIconColor = white, unfocusedTrailingIconColor = white,
        ),
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
    )
}

@Composable
private fun SortMenu(current: Sort, onPick: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.sort)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Sort.entries.forEach { s ->
                DropdownMenuItem(
                    text = { Text(stringResource(s.label)) },
                    leadingIcon = { if (s == current) Icon(Icons.Default.Check, null) else Spacer(Modifier.size(24.dp)) },
                    onClick = { onPick(s); open = false },
                    modifier = Modifier.semantics { selected = s == current },
                )
            }
        }
    }
}

@Composable
fun Message(text: String, action: @Composable () -> Unit = {}) = Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        action()
    }
}

fun metaLine(context: Context, f: PdfFile) = buildList {
    if (f.modified > 0) add(SimpleDateFormat("dd-MM-yyyy", Locale.ROOT).format(Date(f.modified)))
    if (f.size > 0) add(Formatter.formatShortFileSize(context, f.size))
}.joinToString(" • ")

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileRow(f: PdfFile, onOpen: () -> Unit, onPreview: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val previewLabel = stringResource(R.string.preview)
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onPreview, onLongClickLabel = previewLabel)
            .semantics { customActions = listOf(CustomAccessibilityAction(previewLabel) { onPreview(); true }) }
            .heightIn(min = 72.dp).padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumbnail(f, Modifier.size(44.dp, 56.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(f.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = metaLine(context, f)
            if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FileMenu(f, onPreview, onChanged)
    }
}

@Composable
private fun Thumbnail(f: PdfFile, modifier: Modifier) {
    val context = LocalContext.current
    val widthPx = with(LocalDensity.current) { 44.dp.roundToPx() }
    val bmp by produceState<Bitmap?>(null, f, widthPx) { value = Thumbs.get(context, f, widthPx) }
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clearAndSetSemantics {}, // decorativo: TalkBack ya lee el nombre
        contentAlignment = Alignment.Center,
    ) {
        bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter) }
            ?: TypeBadge(f.type)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PreviewSheet(f: PdfFile, onDismiss: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val widthPx = with(LocalDensity.current) { 280.dp.roundToPx() }
    val info by produceState<Pair<Bitmap?, Int>?>(null, f) {
        value = if (f.type != DocType.PDF) null to 0 else withContext(Dispatchers.IO) { previewOf(context.contentResolver, f.uri, widthPx) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(f.name, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            val isPdf = f.type == DocType.PDF
            Box(Modifier.fillMaxWidth().height(if (isPdf) 380.dp else 120.dp), contentAlignment = Alignment.Center) {
                val i = info
                when {
                    !isPdf -> Box(Modifier.size(72.dp, 92.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) { TypeBadge(f.type) }
                    i == null -> CircularProgressIndicator()
                    i.first == null -> Text(stringResource(R.string.open_error), textAlign = TextAlign.Center)
                    else -> Image(
                        i.first!!.asImageBitmap(), stringResource(R.string.page_n, 1),
                        Modifier.fillMaxHeight().border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentScale = ContentScale.Fit,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            val pages = info?.second ?: 0
            val meta = listOfNotNull(
                if (pages > 0) pluralStringResource(R.plurals.pages, pages, pages) else null,
                metaLine(context, f).ifEmpty { null },
            ).joinToString(" • ")
            Text(meta, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { share(context, f.uri) }) {
                    Icon(Icons.Default.Share, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.share))
                }
                Button(onClick = onOpen, enabled = !isPdf || info?.first != null) { Text(stringResource(R.string.open)) }
            }
        }
    }
}

/** Etiqueta de color con el tipo (PDF rojo, DOC azul, XLS verde, PPT naranja, TXT gris). */
@Composable
fun TypeBadge(t: DocType) = Text(
    t.badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.background(Color(t.color), RoundedCornerShape(2.dp)).padding(horizontal = 4.dp),
)

/** Pestañas de filtro bajo la cabecera roja, como continuación de ella. */
@Composable
private fun FilterTabs(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf(R.string.filter_all) + DocType.entries.map { it.label }
    ScrollableTabRow(
        selectedTabIndex = selected + 1, containerColor = BrandRed, contentColor = Color.White, edgePadding = 0.dp,
        indicator = { pos ->
            TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(pos[selected + 1]), height = 3.dp, color = Color.White)
        },
        divider = {},
    ) {
        labels.forEachIndexed { i, label ->
            Tab(
                selected = i == selected + 1, onClick = { onSelect(i - 1) },
                selectedContentColor = Color.White, unselectedContentColor = Color.White.copy(alpha = 0.75f),
                text = { Text(stringResource(label), fontWeight = if (i == selected + 1) FontWeight.Bold else null) },
            )
        }
    }
}
