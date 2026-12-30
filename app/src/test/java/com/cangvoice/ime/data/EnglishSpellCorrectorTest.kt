package com.cangvoice.ime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnglishSpellCorrectorTest {

    private val corrector = EnglishSpellCorrector(
        listOf(
            "the", "and", "to", "hello", "receive", "tomorrow", "meeting",
            "thanks", "please", "people", "friend", "from", "form"
        )
    )

    @Test
    fun correctsAdjacentTranspositionAndPreservesCasing() {
        val res = corrector.suggest("teh", 5)
        assertEquals("the", res.autoCorrection)
        assertEquals("the", res.suggestions.first())

        val titled = corrector.suggest("Teh", 5)
        assertEquals("The", titled.autoCorrection)
    }

    @Test
    fun correctsQwertyNeighborTypoAndMissingLetter() {
        val neighbor = corrector.suggest("hellp", 5)
        assertEquals("hello", neighbor.autoCorrection)

        val missing = corrector.suggest("tomorow", 5)
        assertEquals("tomorrow", missing.autoCorrection)
    }

    @Test
    fun doesNotAutoCorrectAlreadyValidWordsOrCantoneseRomanization() {
        val valid = corrector.suggest("from", 5)
        assertNull(valid.autoCorrection)
        assertTrue(valid.suggestions.contains("from"))

        val canto = corrector.suggest("mgoi", 5)
        assertNull(canto.autoCorrection)
    }
}
