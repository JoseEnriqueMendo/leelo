package com.lectorpdf.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionTest {
    // Dos líneas: "ab cd" arriba y "ef" abajo (cajas de 0.1 de ancho, 0.05 de alto).
    private fun box(col: Int, line: Int) = Rect(col * 0.1f, line * 0.1f, col * 0.1f + 0.1f, line * 0.1f + 0.05f)
    private val boxes = listOf(box(0, 0), box(1, 0), null, box(3, 0), box(4, 0), null, box(0, 1), box(1, 1))

    @Test fun nearestPrefersSameLine() {
        assertEquals(1, nearestChar(boxes, Offset(0.15f, 0.02f)))   // dentro de "b"
        assertEquals(4, nearestChar(boxes, Offset(0.9f, 0.03f)))    // a la derecha de la línea 1 → "d"
        assertEquals(6, nearestChar(boxes, Offset(0.02f, 0.12f)))   // dentro de "e"
        assertEquals(null, nearestChar(listOf(null, null), Offset(0f, 0f)))
    }

    @Test fun oneRectPerLine() {
        val rects = lineRects(listOfNotNull(*boxes.toTypedArray()))
        assertEquals(listOf(Rect(0f, 0f, 0.5f, 0.05f), Rect(0f, 0.1f, 0.2f, 0.15f)), rects)
    }
}
