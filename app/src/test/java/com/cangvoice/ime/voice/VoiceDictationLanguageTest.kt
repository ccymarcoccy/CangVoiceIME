package com.cangvoice.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceDictationLanguageTest {

    @Test
    fun cantoneseModeIncludesEnglishAndMandarinFallbacks() {
        val langs = VoiceDictationManager.allowedLanguagesFor(VoiceDictationManager.LANG_CANTONESE)
        assertEquals(VoiceDictationManager.LANG_CANTONESE, langs.first())
        assertTrue(langs.contains(VoiceDictationManager.LANG_ENGLISH))
        assertTrue(langs.contains(VoiceDictationManager.LANG_MANDARIN))
    }

    @Test
    fun englishModeIncludesCantoneseAndMandarinFallbacks() {
        val langs = VoiceDictationManager.allowedLanguagesFor(VoiceDictationManager.LANG_ENGLISH)
        assertEquals(VoiceDictationManager.LANG_ENGLISH, langs.first())
        assertTrue(langs.contains(VoiceDictationManager.LANG_CANTONESE))
        assertTrue(langs.contains(VoiceDictationManager.LANG_MANDARIN))
    }

    @Test
    fun badgesReflectBilingualDetection() {
        assertEquals("粵/EN", VoiceDictationManager.shortBadge(VoiceDictationManager.LANG_CANTONESE))
        assertEquals("EN/粵", VoiceDictationManager.shortBadge(VoiceDictationManager.LANG_ENGLISH))
        assertEquals("國/EN", VoiceDictationManager.shortBadge(VoiceDictationManager.LANG_MANDARIN))
    }
}
