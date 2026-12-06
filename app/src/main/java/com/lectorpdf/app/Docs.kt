package com.lectorpdf.app

import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory

/** Tipos de documento que Leelo lista y filtra. `color` = color de la etiqueta en la lista. */
enum class DocType(val label: Int, val badge: String, val color: Long, val exts: Set<String>, val mimes: Set<String>) {
    PDF(R.string.filter_pdf, "PDF", 0xFFE0202B, setOf("pdf"), setOf("application/pdf")),
    WORD(
        R.string.filter_word, "DOC", 0xFF2B579A, setOf("docx", "doc"),
        setOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "application/msword"),
    ),
    EXCEL(
        R.string.filter_excel, "XLS", 0xFF217346, setOf("xlsx", "xls"),
        setOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/vnd.ms-excel"),
    ),
    PPT(
        R.string.filter_ppt, "PPT", 0xFFC43E1C, setOf("pptx", "ppt"),
        setOf("application/vnd.openxmlformats-officedocument.presentationml.presentation", "application/vnd.ms-powerpoint"),
    ),
    TEXT(
        R.string.filter_text, "TXT", 0xFF607D8B, setOf("txt", "md", "csv"), // sin .xml/.json/.log: en el teléfono casi siempre son archivos de apps, no documentos
        setOf("text/plain", "text/markdown", "text/csv"),
    ),
}

private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()

fun docType(name: String): DocType? = ext(name).let { e -> DocType.entries.firstOrNull { e in it.exts } }
fun docTypeOfMime(mime: String?): DocType? = DocType.entries.firstOrNull { mime in it.mimes }
val PdfFile.type: DocType get() = docType(name) ?: DocType.PDF

/** .doc/.xls/.ppt (binarios antiguos): se listan pero se abren con otra app. ponytail: leerlos exige Apache POI (~10 MB). */
fun isLegacy(name: String) = ext(name) in setOf("doc", "xls", "ppt")

/** Texto en monoespaciada (datos y registros, no prosa). */
fun isMonospace(name: String) = ext(name) == "csv"

// ---- Contenido leído ----

data class Run(val text: String, val bold: Boolean)
/** Párrafo de Word; `heading` 0 = normal, 1..3 = título. */
data class DocPara(val runs: List<Run>, val heading: Int)
data class Sheet(val name: String, val rows: List<List<String>>)

private const val MAX_ROWS = 5000 // ponytail: hojas enormes se cortan; paginar si alguien lo necesita
private const val MAX_COLS = 100
private const val MAX_TEXT_BYTES = 5 shl 20

// ---- Lectores (ZIP + XML con la librería estándar; funcionan igual en Android y en las pruebas) ----

/** Lee del ZIP solo las entradas que pasan `keep` (los .docx/.xlsx/.pptx son ZIP de XML). */
private fun unzip(input: InputStream, keep: (String) -> Boolean): Map<String, ByteArray> {
    val out = HashMap<String, ByteArray>()
    ZipInputStream(input.buffered()).use { z ->
        while (true) {
            val e = z.nextEntry ?: break
            if (!e.isDirectory && keep(e.name)) out[e.name] = z.readBytes()
        }
    }
    return out
}

private fun sax(bytes: ByteArray?, h: DefaultHandler) {
    if (bytes == null) return
    SAXParserFactory.newInstance().newSAXParser().parse(bytes.inputStream(), h)
}

/** Handler con nombres sin prefijo ("w:t" → "t"; hay archivos con "x:" u otros prefijos). */
private abstract class Xml : DefaultHandler() {
    abstract fun start(name: String, a: Attributes)
    open fun end(name: String) {}
    open fun text(s: String) {}
    override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) = start(qName.substringAfter(':'), a)
    override fun endElement(uri: String?, localName: String?, qName: String) = end(qName.substringAfter(':'))
    override fun characters(ch: CharArray, start: Int, length: Int) = text(String(ch, start, length))
}

