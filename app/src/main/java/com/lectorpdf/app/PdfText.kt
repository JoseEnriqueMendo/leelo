package com.lectorpdf.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import androidx.compose.ui.geometry.Rect
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import java.io.Closeable
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Texto de un PDF con PdfBox (PdfRenderer solo extrae texto desde Android 15).
 * Un solo PdfText por documento abierto, compartido por voz alta, búsqueda y subrayado.
 * PdfBox no es thread-safe: todo pasa por el mismo lock.
 */
class PdfText(cr: ContentResolver, uri: Uri) : Closeable {
    private val doc = (cr.openInputStream(uri) ?: error("No se pudo abrir $uri")).use { PDDocument.load(it) }
    private val stripper = PDFTextStripper()
    private val cache = HashMap<Int, PageText>()

    fun page(index: Int): String = synchronized(this) {
        stripper.startPage = index + 1
        stripper.endPage = index + 1
        stripper.getText(doc)
    }

    /**
     * Texto con la caja de cada carácter, en fracciones 0..1 de la página: sirve a cualquier zoom.
     * ponytail: ignora /Rotate de la página; en PDF girados las cajas saldrían desplazadas. Corregir si aparece alguno.
     */
    fun pageText(index: Int): PageText = synchronized(this) {
        cache.getOrPut(index) {
            val s = PositionStripper().apply { startPage = index + 1; endPage = index + 1; sortByPosition = true }
            s.getText(doc)
            val box = doc.getPage(index).cropBox
            PageText(s.chars.toString(), s.positions.map { tp ->
                tp?.let {
                    Rect(
                        left = it.xDirAdj / box.width,
                        top = (it.yDirAdj - it.heightDir * 1.3f) / box.height, // heightDir es bajo: se agranda
                        right = (it.xDirAdj + it.widthDirAdj) / box.width,
                        bottom = (it.yDirAdj + it.heightDir * 0.3f) / box.height,
                    )
                }
            })
        }
    }

    /** Coincidencias en una página: cada una, sus rectángulos (uno por línea). */
    fun find(index: Int, query: String): List<List<Rect>> {
        val pt = pageText(index)
        return findRanges(pt.text, query).map { pt.rectsFor(it) }
    }

    /** Subrayados que ya están dentro del PDF (de Leelo o de otras apps), para mostrarlos y poder quitarlos. */
    fun pdfHighlights(): List<Highlight> = synchronized(this) {
        (0 until doc.numberOfPages).flatMap { i ->
            val page = doc.getPage(i)
            val box = page.cropBox
            runCatching { page.annotations }.getOrDefault(emptyList())
                .filterIsInstance<PDAnnotationTextMarkup>()
                .filter { it.subtype == PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT }
                .mapNotNull { a ->
                    val q = a.quadPoints ?: return@mapNotNull null
                    val rects = (0 until q.size / 8).map { k ->
                        val xs = (0 until 4).map { q[k * 8 + it * 2] }
                        val ys = (0 until 4).map { q[k * 8 + it * 2 + 1] }
                        Rect(
                            (xs.min() - box.lowerLeftX) / box.width, (box.upperRightY - ys.max()) / box.height,
                            (xs.max() - box.lowerLeftX) / box.width, (box.upperRightY - ys.min()) / box.height,
                        )
                    }
                    if (rects.isEmpty()) return@mapNotNull null
                    // Texto bajo el subrayado (los caracteres cuyo centro cae dentro); si no hay, la nota de la anotación.
                    val pt = pageText(i)
                    val under = pt.text.indices.filter { k -> pt.boxes[k]?.let { b -> rects.any { it.contains(b.center) } } ?: false }
                    val text = if (under.isEmpty()) "" else pt.text.substring(under.first(), under.last() + 1).trim()
                    Highlight(i, rects, text.ifEmpty { a.contents.orEmpty() }, saved = true)
                }
        }
    }

    override fun close() = synchronized(this) { doc.close() }
}

