package com.cangvoice.ime.voice

import com.cangvoice.ime.model.PunctuationRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenPunctuationConverterTest {
    private val converter = SpokenPunctuationConverter(PunctuationRule.defaultRules())

    @Test
    fun convertsCantonesePunctuationAndCleanup() {
        val res = converter.convert("你好 逗號 我今日好開心 句號 你呢 問號")
        assertTrue(res.wasConverted)
        assertEquals("你好，我今日好開心。你呢？", res.convertedText)
    }

    @Test
    fun convertsNewlineAndParagraphAndBrackets() {
        val res = converter.convert("第一行換行開括號備註關括號開新段第二段感嘆號")
        assertEquals("第一行\n（備註）\n\n第二段！", res.convertedText)
    }

    @Test
    fun convertsEnglishPunctuationWithWordBoundaries() {
        val res = converter.convert("Please recommend a command comma thank you question mark")
        assertEquals("Please recommend a command, thank you? ", res.convertedText)
    }

    @Test
    fun handlesMixedCantoneseAndEnglish() {
        val res = converter.convert("OK comma 我哋聽日見句號")
        assertEquals("OK, 我哋聽日見。", res.convertedText)
    }

    @Test
    fun handlesDeleteLastSentenceCommand() {
        val res = converter.convert("刪除上一句")
        assertTrue(res.wasConverted)
        assertEquals(listOf(PunctuationRule.CMD_DELETE_LAST_SENTENCE), res.commands)
        assertEquals("", res.convertedText)
    }

    @Test
    fun guardsMetaPhraseAboutPunctuationName() {
        val res = converter.convert("逗號兩個字點寫")
        assertFalse(res.wasConverted)
        assertEquals("逗號兩個字點寫", res.convertedText)
    }

    @Test
    fun honorsLongestRuleFirst() {
        val res = converter.convert("開雙引號測試關雙引號")
        assertEquals("『測試』", res.convertedText)
    }

    @Test
    fun respectsDisabledCustomRule() {
        val custom = PunctuationRule.defaultRules().map {
            if (it.id == "zh_comma") it.copy(enabled = false) else it
        }
        val c = SpokenPunctuationConverter(custom)
        val res = c.convert("你好逗號")
        assertEquals("你好逗號", res.convertedText)
    }

    @Test
    fun convertsNewSymbolsSpokenEmojisAndUndoCommand() {
        val res = converter.convert("開書名號香港故事關書名號八十巴仙笑喊俾讚")
        assertEquals("《香港故事》八十%😂👍", res.convertedText)

        val undo = converter.convert("還原標點")
        assertEquals(listOf(PunctuationRule.CMD_UNDO_PUNCT), undo.commands)

        // Default submit command is disabled to prevent accidental message sending
        val send = converter.convert("語音傳送")
        assertTrue(send.commands.isEmpty())
    }

    @Test
    fun mergesMissingDefaultRulesWithoutOverwritingUserPreference() {
        val oldList = listOf(PunctuationRule("zh_comma", "逗號", "，", enabled = false))
        val merged = PunctuationRule.mergeMissingDefaults(oldList)
        assertFalse(merged.first { it.id == "zh_comma" }.enabled)
        assertTrue(merged.any { it.id == "zh_open_book" })
        assertTrue(merged.any { it.id == "zh_undo_punct" })
    }
}