private fun Attributes.get(local: String): String? =
    (0 until length).firstOrNull { getQName(it).substringAfter(':') == local }?.let { getValue(it) }

/** El "r:id" de relación; no confundir con el "id" numérico que también llevan <sldId> y otros. */
private fun Attributes.relId(): String? = (0 until length).firstOrNull { getQName(it).endsWith(":id") }?.let { getValue(it) }

private val headingStyle = Regex("(?i)^(heading|t[ií]?tulo)\\s*([1-3])$")

fun readDocx(input: InputStream): List<DocPara> {
    val xml = unzip(input) { it == "word/document.xml" }["word/document.xml"]
    val paras = mutableListOf<DocPara>()
    var runs = mutableListOf<Run>()
    var heading = 0
    val run = StringBuilder()
    var bold = false
    var inText = false
    sax(xml, object : Xml() {
        override fun start(name: String, a: Attributes) {
            when (name) {
                "p" -> { runs = mutableListOf(); heading = 0 }
                // "Heading1", "Ttulo1" (Word en español), "Title"…
                "pStyle" -> a.get("val")?.let { v ->
                    heading = if (v.equals("Title", true) || v.equals("Titulo", true)) 1
                    else headingStyle.find(v)?.groupValues?.get(2)?.toInt() ?: heading
                }
                "r" -> { run.clear(); bold = false }
                "b" -> bold = a.get("val").let { it == null || it == "1" || it == "true" }
                "t" -> inText = true
                "tab" -> run.append('\t')
                "br", "cr" -> run.append('\n')
            }
        }
        override fun end(name: String) {
            when (name) {
                "t" -> inText = false
                "r" -> if (run.isNotEmpty()) runs += Run(run.toString(), bold)
                "p" -> if (runs.isNotEmpty() || paras.lastOrNull()?.runs?.isNotEmpty() != false) paras += DocPara(runs, heading)
            }
        }
        override fun text(s: String) { if (inText) run.append(s) }
    })
    return paras.dropWhile { it.runs.isEmpty() }
}

/** Columna de una referencia "AB12" → 27 (base 0). */
internal fun colIndex(ref: String): Int {
    var n = 0
    for (ch in ref) { if (!ch.isLetter()) break; n = n * 26 + (ch.uppercaseChar() - 'A' + 1) }
    return n - 1
}

/** Ruta de un "Target" de .rels relativo a `base` ("xl/"): "worksheets/sheet1.xml" o "/xl/worksheets/sheet1.xml". */
private fun target(base: String, t: String) = if (t.startsWith("/")) t.removePrefix("/") else base + t.removePrefix("./")

private fun rels(bytes: ByteArray?): Map<String, String> {
    val m = HashMap<String, String>()
    sax(bytes, object : Xml() {
        override fun start(name: String, a: Attributes) {
            if (name == "Relationship") m[a.get("Id") ?: return] = a.get("Target") ?: return
        }
    })
    return m
}

fun readXlsx(input: InputStream): List<Sheet> {
    val files = unzip(input) { it.startsWith("xl/") && (it.endsWith(".xml") || it.endsWith(".rels")) }
    // Textos compartidos: las celdas de texto guardan solo un índice a esta lista.
    val shared = mutableListOf<String>()
    val si = StringBuilder()
    var inT = false
    var inPhonetic = false
    sax(files["xl/sharedStrings.xml"], object : Xml() {
        override fun start(name: String, a: Attributes) {
            when (name) { "si" -> si.clear(); "t" -> inT = true; "rPh" -> inPhonetic = true }
        }
        override fun end(name: String) {
            when (name) { "si" -> shared += si.toString(); "t" -> inT = false; "rPh" -> inPhonetic = false }
        }
        override fun text(s: String) { if (inT && !inPhonetic) si.append(s) }
    })
    val relMap = rels(files["xl/_rels/workbook.xml.rels"])
    val sheets = mutableListOf<Pair<String, String>>() // nombre → ruta
    sax(files["xl/workbook.xml"], object : Xml() {
        override fun start(name: String, a: Attributes) {
            if (name == "sheet") {
                val path = relMap[a.relId()]?.let { target("xl/", it) } ?: return
                sheets += (a.get("name") ?: "") to path
            }
        }
    })
    return sheets.map { (name, path) -> Sheet(name, readSheet(files[path], shared)) }
}