/** Mismo subrayado (tolerancia por el redondeo al convertir entre fracciones y puntos del PDF). */
fun sameHighlight(a: Highlight, b: Highlight) = a.page == b.page && a.rects.size == b.rects.size &&
    a.rects.zip(b.rects).all { (x, y) ->
        kotlin.math.abs(x.left - y.left) < 0.003f && kotlin.math.abs(x.top - y.top) < 0.003f &&
            kotlin.math.abs(x.right - y.right) < 0.003f && kotlin.math.abs(x.bottom - y.bottom) < 0.003f
    }

/** `boxes[i]` es la caja del carácter `text[i]`; null en separadores. */
class PageText(val text: String, val boxes: List<Rect?>) {
    fun rectsFor(range: IntRange) = lineRects(range.mapNotNull { boxes.getOrNull(it) })
}

/** Une cajas de caracteres consecutivos en un rectángulo por línea. */
fun lineRects(boxes: List<Rect>): List<Rect> {
    val out = mutableListOf<Rect>()
    for (b in boxes) {
        val last = out.lastOrNull()
        // Misma línea si las bases están a menos de media altura.
        if (last != null && kotlin.math.abs(last.bottom - b.bottom) < b.height / 2) {
            out[out.lastIndex] = Rect(minOf(last.left, b.left), minOf(last.top, b.top), maxOf(last.right, b.right), maxOf(last.bottom, b.bottom))
        } else out += b
    }
    return out
}

/** Carácter más cercano a un punto (fracciones de página); la distancia vertical pesa más: prefiere la misma línea. */
fun nearestChar(boxes: List<Rect?>, p: Offset): Int? = boxes.indices.filter { boxes[it] != null }.minByOrNull { i ->
    val b = boxes[i]!!
    val dx = maxOf(0f, kotlin.math.abs(p.x - b.center.x) - b.width / 2)
    val dy = maxOf(0f, kotlin.math.abs(p.y - b.center.y) - b.height / 2)
    dx + 3 * dy
}

/** Guarda cada carácter con su posición; los separadores (sin posición) son espacios. */
private class PositionStripper : PDFTextStripper() {
    val chars = StringBuilder()
    val positions = ArrayList<TextPosition?>()

    override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
        textPositions?.forEach { tp -> tp.unicode?.forEach { chars.append(it); positions += tp } }
    }
    override fun writeWordSeparator() { chars.append(' '); positions += null }
    override fun writeLineSeparator() { chars.append(' '); positions += null }
}

/**
 * Prepara texto de PDF para la voz: une palabras cortadas por guion al final de línea,
 * normaliza espacios y lo parte en trozos ≤ max (los motores TTS limitan a ~4000 caracteres),
 * cortando en fin de frase cuando se puede.
 */
fun chunkText(text: String, max: Int = 3500): List<String> {
    var rest = text.replace(Regex("(\\p{L})-\\s*\\n\\s*(\\p{L})"), "$1$2").replace(Regex("\\s+"), " ").trim()
    val out = mutableListOf<String>()
    while (rest.length > max) {
        val window = rest.substring(0, max)
        val sentenceEnd = maxOf(window.lastIndexOf(". "), window.lastIndexOf("? "), window.lastIndexOf("! "))
        val cut = sentenceEnd.takeIf { it > max / 2 }?.plus(1) ?: window.lastIndexOf(' ').takeIf { it > 0 } ?: max
        out += rest.substring(0, cut).trim()
        rest = rest.substring(cut).trim()
    }
    if (rest.isNotEmpty()) out += rest
    return out
}

const val GOOGLE_TTS = "com.google.android.tts"

/** Una voz para elegir en Ajustes. `code` distingue voces del mismo idioma (p. ej. "sfb"). */
data class VoiceOption(val name: String, val lang: String, val language: String, val code: String, val quality: Int, val network: Boolean)

/**
 * TextToSpeech con API suspendida: `say` termina cuando se terminó de hablar.
 * Usa el motor de Google si está instalado (en Xiaomi el de MIUI/Pico suena robótico)
 * y la voz/velocidad elegidas en Ajustes; si no hay elección, la mejor voz sin internet del idioma.
 */
