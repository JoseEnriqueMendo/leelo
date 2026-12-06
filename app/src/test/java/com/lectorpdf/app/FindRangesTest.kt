package com.lectorpdf.app

import org.junit.Assert.assertEquals
import org.junit.Test

class FindRangesTest {
    @Test fun findsAllIgnoringCaseAndAccentsWithOriginalIndices() {
        val text = "El PRÍNCIPE y el príncipe"
        assertEquals(listOf(3..10, 17..24), findRanges(text, "principe"))
        assertEquals("PRÍNCIPE", text.substring(3..10))
    }

    @Test fun emptyQueryFindsNothing() = assertEquals(emptyList<IntRange>(), findRanges("abc", "  "))

    @Test fun noOverlapAndNoMatch() {
        assertEquals(listOf(0..1, 2..3), findRanges("aaaa", "aa"))
        assertEquals(emptyList<IntRange>(), findRanges("recibo", "factura"))
    }
}
