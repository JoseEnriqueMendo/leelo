package com.lectorpdf.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lo que se pudo leer del archivo; `null` = formato que se abre con otra app. */
private sealed interface Content {
    data class Text(val text: String) : Content
    data class Word(val paras: List<DocPara>) : Content
    data class Excel(val sheets: List<Sheet>) : Content
    data class Slides(val slides: List<List<String>>) : Content
    data object Legacy : Content
    data object Error : Content
}

private fun load(context: Context, uri: Uri, name: String, type: DocType): Content {
    if (isLegacy(name)) return Content.Legacy
    return runCatching {
        context.contentResolver.openInputStream(uri)!!.use { input ->
            when (type) {
                DocType.WORD -> Content.Word(readDocx(input))
                DocType.EXCEL -> Content.Excel(readXlsx(input))
                DocType.PPT -> Content.Slides(readPptx(input))
                else -> Content.Text(readText(input))
            }
        }
    }.getOrDefault(Content.Error)
}

/** Word, Excel, PowerPoint y texto: se muestra el contenido (sin el formato original). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocScreen(uri: Uri, type: DocType, onBack: () -> Unit) {
    val context = LocalContext.current
    val name = remember(uri) { displayName(context.contentResolver, uri) ?: "" }
    val content by produceState<Content?>(null, uri) {
        value = withContext(Dispatchers.IO) { load(context, uri, name, type) }
    }
    LaunchedEffect(uri) { Library.markOpened(context, uri) } // aparece en Recientes

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    IconButton(onClick = { share(context, uri) }) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = ViewerBar, titleContentColor = Color.White,
                    navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                ),
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (val c = content) {
                null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                Content.Legacy -> OpenElsewhere(R.string.legacy_format, uri)
                Content.Error -> OpenElsewhere(R.string.open_error, uri)
                is Content.Text -> TextDoc(c.text, isMonospace(name))
                is Content.Word -> WordDoc(c.paras)
                is Content.Excel -> ExcelDoc(c.sheets)
                is Content.Slides -> SlidesDoc(c.slides)
            }
        }
    }
}

@Composable
private fun OpenElsewhere(msg: Int, uri: Uri) {
    val context = LocalContext.current
    Message(stringResource(msg)) {
        Button(onClick = {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try { context.startActivity(Intent.createChooser(view, null)) }
            catch (e: ActivityNotFoundException) { toast(context, R.string.no_app_to_open) }
        }) { Text(stringResource(R.string.open_with)) }
    }
}

@Composable
private fun Empty() = Message(stringResource(R.string.doc_empty))

@Composable
private fun TextDoc(text: String, mono: Boolean) {
    if (text.isBlank()) return Empty()
    // Por líneas en un LazyColumn: un .log de varios MB no se maqueta entero de una vez.
    val lines = remember(text) { text.lines() }
    val style = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    else MaterialTheme.typography.bodyLarge
    SelectionContainer {
        LazyColumn(contentPadding = PaddingValues(16.dp)) {
            items(lines) { Text(it.ifEmpty { " " }, style = style) }
        }
    }
}

@Composable
private fun WordDoc(paras: List<DocPara>) {
    if (paras.none { it.runs.isNotEmpty() }) return Empty()
    SelectionContainer {
        LazyColumn(contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(paras) { p ->
                val style = when (p.heading) {
                    1 -> MaterialTheme.typography.headlineSmall
                    2 -> MaterialTheme.typography.titleLarge
                    3 -> MaterialTheme.typography.titleMedium
                    else -> MaterialTheme.typography.bodyLarge
                }
                Text(
                    buildAnnotatedString {
                        p.runs.forEach { r -> if (r.bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(r.text) } else append(r.text) }
                    },
                    style = style,
                    fontWeight = if (p.heading > 0) FontWeight.SemiBold else null,
                )
            }
        }
    }
}

private val CellWidth = 112.dp
private val RowHeaderWidth = 44.dp

/** Letra de columna: 0 → A, 25 → Z, 26 → AA. */
private fun colName(i: Int): String = if (i < 26) ('A' + i).toString() else colName(i / 26 - 1) + ('A' + i % 26)

@Composable
private fun ExcelDoc(sheets: List<Sheet>) {
    if (sheets.all { it.rows.isEmpty() }) return Empty()
    var current by rememberSaveable { mutableIntStateOf(0) }
    Column {
        if (sheets.size > 1) ScrollableTabRow(selectedTabIndex = current, edgePadding = 8.dp) {
            sheets.forEachIndexed { i, s -> Tab(selected = i == current, onClick = { current = i }, text = { Text(s.name) }) }
        }
        val rows = sheets[current].rows
        if (rows.isEmpty()) return@Column Empty()
        val cols = rows.first().size
        val line = MaterialTheme.colorScheme.outlineVariant
        val header = MaterialTheme.colorScheme.surfaceContainerHighest
        // Cuadrícula: un scroll horizontal común y filas perezosas (miles de filas no se crean de golpe).
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(RowHeaderWidth + CellWidth * cols).fillMaxHeight().background(line)) {
                item { GridRow("", List(cols, ::colName), header, bold = true) }
                itemsIndexed(rows) { i, r -> GridRow("${i + 1}", r, MaterialTheme.colorScheme.surface, rowHeader = header) }
            }
        }
    }
}

@Composable
private fun GridRow(label: String, cells: List<String>, bg: Color, bold: Boolean = false, rowHeader: Color = bg) {
    Row(Modifier.padding(bottom = 1.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        Cell(label, RowHeaderWidth, rowHeader, bold = true, center = true)
        cells.forEach { Cell(it, CellWidth, bg, bold, center = bold) }
    }
}

@Composable
private fun Cell(text: String, width: androidx.compose.ui.unit.Dp, bg: Color, bold: Boolean, center: Boolean = false) {
    Text(
        text, Modifier.width(width - 1.dp).background(bg).padding(horizontal = 6.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = if (bold) FontWeight.SemiBold else null, textAlign = if (center) TextAlign.Center else null,
    )
}

@Composable
private fun SlidesDoc(slides: List<List<String>>) {
    if (slides.all { it.isEmpty() }) return Empty()
    SelectionContainer {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            itemsIndexed(slides) { i, paras ->
                Column {
                    Text(
                        stringResource(R.string.slide_n, i + 1), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp),
                    )
                    // Tarjeta blanca como una diapositiva; el texto oscuro se lee en ambos temas.
                    Surface(shape = RoundedCornerShape(8.dp), color = Color.White, contentColor = Color(0xFF212121), shadowElevation = 2.dp) {
                        Column(
                            Modifier.fillMaxWidth().heightIn(min = 180.dp).padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            paras.forEachIndexed { j, t ->
                                Text(
                                    t,
                                    style = if (j == 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (j == 0) FontWeight.SemiBold else null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