class Speaker(ctx: Context) {
    private val app = ctx.applicationContext
    private val ready = CompletableDeferred<Boolean>()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val google = runCatching { app.packageManager.getPackageInfo(GOOGLE_TTS, 0) }.isSuccess
    private val tts = TextToSpeech(app, { status -> ready.complete(status == TextToSpeech.SUCCESS) }, if (google) GOOGLE_TTS else null)
    @Volatile private var configured = false

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { pending.remove(id)?.complete(Unit) }
            @Deprecated("Requerido por la API") override fun onError(id: String?) { pending.remove(id)?.complete(Unit) }
            override fun onStop(id: String?, interrupted: Boolean) { pending.remove(id)?.complete(Unit) }
        })
    }

    /** false si el teléfono no tiene motor de voz. */
    suspend fun available(): Boolean {
        if (!ready.await()) return false
        if (!configured) {
            configured = true
            tts.setSpeechRate(app.loadTtsRate())
            val saved = app.prefs().getString("ttsVoice", null)
            (installed().firstOrNull { it.name == saved } ?: bestVoice())?.let { tts.voice = it }
        }
        return true
    }

    private fun installed(): List<Voice> = runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
        .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }

    private fun bestVoice(): Voice? {
        val lang = app.resources.configuration.locales[0].language
        return installed().filter { it.locale.language == lang && !it.isNetworkConnectionRequired }.maxByOrNull { it.quality }
    }

    /** Voces en español e inglés (los idiomas de la app): sin internet primero, mejor calidad primero. */
    suspend fun voices(): List<VoiceOption> {
        if (!available()) return emptyList()
        return installed().filter { it.locale.language in setOf("es", "en") }
            .sortedWith(compareBy<Voice>({ it.locale.language != app.resources.configuration.locales[0].language },
                { it.isNetworkConnectionRequired }, { -it.quality }, { it.locale.displayName }, { it.name }))
            .map { v ->
                // Nombres de Google: "es-us-x-sfb-local" → "sfb"; la voz por defecto ("en-US-language") no lleva código.
                val parts = v.name.split('-')
                val code = if (parts.size >= 5 && parts[2] == "x") parts[3] else ""
                VoiceOption(v.name, v.locale.language, v.locale.getDisplayName(app.resources.configuration.locales[0]), code, v.quality, v.isNetworkConnectionRequired)
            }
    }

    val usesGoogle get() = google
    fun currentVoice(): String? = runCatching { tts.voice?.name }.getOrNull()

    fun setVoice(name: String) {
        installed().firstOrNull { it.name == name }?.let { tts.voice = it; app.prefs().edit().putString("ttsVoice", name).apply() }
    }

    fun setRate(rate: Float) { tts.setSpeechRate(rate); app.saveTtsRate(rate) }

    /** Cancelar la corrutina detiene la voz. */
    suspend fun say(text: String) {
        if (!available()) return
        for (chunk in chunkText(text)) {
            val id = UUID.randomUUID().toString()
            val done = CompletableDeferred<Unit>().also { pending[id] = it }
            tts.speak(chunk, TextToSpeech.QUEUE_ADD, null, id)
            try {
                done.await()
            } catch (e: CancellationException) {
                tts.stop(); throw e
            }
        }
    }

    fun stop() = tts.stop()
    fun shutdown() { tts.stop(); tts.shutdown() }
}

/**
 * Añade y/o quita subrayados dentro del PDF como anotaciones de resaltado estándar (se ven en Adobe, Drive, etc.).
 * Para no perder el documento: 1) copia de seguridad del original, 2) se escribe a un temporal,
 * 3) se verifica que el temporal abre, 4) se reemplaza el original; si el paso 4 falla, se restaura la copia.
 * Requiere permiso de escritura (carpetas agregadas desde la v0.3).
 */
