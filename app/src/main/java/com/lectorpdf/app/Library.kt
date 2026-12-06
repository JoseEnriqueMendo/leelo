package com.lectorpdf.app

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.ContentValues
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.ui.geometry.Rect
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Recientes, favoritos y última página por documento.
 * ponytail: SharedPreferences con claves "page:/opened:/fav:<uri>" en vez de Room.
 * Techo: unos pocos miles de documentos (se carga entero en memoria). Pasar a SQLite si se supera.
 */
object Library {
    private const val MAX_RECENTS = 50
    private fun Context.lib() = getSharedPreferences("library", Context.MODE_PRIVATE)

    fun lastPage(ctx: Context, uri: Uri) = ctx.lib().getInt("page:$uri", 0)
    fun setLastPage(ctx: Context, uri: Uri, page: Int) = ctx.lib().edit().putInt("page:$uri", page).apply()

    fun markOpened(ctx: Context, uri: Uri) {
        val p = ctx.lib()
        val e = p.edit().putLong("opened:$uri", System.currentTimeMillis())
        recents(ctx).drop(MAX_RECENTS - 1).forEach { e.remove("opened:$it") }
        e.apply()
    }

    fun recents(ctx: Context): List<Uri> {
        val all = ctx.lib().all
        return all.keys.filter { it.startsWith("opened:") }
            .sortedByDescending { all[it] as Long }
            .map { Uri.parse(it.removePrefix("opened:")) }
    }

    fun isFavorite(ctx: Context, uri: Uri) = ctx.lib().getBoolean("fav:$uri", false)
    fun setFavorite(ctx: Context, uri: Uri, fav: Boolean) =
        ctx.lib().edit().apply { if (fav) putBoolean("fav:$uri", true) else remove("fav:$uri") }.apply()

    fun favorites(ctx: Context): List<Uri> =
        ctx.lib().all.keys.filter { it.startsWith("fav:") }.map { Uri.parse(it.removePrefix("fav:")) }

    /**
     * Subrayados: se guardan en la app (no se modifica el PDF; funciona aunque sea de solo lectura).
     * JSON por documento: [{"p":página,"t":"texto","r":[l,t,r,b, l,t,r,b…]}].
     */
    fun highlights(ctx: Context, uri: Uri): List<Highlight> = runCatching {
        val arr = JSONArray(ctx.lib().getString("hl:$uri", null) ?: return emptyList())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val r = o.getJSONArray("r")
            Highlight(o.getInt("p"), (0 until r.length() / 4).map { k ->
                Rect(r.getDouble(k * 4).toFloat(), r.getDouble(k * 4 + 1).toFloat(), r.getDouble(k * 4 + 2).toFloat(), r.getDouble(k * 4 + 3).toFloat())
            }, o.optString("t"), o.optBoolean("s"))
        }
    }.getOrDefault(emptyList())

    fun setHighlights(ctx: Context, uri: Uri, list: List<Highlight>) {
        val arr = JSONArray()
        list.forEach { h ->
            arr.put(JSONObject().put("p", h.page).put("t", h.text).put("s", h.saved).put("r", JSONArray().apply {
                h.rects.forEach { put(it.left.toDouble()); put(it.top.toDouble()); put(it.right.toDouble()); put(it.bottom.toDouble()) }
            }))
        }
        ctx.lib().edit().apply { if (list.isEmpty()) remove("hl:$uri") else putString("hl:$uri", arr.toString()) }.apply()
    }

    private val PREFIXES = listOf("page:", "opened:", "fav:", "hl:")

    /** Tras renombrar: la uri cambia, los datos la siguen. */
    fun move(ctx: Context, from: Uri, to: Uri) {
        val p = ctx.lib()
        val e = p.edit()
        for (prefix in PREFIXES) {
            val v = p.all["$prefix$from"] ?: continue
            e.remove("$prefix$from")
            when (v) {
                is Int -> e.putInt("$prefix$to", v)
                is Long -> e.putLong("$prefix$to", v)
                is Boolean -> e.putBoolean("$prefix$to", v)
                is String -> e.putString("$prefix$to", v)
            }
        }
        e.apply()
    }

    fun forget(ctx: Context, uri: Uri) =
        ctx.lib().edit().apply { PREFIXES.forEach { remove("$it$uri") } }.apply()
}

/**
 * Subrayado amarillo: página, rectángulos (fracciones 0..1, uno por línea) y el texto, para la lista.
 * `saved`: ya se escribió dentro del PDF (así no se duplica al guardar otra vez).
 */
data class Highlight(val page: Int, val rects: List<Rect>, val text: String, val saved: Boolean = false)

