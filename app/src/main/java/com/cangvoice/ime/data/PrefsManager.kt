package com.cangvoice.ime.data

import android.content.Context
import android.content.SharedPreferences
import com.cangvoice.ime.model.ClipboardItem
import com.cangvoice.ime.model.InputMode
import com.cangvoice.ime.model.PunctuationRule
import org.json.JSONObject

class PrefsManager(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (!prefs.getBoolean(KEY_MIGRATION_203, false)) {
            val editor = prefs.edit()
            // Apply new v2.0.3 defaults cleanly on upgrade without overriding future user tweaks
            editor.putBoolean(KEY_ENTER_SENDS_MULTILINE, false)
            if (!prefs.contains(KEY_HEIGHT_PERCENT) || prefs.getInt(KEY_HEIGHT_PERCENT, 100) == 100) {
                editor.putInt(KEY_HEIGHT_PERCENT, DEFAULT_HEIGHT_PERCENT)
            }
            editor.putBoolean(KEY_MIGRATION_203, true)
            editor.apply()
        }
    }

    var cangjieVersion: Int
        get() = prefs.getInt(KEY_CJ_VERSION, 3)
        set(value) = prefs.edit().putInt(KEY_CJ_VERSION, if (value == 5) 5 else 3).apply()

    var keyboardHeightPercent: Int
        get() = prefs.getInt(KEY_HEIGHT_PERCENT, DEFAULT_HEIGHT_PERCENT).coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)
        set(value) = prefs.edit().putInt(KEY_HEIGHT_PERCENT, value.coerceIn(MIN_HEIGHT_PERCENT, MAX_HEIGHT_PERCENT)).apply()

    var keyFontScalePercent: Int
        get() = prefs.getInt(KEY_FONT_SCALE_PERCENT, 100).coerceIn(80, 135)
        set(value) = prefs.edit().putInt(KEY_FONT_SCALE_PERCENT, value.coerceIn(80, 135)).apply()

    var keyboardWidthPercent: Int
        get() = prefs.getInt(KEY_WIDTH_PERCENT, 100).coerceIn(80, 100)
        set(value) = prefs.edit().putInt(KEY_WIDTH_PERCENT, value.coerceIn(80, 100)).apply()

    /** 0 = left, 1 = center, 2 = right (used when width < 100%) */
    var keyboardAlign: Int
        get() = prefs.getInt(KEY_WIDTH_ALIGN, 1).coerceIn(0, 2)
        set(value) = prefs.edit().putInt(KEY_WIDTH_ALIGN, value.coerceIn(0, 2)).apply()

    /** Vertical lift from bottom edge in dp (0..80) */
    var bottomPaddingDp: Int
        get() = prefs.getInt(KEY_BOTTOM_PADDING_DP, 6).coerceIn(0, 80)
        set(value) = prefs.edit().putInt(KEY_BOTTOM_PADDING_DP, value.coerceIn(0, 80)).apply()

    var clipboardAutoSync: Boolean
        get() = prefs.getBoolean(KEY_CLIPBOARD_AUTO_SYNC, true)
        set(value) = prefs.edit().putBoolean(KEY_CLIPBOARD_AUTO_SYNC, value).apply()

    var clipboardAutoExpire: Boolean
        get() = prefs.getBoolean(KEY_CLIPBOARD_AUTO_EXPIRE, false)
        set(value) = prefs.edit().putBoolean(KEY_CLIPBOARD_AUTO_EXPIRE, value).apply()

    fun getClipboardItems(): List<ClipboardItem> {
        val raw = prefs.getString(KEY_CLIPBOARD_ITEMS, null) ?: return emptyList()
        return ClipboardItem.listFromJsonString(raw)
    }

    fun saveClipboardItems(items: List<ClipboardItem>) {
        prefs.edit().putString(KEY_CLIPBOARD_ITEMS, ClipboardItem.listToJsonString(items)).apply()
    }

    var hapticStrength: Int
        get() = prefs.getInt(KEY_HAPTIC_STRENGTH, 45).coerceIn(0, 100)
        set(value) = prefs.edit().putInt(KEY_HAPTIC_STRENGTH, value.coerceIn(0, 100)).apply()

    var lastInputMode: InputMode
        get() = InputMode.fromName(prefs.getString(KEY_LAST_MODE, InputMode.CANGJIE.name))
        set(value) = prefs.edit().putString(KEY_LAST_MODE, value.name).apply()

    var autoCapEnglish: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CAP_EN, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CAP_EN, value).apply()

    var updateFeedUrl: String
        get() = prefs.getString(KEY_UPDATE_FEED_URL, DEFAULT_UPDATE_FEED_URL).orEmpty()
        set(value) = prefs.edit().putString(KEY_UPDATE_FEED_URL, value.trim()).apply()

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()

    var keyboardThemeId: String
        get() = prefs.getString(KEY_THEME_ID, "system") ?: "system"
        set(value) = prefs.edit().putString(KEY_THEME_ID, value).apply()

    var keycapLayoutId: String
        get() = prefs.getString(KEY_KEYCAP_LAYOUT, "radical_primary") ?: "radical_primary"
        set(value) = prefs.edit().putString(KEY_KEYCAP_LAYOUT, value).apply()

    var showNumberRow: Boolean
        get() = prefs.getBoolean(KEY_SHOW_NUMBER_ROW, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_NUMBER_ROW, value).apply()

    /** "auto" | "yue-Hant-HK" | "en-US" | "cmn-Hant-TW" */
    var voiceDefaultLang: String
        get() = prefs.getString(KEY_VOICE_DEFAULT_LANG, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_VOICE_DEFAULT_LANG, value).apply()

    var voiceAutoStopOnPause: Boolean
        get() = prefs.getBoolean(KEY_VOICE_AUTO_STOP, false)
        set(value) = prefs.edit().putBoolean(KEY_VOICE_AUTO_STOP, value).apply()

    var voiceLiveStreaming: Boolean
        get() = prefs.getBoolean(KEY_VOICE_LIVE_STREAM, true)
        set(value) = prefs.edit().putBoolean(KEY_VOICE_LIVE_STREAM, value).apply()

    /** Smart Cantonese/English auto-punctuation on final speech results (never doubles spoken punctuation) */
    var voiceAutoPunctuation: Boolean
        get() = prefs.getBoolean(KEY_VOICE_AUTO_PUNCT, true)
        set(value) = prefs.edit().putBoolean(KEY_VOICE_AUTO_PUNCT, value).apply()

    /** Default false (suggest-only) so HK Cantonese romanization like mgoi/ngo is never overwritten unless opted in */
    var englishAutoCorrect: Boolean
        get() = prefs.getBoolean(KEY_EN_AUTO_CORRECT, false)
        set(value) = prefs.edit().putBoolean(KEY_EN_AUTO_CORRECT, value).apply()

    /** Double-tapping space in English mode inserts ". " */
    var doubleSpacePeriod: Boolean
        get() = prefs.getBoolean(KEY_DOUBLE_SPACE_PERIOD, true)
        set(value) = prefs.edit().putBoolean(KEY_DOUBLE_SPACE_PERIOD, value).apply()

    /** Default false so Enter key inserts a newline instead of immediately sending chat messages */
    var enterSendsInMultiline: Boolean
        get() = prefs.getBoolean(KEY_ENTER_SENDS_MULTILINE, false)
        set(value) = prefs.edit().putBoolean(KEY_ENTER_SENDS_MULTILINE, value).apply()

    var translateSourceLang: String
        get() = prefs.getString(KEY_TRANSLATE_SRC, "auto") ?: "auto"
        set(value) = prefs.edit().putString(KEY_TRANSLATE_SRC, value).apply()

    var translateTargetLang: String
        get() = prefs.getString(KEY_TRANSLATE_TGT, "en") ?: "en"
        set(value) = prefs.edit().putString(KEY_TRANSLATE_TGT, value).apply()

    fun getToolbarItems(): List<com.cangvoice.ime.model.ToolbarItemState> =
        com.cangvoice.ime.model.ToolbarConfigLogic.parse(prefs.getString(KEY_TOOLBAR_CONFIG, null))

    fun saveToolbarItems(items: List<com.cangvoice.ime.model.ToolbarItemState>) {
        prefs.edit().putString(
            KEY_TOOLBAR_CONFIG,
            com.cangvoice.ime.model.ToolbarConfigLogic.serialize(items)
        ).apply()
    }

    fun resetToolbarItems() {
        prefs.edit().remove(KEY_TOOLBAR_CONFIG).apply()
    }

    fun getPunctuationRules(): List<PunctuationRule> {
        val raw = prefs.getString(KEY_PUNCT_RULES, null)
        return if (raw.isNullOrBlank()) {
            PunctuationRule.defaultRules()
        } else {
            val loaded = PunctuationRule.listFromJsonString(raw)
            val merged = PunctuationRule.mergeMissingDefaults(loaded)
            if (merged.size != loaded.size) {
                savePunctuationRules(merged)
            }
            merged
        }
    }

    fun savePunctuationRules(rules: List<PunctuationRule>) {
        prefs.edit().putString(KEY_PUNCT_RULES, PunctuationRule.listToJsonString(rules)).apply()
    }

    fun resetPunctuationRules() {
        prefs.edit().remove(KEY_PUNCT_RULES).apply()
    }

    fun getRecentEmojis(): List<String> {
        val raw = prefs.getString(KEY_RECENT_EMOJIS, null).orEmpty()
        if (raw.isBlank()) return DEFAULT_RECENT_EMOJIS
        return raw.split("\t").filter { it.isNotEmpty() }.take(36)
    }

    fun addRecentEmoji(emoji: String) {
        val updated = mutableListOf(emoji)
        getRecentEmojis().forEach { if (it != emoji) updated.add(it) }
        prefs.edit().putString(KEY_RECENT_EMOJIS, updated.take(36).joinToString("\t")).apply()
    }

    fun loadCharFrequencies(): MutableMap<String, Int> {
        val result = mutableMapOf<String, Int>()
        val raw = prefs.getString(KEY_CHAR_FREQ, null) ?: return result
        return try {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                result[k] = json.optInt(k, 0)
            }
            result
        } catch (_: Exception) {
            result
        }
    }

    fun saveCharFrequencies(map: Map<String, Int>) {
        // Cap stored entries to keep SharedPreferences compact
        val trimmed = if (map.size > 1500) {
            map.entries.sortedByDescending { it.value }.take(1200).associate { it.key to it.value }
        } else {
            map
        }
        val json = JSONObject()
        trimmed.forEach { (k, v) -> json.put(k, v) }
        prefs.edit().putString(KEY_CHAR_FREQ, json.toString()).apply()
    }

    var personalLearningEnabled: Boolean
        get() = prefs.getBoolean(KEY_PERSONAL_LEARNING_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_PERSONAL_LEARNING_ENABLED, value).apply()

    fun loadPersonalNgramsJson(): String? = prefs.getString(KEY_PERSONAL_NGRAMS, null)

    fun savePersonalNgramsJson(json: String) {
        prefs.edit().putString(KEY_PERSONAL_NGRAMS, json).apply()
    }

    fun clearPersonalNgrams() {
        prefs.edit().remove(KEY_PERSONAL_NGRAMS).apply()
    }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        const val PREFS_NAME = "cangvoice_prefs"
        const val KEY_CJ_VERSION = "cj_version"
        const val KEY_HEIGHT_PERCENT = "keyboard_height_percent"
        const val KEY_FONT_SCALE_PERCENT = "key_font_scale_percent"
        const val KEY_WIDTH_PERCENT = "keyboard_width_percent"
        const val KEY_WIDTH_ALIGN = "keyboard_width_align"
        const val KEY_BOTTOM_PADDING_DP = "keyboard_bottom_padding_dp"
        const val KEY_CLIPBOARD_AUTO_SYNC = "clipboard_auto_sync"
        const val KEY_CLIPBOARD_AUTO_EXPIRE = "clipboard_auto_expire"
        const val KEY_CLIPBOARD_ITEMS = "clipboard_items"
        const val KEY_HAPTIC_STRENGTH = "haptic_strength"
        const val KEY_LAST_MODE = "last_input_mode"
        const val KEY_AUTO_CAP_EN = "auto_cap_english"
        const val KEY_UPDATE_FEED_URL = "update_feed_url"
        const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        const val KEY_THEME_ID = "keyboard_theme_id"
        const val KEY_KEYCAP_LAYOUT = "cangjie_keycap_layout"
        const val KEY_SHOW_NUMBER_ROW = "show_number_row"
        const val KEY_TOOLBAR_CONFIG = "toolbar_config"
        const val KEY_VOICE_DEFAULT_LANG = "voice_default_lang"
        const val KEY_VOICE_AUTO_STOP = "voice_auto_stop_on_pause"
        const val KEY_VOICE_LIVE_STREAM = "voice_live_stream"
        const val KEY_VOICE_AUTO_PUNCT = "voice_auto_punctuation"
        const val KEY_EN_AUTO_CORRECT = "english_auto_correct"
        const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period"
        const val KEY_ENTER_SENDS_MULTILINE = "enter_sends_in_multiline"
        const val KEY_TRANSLATE_SRC = "translate_source_lang"
        const val KEY_TRANSLATE_TGT = "translate_target_lang"
        const val KEY_PERSONAL_LEARNING_ENABLED = "personal_learning_enabled"
        const val KEY_PERSONAL_NGRAMS = "personal_ngrams_json"
        const val DEFAULT_UPDATE_FEED_URL =
            "https://raw.githubusercontent.com/ccymarcoccy/CangVoiceIME/ota/version.json"
        const val KEY_PUNCT_RULES = "punctuation_rules"
        const val KEY_RECENT_EMOJIS = "recent_emojis"
        const val KEY_CHAR_FREQ = "char_freq"
        const val KEY_MIGRATION_203 = "migrated_v203_defaults"

        const val MIN_HEIGHT_PERCENT = 65
        const val MAX_HEIGHT_PERCENT = 140
        const val DEFAULT_HEIGHT_PERCENT = 85

        private val DEFAULT_RECENT_EMOJIS = listOf(
            "😂", "❤️", "👍", "🙏", "😊", "😭", "🥰", "🤣",
            "😘", "🎉", "👏", "🔥", "✨", "🤔", "😅", "👌",
            "💪", "😁", "🥺", "😍", "😎", "🥳", "🤗", "💯"
        )
    }
}