fun updatePdfHighlights(ctx: Context, uri: Uri, password: String?, add: List<Highlight>, remove: List<Highlight> = emptyList()) =
    rewritePdf(ctx, uri, password, password) { doc ->
            for (h in add) {
                val page = doc.getPage(h.page)
                val box = page.cropBox
                val all = h.rects.reduce { a, b -> Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)) }
                val ann = PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
                    rectangle = PDRectangle(px(box, all.left), py(box, all.bottom), px(box, all.right) - px(box, all.left), py(box, all.top) - py(box, all.bottom))
                    quadPoints = quads(box, h)
                    color = PDColor(floatArrayOf(1f, 0.92f, 0.23f), PDDeviceRGB.INSTANCE) // amarillo
                    contents = h.text
                    titlePopup = "Leelo"
                }
                ann.constructAppearances(doc) // sin apariencia, algunos lectores no la dibujan
                page.annotations.add(ann)
            }
            for (h in remove) {
                val page = doc.getPage(h.page)
                val target = quads(page.cropBox, h)
                val kept = page.annotations.filterNot { a ->
                    a is PDAnnotationTextMarkup && a.subtype == PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT &&
                        a.quadPoints?.let { q -> q.size == target.size && q.indices.all { kotlin.math.abs(q[it] - target[it]) < 1.5f } } == true
                }
                page.annotations = kept
            }
    }

/** Bloquear (`newPassword`), cambiar o quitar (`null`) la contraseña del archivo. */
fun setPdfPassword(ctx: Context, uri: Uri, password: String?, newPassword: String?) = rewritePdf(ctx, uri, password, newPassword) { doc ->
    if (newPassword == null) doc.isAllSecurityToBeRemoved = true
    else doc.protect(StandardProtectionPolicy(newPassword, newPassword, AccessPermission()).apply { encryptionKeyLength = 256 })
}

/** Copia descifrada en caché para PdfRenderer (no abre PDF con contraseña). Lanza InvalidPasswordException si no coincide. */
fun unlockToCache(ctx: Context, uri: Uri, password: String): Uri {
    val out = File(ctx.cacheDir, "unlocked.pdf")
    (ctx.contentResolver.openInputStream(uri) ?: error("No se pudo leer $uri")).use { input ->
        PDDocument.load(input, password).use { it.isAllSecurityToBeRemoved = true; it.save(out) }
    }
    return Uri.fromFile(out)
}

private fun rewritePdf(ctx: Context, uri: Uri, password: String?, verifyPassword: String?, edit: (PDDocument) -> Unit) {
    val cr = ctx.contentResolver
    val backup = File(ctx.cacheDir, "pdf-backup.pdf")
    val tmp = File(ctx.cacheDir, "pdf-save.pdf")
    try {
        (cr.openInputStream(uri) ?: error("No se pudo leer $uri")).use { input -> backup.outputStream().use { input.copyTo(it) } }
        // Abierto con contraseña y sin quitar la seguridad, PdfBox vuelve a cifrar al guardar.
        PDDocument.load(backup, password.orEmpty()).use { doc -> edit(doc); doc.save(tmp) }
        PDDocument.load(tmp, verifyPassword.orEmpty()).use { check(it.numberOfPages > 0) }
        try {
            (cr.openOutputStream(uri, "wt") ?: error("No se pudo escribir")).use { out -> tmp.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            runCatching { cr.openOutputStream(uri, "wt")?.use { out -> backup.inputStream().use { it.copyTo(out) } } }
            throw e
        }
    } finally {
        tmp.delete(); backup.delete()
    }
}

// Fracciones (origen arriba-izquierda) → espacio PDF (origen abajo-izquierda).
private fun px(box: PDRectangle, f: Float) = box.lowerLeftX + f * box.width
private fun py(box: PDRectangle, f: Float) = box.upperRightY - f * box.height

/** Orden de QuadPoints que usan Acrobat y la mayoría de lectores: sup-izq, sup-der, inf-izq, inf-der. */
private fun quads(box: PDRectangle, h: Highlight) = FloatArray(h.rects.size * 8).also { q ->
    h.rects.forEachIndexed { i, r ->
        floatArrayOf(px(box, r.left), py(box, r.top), px(box, r.right), py(box, r.top), px(box, r.left), py(box, r.bottom), px(box, r.right), py(box, r.bottom))
            .copyInto(q, i * 8)
    }
}
