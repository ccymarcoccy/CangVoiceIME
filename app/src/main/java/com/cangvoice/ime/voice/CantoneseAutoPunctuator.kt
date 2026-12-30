package com.cangvoice.ime.voice

/**
 * Smart Hong Kong Cantonese & English auto-punctuation for voice dictation.
 * - Strictly skips text that already ends with spoken/written punctuation or newline
 *   so it NEVER produces doubled punctuation like "？？" or "。。".
 * - Detects Cantonese question endings/phrases (未/咩/嗎/點解/幾點/邊度/係咪/得唔得/好唔好...) -> "？".
 * - Appends "。" for natural declarative Cantonese sentences (>= 4 CJK chars) or "." / "?" in English.
 */
object CantoneseAutoPunctuator {

    private val TERMINAL_CHARS = setOf(
        '，', '。', '？', '！', '：', '；', '、', '…', '—', '～', '」', '』', '）', '》',
        ',', '.', '?', '!', ':', ';', '-', ')', ']', '"', '\'', '\n'
    )

    private val HK_QUESTION_SUFFIXES = listOf(
        "得唔得", "好唔好", "係咪", "係唔係", "可唔可以", "有冇", "有無", "去唔去",
        "食咗未", "到咗未", "返嚟未", "收工未", "起身未", "放工未", "得閒未", "搞掂未",
        "點解", "點樣", "幾點", "幾多", "幾時", "邊度", "邊個", "做咩", "食咩", "講咩",
        "嗎", "嘛", "咩", "未", "呢"
    )

    private val HK_QUESTION_CONTAINS = listOf(
        "點解", "幾點", "幾多", "幾時", "邊度", "邊個", "係咪", "係唔係",
        "得唔得", "好唔好", "可唔可以", "有冇", "有無", "做咩", "食咩", "去邊"
    )

    private val EN_QUESTION_STARTERS = setOf(
        "what", "where", "when", "why", "who", "whom", "whose", "which", "how",
        "is", "are", "was", "were", "do", "does", "did", "can", "could",
        "will", "would", "should", "have", "has", "had", "may", "might"
    )

    fun apply(text: String, isEnglishMode: Boolean): String {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty()) return text

        val lastChar = trimmed.last()
        // Never double up punctuation or append right after emoji/symbol
        if (lastChar in TERMINAL_CHARS || Character.getType(lastChar) == Character.SURROGATE.toInt()) {
            return text
        }

        val cjkCount = trimmed.count { isCjk(it) }
        if (cjkCount >= 2) {
            if (isCantoneseQuestion(trimmed)) {
                return "$trimmed？"
            }
            if (cjkCount >= 4) {
                return "$trimmed。"
            }
            return text
        }

        if (isEnglishMode || trimmed.all { it.code < 128 }) {
            val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.size >= 3) {
                val first = words.first().lowercase()
                return if (first in EN_QUESTION_STARTERS) "$trimmed?" else "$trimmed."
            }
        }
        return text
    }

    private fun isCantoneseQuestion(s: String): Boolean {
        if (HK_QUESTION_SUFFIXES.any { s.endsWith(it) }) return true
        // Avoid turning short single-word fragments into questions unless clearly interrogative
        if (s.length >= 3 && HK_QUESTION_CONTAINS.any { s.contains(it) }) return true
        return false
    }

    private fun isCjk(c: Char): Boolean {
        val code = c.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF
    }
}