/** Lectura + escritura si el proveedor la concede (renombrar/eliminar), si no, solo lectura. */
fun ContentResolver.persist(uri: Uri) {
    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    try {
        takePersistableUriPermission(uri, read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    } catch (e: SecurityException) {
        takePersistableUriPermission(uri, read)
    }
}

/** Resuelve uris guardadas a archivos; descarta las que ya no existen o sin permiso. */
fun resolve(cr: ContentResolver, uris: List<Uri>, known: List<PdfFile>): List<PdfFile> {
    val byUri = known.associateBy { it.uri }
    return uris.mapNotNull { byUri[it] ?: runCatching { fileInfo(cr, it) }.getOrNull() }
}

fun share(context: Context, uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).setType(context.contentResolver.getType(uri) ?: "application/octet-stream")
        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, null))
}

fun toast(ctx: Context, res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_LONG).show()

/** Menú ⋮ de cada archivo, con sus diálogos. `onChanged` recarga la lista. */
@Composable
fun FileMenu(f: PdfFile, onPreview: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val cr = context.contentResolver
    var open by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) } // "rename" | "delete" | "details"
    val fav = remember(f, open) { Library.isFavorite(context, f.uri) }

    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_options, f.name)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuItem(R.string.preview) { open = false; onPreview() }
            MenuItem(R.string.share) { open = false; share(context, f.uri) }
            MenuItem(if (fav) R.string.remove_favorite else R.string.add_favorite) {
                open = false; Library.setFavorite(context, f.uri, !fav); onChanged()
            }
            MenuItem(R.string.rename) { open = false; dialog = "rename" }
            MenuItem(R.string.details) { open = false; dialog = "details" }
            MenuItem(R.string.delete) { open = false; dialog = "delete" }
        }
    }

    when (dialog) {
        "rename" -> {
            // El nombre aparece seleccionado y el teclado se abre: se escribe directamente el nuevo.
            val base = f.name.removeSuffix(".pdf").removeSuffix(".PDF")
            var name by remember { mutableStateOf(TextFieldValue(base, TextRange(0, base.length))) }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            fun doRename() {
                dialog = null
                val clean = name.text.trim()
                if (clean.isEmpty() || "$clean.pdf" == f.name) return
                val newUri = when {
                    // Encontrado en todo el teléfono: MediaStore renombra el archivo y la uri no cambia.
                    f.uri.authority == MediaStore.AUTHORITY -> runCatching {
                        f.uri.takeIf { cr.update(it, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "$clean.pdf") }, null, null) > 0 }
                    }.getOrNull()
                    // Dentro de una carpeta agregada. Un archivo suelto perdería el permiso al cambiar de uri: no se permite.
                    DocumentsContract.isTreeUri(f.uri) -> runCatching { DocumentsContract.renameDocument(cr, f.uri, "$clean.pdf") }.getOrNull()
                    else -> null
                }
                if (newUri == null) toast(context, R.string.rename_error)
                else { if (newUri != f.uri) Library.move(context, f.uri, newUri); onChanged() }
            }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(stringResource(R.string.rename)) },
                text = {
                    OutlinedTextField(
                        name, { name = it }, singleLine = true, suffix = { Text(".pdf") }, modifier = Modifier.focusRequester(focus),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { doRename() }),
                    )
                },
                confirmButton = { TextButton(onClick = ::doRename) { Text(stringResource(R.string.rename)) } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        "delete" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_message, f.name)) },
            confirmButton = {
                TextButton(onClick = {
                    dialog = null
                    val ok = runCatching {
                        if (f.uri.authority == MediaStore.AUTHORITY) cr.delete(f.uri, null, null) > 0
                        else DocumentsContract.deleteDocument(cr, f.uri)
                    }.getOrDefault(false)
                    if (!ok) toast(context, R.string.delete_error)
                    else {
                        Library.forget(context, f.uri)
                        runCatching { cr.releasePersistableUriPermission(f.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                        onChanged()
                    }
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
        "details" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.details)) },
            text = {
                Column {
                    Text(f.name, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(metaLine(context, f))
                    location(f.uri)?.let { Spacer(Modifier.height(8.dp)); Text(stringResource(R.string.location, it)) }
                }
            },
            confirmButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.close)) } },
        )
    }
}

@Composable
private fun MenuItem(label: Int, onClick: () -> Unit) = DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick)

/** "primary:Download/Libros/x.pdf" → "Download/Libros". */
private fun location(uri: Uri): String? = runCatching {
    DocumentsContract.getDocumentId(uri).substringAfter(':').substringBeforeLast('/', "").ifEmpty { null }
}.getOrNull()
