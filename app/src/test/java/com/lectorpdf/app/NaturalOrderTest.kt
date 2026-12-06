package com.lectorpdf.app

import org.junit.Assert.assertEquals
import org.junit.Test

class NaturalOrderTest {
    @Test fun numbersSortAsNumbers() {
        val names = listOf("R01-E001-10.pdf", "R01-E001-7.pdf", "R01-E001-18.pdf", "R01-E001-9.pdf")
        assertEquals(
            listOf("R01-E001-7.pdf", "R01-E001-9.pdf", "R01-E001-10.pdf", "R01-E001-18.pdf"),
            names.sortedWith(naturalOrder),
        )
    }

    @Test fun volumesAndAccents() {
        // Con compareTo simple "Árbol" iría después de "zeta".
        val names = listOf("(VOL 10) b", "zeta", "Árbol", "(VOL 2) a", "banana")
        assertEquals(listOf("(VOL 2) a", "(VOL 10) b", "Árbol", "banana", "zeta"), names.sortedWith(naturalOrder))
    }

    @Test fun hugeNumbersDoNotOverflow() {
        assertEquals(-1, Integer.signum(naturalOrder.compare("99999999999999999999 a", "100000000000000000000 a")))
    }
}
