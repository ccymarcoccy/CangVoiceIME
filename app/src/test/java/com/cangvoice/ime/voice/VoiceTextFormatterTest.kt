package com.cangvoice.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceTextFormatterTest {
    @Test
    fun autoCapitalizesEnglishAtSentenceStart() {
        assertEquals("Hello world", VoiceTextFormatter.formatForInsertion("", "hello world", isEnglishMode = true))
        assertEquals(" Next line", VoiceTextFormatter.formatForInsertion("Done.", "next line", isEnglishMode = true))
        assertEquals("Next line", VoiceTextFormatter.formatForInsertion("Done. ", "next line", isEnglishMode = true))
    }

    @Test
    fun addsSmartSpaceBetweenEnglishWordsOnly() {
        assertEquals(" world", VoiceTextFormatter.formatForInsertion("hello", "world", isEnglishMode = true))
        assertEquals(", world", VoiceTextFormatter.formatForInsertion("hello", ", world", isEnglishMode = true))
        assertEquals("你好", VoiceTextFormatter.formatForInsertion("我講", "你好", isEnglishMode = false))
    }
}
