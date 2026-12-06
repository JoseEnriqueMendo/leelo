package com.lectorpdf.app

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocsTest {
    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> files.forEach { (n, s) -> z.putNextEntry(ZipEntry(n)); z.write(s.toByteArray()); z.closeEntry() } }
    }.toByteArray().inputStream()

    @Test fun docx() {
        val doc = """<w:document xmlns:w="w"><w:body>
            <w:p><w:pPr><w:pStyle w:val="Ttulo1"/></w:pPr><w:r><w:t>Capítulo</w:t></w:r></w:p>
            <w:p/><w:p/>
            <w:p><w:r><w:rPr><w:b/></w:rPr><w:t>Hola</w:t></w:r><w:r><w:t xml:space="preserve"> mundo</w:t></w:r></w:p>
        </w:body></w:document>"""
        val p = readDocx(zip("word/document.xml" to doc))
        assertEquals(3, p.size) // dos párrafos vacíos seguidos → uno
        assertEquals(1, p[0].heading)
        assertEquals(listOf(Run("Hola", true), Run(" mundo", false)), p[2].runs)
    }

    @Test fun xlsx() {
        val p = readXlsx(zip(
            "xl/workbook.xml" to """<workbook xmlns:r="r"><sheets><sheet name="Ventas" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst><si><t>Producto</t></si><si><r><t>Pre</t></r><r><t>cio</t></r></si></sst>""",
            "xl/worksheets/sheet1.xml" to """<worksheet><sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
                <row r="3"><c r="A3" t="inlineStr"><is><t>Pan</t></is></c><c r="C3"><v>2.0</v></c></row>
            </sheetData></worksheet>""",
        ))
        assertEquals("Ventas", p.single().name)
        assertEquals(listOf(listOf("Producto", "", "Precio"), listOf("", "", ""), listOf("Pan", "", "2")), p.single().rows)
        assertEquals(27, colIndex("AB12"))
    }

    @Test fun pptx() {
        val slide = { t: String -> """<p:sld><a:p><a:r><a:t>$t</a:t></a:r></a:p><a:p/></p:sld>""" }
        val p = readPptx(zip(
            "ppt/presentation.xml" to """<p:presentation><p:sldIdLst><p:sldId id="256" r:id="rId3"/><p:sldId id="257" r:id="rId2"/></p:sldIdLst></p:presentation>""",
            "ppt/_rels/presentation.xml.rels" to """<Relationships><Relationship Id="rId2" Target="slides/slide1.xml"/><Relationship Id="rId3" Target="slides/slide2.xml"/></Relationships>""",
            "ppt/slides/slide1.xml" to slide("Uno"), "ppt/slides/slide2.xml" to slide("Dos"),
        ))
        assertEquals(listOf(listOf("Dos"), listOf("Uno")), p) // orden de la presentación, no del nombre de archivo
    }

    @Test fun textEncodings() {
        assertEquals("ñandú", readText(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()).plus("ñandú".toByteArray()).inputStream()))
        assertEquals("ñandú", readText("ñandú".toByteArray(charset("windows-1252")).inputStream()))
    }

    @Test fun types() {
        assertEquals(DocType.EXCEL, docType("Informe.XLSX"))
        assertEquals(null, docType("foto.jpg"))
        assertEquals(true, isLegacy("viejo.doc"))
    }
}
