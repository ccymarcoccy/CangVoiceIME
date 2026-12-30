package com.cangvoice.ime.voice

/**
 * Pure Kotlin helper for Gboard-grade voice text formatting:
 * - Smart spacing between existing text and newly dictated English/numeric text
 * - Auto-capitalization at sentence boundaries for English dictation
 */
object VoiceTextFormatter {
    fun formatForInsertion(
        textBeforeCursor: String,
        dictatedText: String,
        isEnglishMode: Boolean
    ): String {
        if (dictatedText.isEmpty()) return ""
        var out = dictatedText

        // Auto-capitalize first ASCII letter at sentence start in English mode
        if (isEnglishMode && shouldCapitalizeAfter(textBeforeCursor)) {
            val idx = out.indexOfFirst { it.isLetter() }
            if (idx >= 0 && out[idx].code < 128 && out[idx].isLowerCase()) {
                out = out.substring(0, idx) + out[idx].uppercaseChar() + out.substring(idx + 1)
            }
        }

        // Insert a single space when continuing ASCII word after ASCII word/punctuation
        if (needsLeadingSpace(textBeforeCursor, out)) {
            out = " $out"
        }

        return out
    }

    fun shouldCapitalizeAfter(before: String): Boolean {
        if (before.isEmpty()) return true
        val trimmed = before.trimEnd(' ', '\t')
        if (trimmed.isEmpty()) return true
        val last = trimmed.last()
        return last == '\n' || last == '.' || last == '?' || last == '!' ||
            last == '。' || last == '？' || last == '！'
    }

    fun needsLeadingSpace(before: String, incoming: String): Boolean {
        if (before.isEmpty() || incoming.isEmpty()) return false
        val last = before.last()
        val first = incoming.first()
        if (last.isWhitespace() || first.isWhitespace()) return false
        // Do not add space before any punctuation
        if (first in ",.;:?!)]}，。？！：；、）》」』") return false
        // Add space between two ASCII word/number tokens OR after English punctuation followed by ASCII word
        val lastIsAsciiWord = (last.isLetterOrDigit() && last.code < 128) || last in ".?!,;:"
        val firstIsAsciiWord = first.isLetterOrDigit() && first.code < 128
        return lastIsAsciiWord && firstIsAsciiWord
    }
}
