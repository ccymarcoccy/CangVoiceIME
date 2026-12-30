package com.cangvoice.ime.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Represents a spoken-word -> punctuation symbol, emoji, or editor command mapping.
 *
 * Supported [command] values:
 * - "DELETE_LAST_SENTENCE": removes text back to the previous sentence boundary
 * - "DELETE_LAST_CHAR": removes one character/grapheme
 * - "CLEAR_SESSION": removes everything dictated in the current voice segment
 * - "UNDO_PUNCT": reverts the last spoken-punctuation conversion back to literal words
 * - "SUBMIT_ENTER": triggers Enter / Send action in the target app (disabled by default to avoid accidents)
 */
data class PunctuationRule(
    val id: String,
    val spoken: String,
    val output: String,
    val command: String? = null,
    val enabled: Boolean = true,
    val isEnglish: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("spoken", spoken)
        put("output", output)
        if (command != null) put("command", command)
        put("enabled", enabled)
        put("isEnglish", isEnglish)
    }

    companion object {
        const val CMD_DELETE_LAST_SENTENCE = "DELETE_LAST_SENTENCE"
        const val CMD_DELETE_LAST_CHAR = "DELETE_LAST_CHAR"
        const val CMD_CLEAR_SESSION = "CLEAR_SESSION"
        const val CMD_UNDO_PUNCT = "UNDO_PUNCT"
        const val CMD_SUBMIT_ENTER = "SUBMIT_ENTER"

        fun fromJson(obj: JSONObject): PunctuationRule = PunctuationRule(
            id = obj.optString("id", "${obj.optString("spoken")}_${System.nanoTime()}"),
            spoken = obj.optString("spoken"),
            output = obj.optString("output"),
            command = if (obj.isNull("command") || !obj.has("command")) null else obj.optString("command").ifEmpty { null },
            enabled = obj.optBoolean("enabled", true),
            isEnglish = obj.optBoolean("isEnglish", false)
        )

        fun listToJsonString(rules: List<PunctuationRule>): String {
            val arr = JSONArray()
            rules.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJsonString(json: String): List<PunctuationRule> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        add(fromJson(arr.getJSONObject(i)))
                    }
                }
            } catch (_: Exception) {
                defaultRules()
            }
        }

        /**
         * Preserves all user-customized / disabled existing rules while appending
         * newly introduced default rules (by ID) on app upgrades.
         */
        fun mergeMissingDefaults(existing: List<PunctuationRule>): List<PunctuationRule> {
            val existingIds = existing.map { it.id }.toHashSet()
            val missing = defaultRules().filter { it.id !in existingIds }
            return if (missing.isEmpty()) existing else existing + missing
        }

        fun defaultRules(): List<PunctuationRule> = listOf(
            // Cantonese / Traditional Chinese spoken punctuation
            PunctuationRule("zh_comma", "逗號", "，"),
            PunctuationRule("zh_comma_alt", "點號", "，"),
            PunctuationRule("zh_period", "句號", "。"),
            PunctuationRule("zh_question", "問號", "？"),
            PunctuationRule("zh_excl_1", "感嘆號", "！"),
            PunctuationRule("zh_excl_2", "驚嘆號", "！"),
            PunctuationRule("zh_excl_3", "嘆號", "！"),
            PunctuationRule("zh_colon", "冒號", "："),
            PunctuationRule("zh_semicolon", "分號", "；"),
            PunctuationRule("zh_enum_comma", "頓號", "、"),
            PunctuationRule("zh_open_paren", "開括號", "（"),
            PunctuationRule("zh_close_paren", "關括號", "）"),
            PunctuationRule("zh_open_paren2", "左括號", "（"),
            PunctuationRule("zh_close_paren2", "右括號", "）"),
            PunctuationRule("zh_open_quote", "開引號", "「"),
            PunctuationRule("zh_close_quote", "關引號", "」"),
            PunctuationRule("zh_open_dquote", "開雙引號", "『"),
            PunctuationRule("zh_close_dquote", "關雙引號", "』"),
            PunctuationRule("zh_open_book", "開書名號", "《"),
            PunctuationRule("zh_close_book", "關書名號", "》"),
            PunctuationRule("zh_open_sq", "開方括號", "【"),
            PunctuationRule("zh_close_sq", "關方括號", "】"),
            PunctuationRule("zh_ellipsis_1", "省略號", "……"),
            PunctuationRule("zh_ellipsis_2", "點點點", "……"),
            PunctuationRule("zh_dash", "破折號", "——"),
            PunctuationRule("zh_tilde", "波浪號", "～"),
            PunctuationRule("zh_slash", "斜線", "/"),
            PunctuationRule("zh_backslash", "反斜線", "\\"),
            PunctuationRule("zh_underscore", "底線", "_"),
            PunctuationRule("zh_hash", "井號", "#"),
            PunctuationRule("zh_at_1", "小老鼠", "@"),
            PunctuationRule("zh_at_2", "at號", "@"),
            PunctuationRule("zh_percent_1", "百分號", "%"),
            PunctuationRule("zh_percent_2", "巴仙", "%"),
            PunctuationRule("zh_dollar", "錢號", "$"),
            PunctuationRule("zh_plus", "加號", "+"),
            PunctuationRule("zh_minus", "減號", "-"),
            PunctuationRule("zh_equals", "等號", "="),
            PunctuationRule("zh_space", "空一格", " "),
            PunctuationRule("zh_space_2", "空兩格", "  "),
            PunctuationRule("zh_space_alt", "空格", " "),

            // Quick spoken emojis (Cantonese)
            PunctuationRule("zh_emoji_laugh", "笑喊", "😂"),
            PunctuationRule("zh_emoji_thumb", "俾讚", "👍"),
            PunctuationRule("zh_emoji_heart", "心心", "❤️"),
            PunctuationRule("zh_emoji_pray", "合十", "🙏"),

            // Cantonese newline / paragraph / editing commands
            PunctuationRule("zh_new_para_1", "開新段", "\n\n"),
            PunctuationRule("zh_new_para_2", "分段", "\n\n"),
            PunctuationRule("zh_new_para_3", "新段落", "\n\n"),
            PunctuationRule("zh_new_line_1", "開新行", "\n"),
            PunctuationRule("zh_new_line_2", "下一行", "\n"),
            PunctuationRule("zh_new_line_3", "換行", "\n"),
            PunctuationRule("zh_del_sent_1", "刪除上一句", "", command = CMD_DELETE_LAST_SENTENCE),
            PunctuationRule("zh_del_sent_2", "刪咗上一句", "", command = CMD_DELETE_LAST_SENTENCE),
            PunctuationRule("zh_del_sent_3", "取消上一句", "", command = CMD_DELETE_LAST_SENTENCE),
            PunctuationRule("zh_del_char", "刪除上一個字", "", command = CMD_DELETE_LAST_CHAR),
            PunctuationRule("zh_del_char_2", "退格", "", command = CMD_DELETE_LAST_CHAR),
            PunctuationRule("zh_undo_punct", "還原標點", "", command = CMD_UNDO_PUNCT),
            PunctuationRule("zh_clear", "全部刪除", "", command = CMD_CLEAR_SESSION),
            // Optional voice send (disabled by default to prevent accidental message sends)
            PunctuationRule("zh_submit_send", "語音傳送", "", command = CMD_SUBMIT_ENTER, enabled = false),

            // English spoken punctuation & symbols
            PunctuationRule("en_new_para", "new paragraph", "\n\n", isEnglish = true),
            PunctuationRule("en_new_line", "new line", "\n", isEnglish = true),
            PunctuationRule("en_question", "question mark", "? ", isEnglish = true),
            PunctuationRule("en_excl_1", "exclamation mark", "! ", isEnglish = true),
            PunctuationRule("en_excl_2", "exclamation point", "! ", isEnglish = true),
            PunctuationRule("en_full_stop", "full stop", ". ", isEnglish = true),
            PunctuationRule("en_period", "period", ". ", isEnglish = true),
            PunctuationRule("en_semicolon", "semicolon", "; ", isEnglish = true),
            PunctuationRule("en_colon", "colon", ": ", isEnglish = true),
            PunctuationRule("en_comma", "comma", ", ", isEnglish = true),
            PunctuationRule("en_open_paren", "open parenthesis", " (", isEnglish = true),
            PunctuationRule("en_close_paren", "close parenthesis", ") ", isEnglish = true),
            PunctuationRule("en_open_bracket", "open bracket", " (", isEnglish = true),
            PunctuationRule("en_close_bracket", "close bracket", ") ", isEnglish = true),
            PunctuationRule("en_open_quote", "open quote", " \"", isEnglish = true),
            PunctuationRule("en_close_quote", "close quote", "\" ", isEnglish = true),
            PunctuationRule("en_ellipsis", "ellipsis", "... ", isEnglish = true),
            PunctuationRule("en_dash", "dash", " — ", isEnglish = true),
            PunctuationRule("en_at_sign", "at sign", "@", isEnglish = true),
            PunctuationRule("en_hashtag", "hashtag", "#", isEnglish = true),
            PunctuationRule("en_percent", "percent", "%", isEnglish = true),
            PunctuationRule("en_dollar", "dollar sign", "$", isEnglish = true),
            PunctuationRule("en_underscore", "underscore", "_", isEnglish = true),
            PunctuationRule("en_backspace", "backspace", "", command = CMD_DELETE_LAST_CHAR, isEnglish = true),
            PunctuationRule("en_del_sent", "delete last sentence", "", command = CMD_DELETE_LAST_SENTENCE, isEnglish = true)
        )
    }
}