private fun readSheet(bytes: ByteArray?, shared: List<String>): List<List<String>> {
    val rows = sortedMapOf<Int, MutableMap<Int, String>>()
    var rowIdx = -1
    var col = 0
    var type: String? = null
    val v = StringBuilder()
    var inV = false
    sax(bytes, object : Xml() {
        override fun start(name: String, a: Attributes) {
            when (name) {
                "row" -> rowIdx = a.get("r")?.toIntOrNull()?.minus(1) ?: (rowIdx + 1)
                "c" -> {
                    col = a.get("r")?.let(::colIndex) ?: (col + 1)
                    type = a.get("t"); v.clear()
                }
                "v", "t" -> inV = true // "t" = texto en línea (<is><t>)
            }
        }
        override fun end(name: String) {
            when (name) {
                "v", "t" -> inV = false
                "c" -> if (v.isNotEmpty() && rowIdx < MAX_ROWS && col in 0 until MAX_COLS) {
                    val raw = v.toString()
                    // ponytail: números y fechas se muestran como vienen (sin formato de celda: 45231 en vez de 1/11/2023).
                    rows.getOrPut(rowIdx) { HashMap() }[col] = when (type) {
                        "s" -> shared.getOrElse(raw.trim().toIntOrNull() ?: -1) { "" }
                        "b" -> if (raw == "1") "VERDADERO" else "FALSO"
                        else -> raw.removeSuffix(".0")
                    }
                }
            }
        }
        override fun text(s: String) { if (inV) v.append(s) }
    })
    if (rows.isEmpty()) return emptyList()
    val width = rows.values.maxOf { (it.keys.maxOrNull() ?: -1) + 1 }
    return (0..rows.lastKey()).map { r -> rows[r].let { cells -> List(width) { cells?.get(it) ?: "" } } }
}

/** Cada diapositiva como lista de párrafos de texto, en el orden de la presentación. */
fun readPptx(input: InputStream): List<List<String>> {
    val files = unzip(input) { it.startsWith("ppt/") && (it.endsWith(".xml") || it.endsWith(".rels")) }
    val relMap = rels(files["ppt/_rels/presentation.xml.rels"])
    val order = mutableListOf<String>()
    sax(files["ppt/presentation.xml"], object : Xml() {
        override fun start(name: String, a: Attributes) {
            if (name == "sldId") relMap[a.relId()]?.let { order += target("ppt/", it) }
        }
    })
    return order.map { path ->
        val paras = mutableListOf<String>()
        val p = StringBuilder()
        var inT = false
        sax(files[path], object : Xml() {
            override fun start(name: String, a: Attributes) {
                when (name) { "p" -> p.clear(); "t" -> inT = true; "br" -> p.append('\n') }
            }
            override fun end(name: String) {
                when (name) { "t" -> inT = false; "p" -> if (p.isNotBlank()) paras += p.toString().trim() }
            }
            override fun text(s: String) { if (inT) p.append(s) }
        })
        paras
    }
}

/** UTF-8 (con o sin BOM); si no es UTF-8 válido, Windows-1252 (archivos viejos de Windows). */
fun readText(input: InputStream): String {
    val bytes = input.use { it.readNBytesCompat(MAX_TEXT_BYTES) }
    val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
    val buf = ByteBuffer.wrap(bytes, start, bytes.size - start)
    return try {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(buf).toString()
    } catch (e: CharacterCodingException) {
        String(bytes, start, bytes.size - start, charset("windows-1252"))
    }
}

private fun InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < max) {
        val n = read(buf, 0, minOf(buf.size, max - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
