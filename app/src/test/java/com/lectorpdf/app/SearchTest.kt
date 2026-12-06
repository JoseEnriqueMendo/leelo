package com.lectorpdf.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    @Test fun ignoresCaseAndAccents() {
        val name = "(VOL 2) EL PRÍNCIPE DEL CÍRCULO.pdf"
        assertTrue(matchesQuery(name, "principe"))
        assertTrue(matchesQuery(name, "  Círculo "))
        assertTrue(matchesQuery(name, "")) // búsqueda vacía muestra todo
        assertFalse(matchesQuery(name, "diosas"))
    }
}
