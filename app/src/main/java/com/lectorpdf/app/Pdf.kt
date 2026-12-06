package com.lectorpdf.app

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.text.Collator
import java.text.Normalizer

data class PdfFile(val uri: Uri, val name: String, val size: Long, val modified: Long)

private val collator = Collator.getInstance() // ordena "Árbol" junto a "arbol", no al final
private val chunks = Regex("\\d+|\\D+")

/**
 * Orden natural: "E001-7" < "E001-10" y "Vol 2" < "Vol 10" (los números se comparan como números),
 * el resto con Collator. Hallado probando con recibos reales numerados.
 */
val naturalOrder = Comparator<String> { a, b ->
    val ia = chunks.findAll(a).map { it.value }.iterator()
    val ib = chunks.findAll(b).map { it.value }.iterator()
    while (ia.hasNext() && ib.hasNext()) {
        val x = ia.next()
        val y = ib.next()
        val c = if (x[0].isDigit() && y[0].isDigit()) {
            // Sin convertir a Long: así no se desborda con números largos (RUC, fechas).
            val xs = x.trimStart('0'); val ys = y.trimStart('0')
            if (xs.length != ys.length) xs.length - ys.length else xs.compareTo(ys)
        } else collator.compare(x, y)
        if (c != 0) return@Comparator c
    }
    if (ia.hasNext()) 1 else if (ib.hasNext()) -1 else 0
}

enum class Sort(val label: Int, val comparator: Comparator<PdfFile>) {
    DATE_DESC(R.string.sort_date_desc, compareByDescending { it.modified }),
    DATE_ASC(R.string.sort_date_asc, compareBy { it.modified }),
    NAME_ASC(R.string.sort_name_asc, compareBy(naturalOrder) { it.name }),
    NAME_DESC(R.string.sort_name_desc, compareByDescending(naturalOrder) { it.name }),
    SIZE_DESC(R.string.sort_size_desc, compareByDescending { it.size }),
    SIZE_ASC(R.string.sort_size_asc, compareBy { it.size }),
}

/** Sin distinguir mayúsculas ni tildes: "principe" encuentra "PRÍNCIPE". */
fun matchesQuery(name: String, query: String): Boolean = searchKey(name).contains(searchKey(query.trim()))

private fun searchKey(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

/**
 * Coincidencias de `query` en `text` (sin mayúsculas ni tildes), como rangos de índices de `text`.
 * Se normaliza carácter a carácter para poder volver a la posición original (y de ahí a su rectángulo).
 */
fun findRanges(text: String, query: String): List<IntRange> {
    val q = searchKey(query.trim())
    if (q.isEmpty()) return emptyList()
    val norm = StringBuilder()
    val origin = ArrayList<Int>() // origin[i] = índice en `text` del carácter normalizado i
    text.forEachIndexed { i, c -> searchKey(c.toString()).forEach { norm.append(it); origin += i } }
    val out = mutableListOf<IntRange>()
    var from = norm.indexOf(q)
    while (from >= 0) {
        out += origin[from]..origin[from + q.length - 1]
        from = norm.indexOf(q, from + q.length)
    }
    return out
}

/** Miniatura de la página 1: memoria (LruCache) → disco (cacheDir) → render. */
object Thumbs {
    private val mem = object : LruCache<String, Bitmap>(8 shl 20) { // 8 MB ≈ 150 miniaturas
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val gate = Semaphore(2) // no abrir decenas de PDF a la vez mientras se hace scroll

    suspend fun get(ctx: Context, f: PdfFile, widthPx: Int): Bitmap? {
        if (f.type != DocType.PDF) return null // Word, Excel…: etiqueta de color en vez de miniatura
        val key = sha1("${f.uri}|${f.modified}|${f.size}|$widthPx") // si el archivo cambia, cambia la clave
        mem.get(key)?.let { return it }
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                val file = File(ctx.cacheDir, "thumbs/$key.jpg")
                val bmp = if (file.exists()) {
                    BitmapFactory.decodeFile(file.path)
                } else {
                    // ponytail: un PDF que falla (contraseña) se reintenta en cada scroll; guardar el fallo si molesta.
                    runCatching { PdfDoc(ctx.contentResolver, f.uri).use { it.render(0, widthPx) } }.getOrNull()?.also { b ->
                        file.parentFile?.mkdirs()
                        file.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    }
                }
                bmp?.also { mem.put(key, it) }
            }
        }
    }

    private fun sha1(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Página 1 grande + número de páginas, para la vista previa. */
fun previewOf(cr: ContentResolver, uri: Uri, widthPx: Int): Pair<Bitmap?, Int> =
    runCatching { PdfDoc(cr, uri).use { it.render(0, widthPx) to it.pageCount } }.getOrDefault(null to 0)

/**
 * Todos los PDF visibles: los de todo el teléfono (si hay "acceso a todos los archivos") más los de las
 * carpetas elegidas en Ajustes (alternativa sin ese permiso).
 * ponytail: los permisos persistentes de SAF *son* la lista de carpetas; no hace falta guardar nada más.
 */
fun loadAll(ctx: Context): List<PdfFile> {
    val cr = ctx.contentResolver
    val device = if (hasAllFilesAccess(ctx)) runCatching { scanDevice(cr) }.getOrDefault(emptyList()) else emptyList()
    val folders = cr.persistedUriPermissions.flatMap { p ->
        runCatching {
            if (DocumentsContract.isTreeUri(p.uri)) scanTree(cr, p.uri) else listOfNotNull(fileInfo(cr, p.uri))
        }.getOrDefault(emptyList()) // carpeta o archivo borrado: se ignora
    }
    // Mismo PDF por las dos vías: gana la carpeta, así conserva su última página y subrayados guardados con esa uri.
    return (folders + device).distinctBy { it.name to it.size }
}

/**
 * Android 11+: "acceso a todos los archivos" (MANAGE_EXTERNAL_STORAGE) es la única forma de ver los PDF de
 * otras apps (Descargas, Telegram, WhatsApp…). Android 8-10: basta el permiso de lectura de almacenamiento.
 */
fun hasAllFilesAccess(ctx: Context) =
    if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

/** Todos los documentos del teléfono vía MediaStore (índice del sistema: rápido, sin recorrer carpetas). */
private fun scanDevice(cr: ContentResolver): List<PdfFile> {
    val files = MediaStore.Files.getContentUri("external")
    val cols = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DATE_MODIFIED)
    // Algunos archivos no traen tipo MIME en el índice: también por extensión.
    val mimes = DocType.entries.flatMap { it.mimes }
    val exts = DocType.entries.flatMap { it.exts }
    val where = (mimes.map { "${MediaStore.Files.FileColumns.MIME_TYPE} = ?" } +
        exts.map { "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?" }).joinToString(" OR ")
    val out = mutableListOf<PdfFile>()
    cr.query(files, cols, where, (mimes + exts.map { "%.$it" }).toTypedArray(), null)?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(1) ?: continue
            if (docType(name) == null) continue // MIME de texto en un archivo sin extensión conocida (p. ej. .html)
            out += PdfFile(ContentUris.withAppendedId(files, c.getLong(0)), name, c.getLong(2), c.getLong(3) * 1000) // segundos → ms
        }
    }
    return out
}

