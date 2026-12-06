package com.lectorpdf.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChunkTextTest {
    @Test fun joinsHyphenatedWordsAndNormalizesSpaces() {
        assertEquals(listOf("El príncipe del círculo."), chunkText("El prín-\ncipe   del\n círculo."))
    }

    @Test fun blankGivesNothing() = assertEquals(emptyList<String>(), chunkText("  \n "))

    @Test fun splitsLongTextAtSentencesWithinLimit() {
        val text = (1..200).joinToString(" ") { "Frase número $it." }
        val chunks = chunkText(text, max = 300)
        assertTrue(chunks.all { it.length <= 300 })
        assertTrue(chunks.all { it.endsWith(".") }) // corta en fin de frase
        assertEquals(text, chunks.joinToString(" "))  // no se pierde nada
    }
}