// ponytail: recorre recursivamente en cada carga; caché en Room si carpetas muy grandes tardan > 2 s.
private fun scanTree(cr: ContentResolver, tree: Uri): List<PdfFile> {
    val out = mutableListOf<PdfFile>()
    val cols = arrayOf(
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
    )
    fun walk(docId: String) {
        cr.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId), cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val name = c.getString(1) ?: continue
                val mime = c.getString(2)
                when {
                    mime == Document.MIME_TYPE_DIR -> walk(id)
                    docType(name) != null ->
                        out += PdfFile(DocumentsContract.buildDocumentUriUsingTree(tree, id), name, c.getLong(3), c.getLong(4))
                }
            }
        }
    }
    walk(DocumentsContract.getTreeDocumentId(tree))
    return out
}

fun fileInfo(cr: ContentResolver, uri: Uri): PdfFile? = cr.query(uri, null, null, null, null)?.use { c ->
    if (!c.moveToFirst()) return null
    fun long(col: String) = c.getColumnIndex(col).takeIf { it >= 0 && !c.isNull(it) }?.let(c::getLong) ?: 0L
    val name = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(c::getString) ?: return null
    PdfFile(uri, name, long(OpenableColumns.SIZE), long(Document.COLUMN_LAST_MODIFIED))
}

fun displayName(cr: ContentResolver, uri: Uri): String? = runCatching {
    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()

/** Envoltura de PdfRenderer. PdfRenderer no es thread-safe: todo pasa por un solo lock. */
class PdfDoc(cr: ContentResolver, uri: Uri) : Closeable {
    private val fd = cr.openFileDescriptor(uri, "r") ?: error("No se pudo abrir $uri")
    private val renderer = try {
        PdfRenderer(fd) // lanza excepción si el PDF está dañado o tiene contraseña
    } catch (e: Exception) {
        fd.close(); throw e
    }
    private var closed = false
    val pageCount = renderer.pageCount

    /** Llamar fuera del hilo principal. Devuelve null si el documento ya se cerró. */
    fun render(index: Int, width: Int): Bitmap? = synchronized(this) {
        if (closed) return null
        renderer.openPage(index).use { page ->
            val height = (width.toLong() * page.height / page.width).toInt().coerceAtLeast(1)
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
                it.eraseColor(Color.WHITE) // los PDF sin fondo se verían transparentes
                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            }
        }
    }

    override fun close() = synchronized(this) {
        if (!closed) {
            closed = true
            renderer.close()
            fd.close()
        }
    }
}
