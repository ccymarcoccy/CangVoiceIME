package com.cangvoice.ime.data

import org.json.JSONObject

/**
 * Pure JSON backup/restore serializer for all user preferences, learned personal
 * N-grams, char frequencies, pinned clipboard items, toolbar layout, and spoken
 * punctuation rules so switching phones never loses personalization.
 */
object SettingsBackupManager {

    private const val BACKUP_FORMAT_VERSION = 1

    data class RestoreSummary(
        val restoredPrefsCount: Int,
        val restoredNgramPairs: Int,
        val restoredRulesCount: Int
    )

    fun exportToJson(prefs: PrefsManager): String {
        val root = JSONObject()
        root.put("app", "倉語輸入")
        root.put("formatVersion", BACKUP_FORMAT_VERSION)
        root.put("exportedAtMs", System.currentTimeMillis())

        val settings = JSONObject().apply {
            put("cangjieVersion", prefs.cangjieVersion)
            put("keyboardHeightPercent", prefs.keyboardHeightPercent)
            put("keyFontScalePercent", prefs.keyFontScalePercent)
            put("keyboardWidthPercent", prefs.keyboardWidthPercent)
            put("keyboardAlign", prefs.keyboardAlign)
            put("bottomPaddingDp", prefs.bottomPaddingDp)
            put("hapticStrength", prefs.hapticStrength)
            put("autoCapEnglish", prefs.autoCapEnglish)
            put("englishAutoCorrect", prefs.englishAutoCorrect)
            put("doubleSpacePeriod", prefs.doubleSpacePeriod)
            put("enterSendsInMultiline", prefs.enterSendsInMultiline)
            put("personalLearningEnabled", prefs.personalLearningEnabled)
            put("keyboardThemeId", prefs.keyboardThemeId)
            put("keycapLayoutId", prefs.keycapLayoutId)
            put("showNumberRow", prefs.showNumberRow)
            put("clipboardAutoSync", prefs.clipboardAutoSync)
            put("clipboardAutoExpire", prefs.clipboardAutoExpire)
            put("voiceDefaultLang", prefs.voiceDefaultLang)
            put("voiceAutoStopOnPause", prefs.voiceAutoStopOnPause)
            put("voiceLiveStreaming", prefs.voiceLiveStreaming)
            put("voiceAutoPunctuation", prefs.voiceAutoPunctuation)
            put("translateSourceLang", prefs.translateSourceLang)
            put("translateTargetLang", prefs.translateTargetLang)
            put("autoCheckUpdates", prefs.autoCheckUpdates)
            put("updateFeedUrl", prefs.updateFeedUrl)
        }
        root.put("settings", settings)
        root.put("toolbarConfig", com.cangvoice.ime.model.ToolbarConfigLogic.serialize(prefs.getToolbarItems()))
        root.put("punctuationRulesJson", com.cangvoice.ime.model.PunctuationRule.listToJsonString(prefs.getPunctuationRules()))
        root.put("clipboardPinnedJson", com.cangvoice.ime.model.ClipboardItem.listToJsonString(prefs.getClipboardItems().filter { it.pinned }))
        root.put("personalNgramsJson", prefs.loadPersonalNgramsJson().orEmpty())

        val freqObj = JSONObject()
        prefs.loadCharFrequencies().forEach { (k, v) -> freqObj.put(k, v) }
        root.put("charFrequencies", freqObj)

        return root.toString(2)
    }

    fun importFromJson(prefs: PrefsManager, rawJson: String): RestoreSummary {
        val root = JSONObject(rawJson)
        if (!root.has("settings") && !root.has("personalNgramsJson")) {
            throw IllegalArgumentException("無效嘅「倉語輸入」備份檔案")
        }

        var count = 0
        root.optJSONObject("settings")?.let { s ->
            if (s.has("cangjieVersion")) { prefs.cangjieVersion = s.optInt("cangjieVersion", 3); count++ }
            if (s.has("keyboardHeightPercent")) { prefs.keyboardHeightPercent = s.optInt("keyboardHeightPercent", PrefsManager.DEFAULT_HEIGHT_PERCENT); count++ }
            if (s.has("keyFontScalePercent")) { prefs.keyFontScalePercent = s.optInt("keyFontScalePercent", 100); count++ }
            if (s.has("keyboardWidthPercent")) { prefs.keyboardWidthPercent = s.optInt("keyboardWidthPercent", 100); count++ }
            if (s.has("keyboardAlign")) { prefs.keyboardAlign = s.optInt("keyboardAlign", 1); count++ }
            if (s.has("bottomPaddingDp")) { prefs.bottomPaddingDp = s.optInt("bottomPaddingDp", 6); count++ }
            if (s.has("hapticStrength")) { prefs.hapticStrength = s.optInt("hapticStrength", 45); count++ }
            if (s.has("autoCapEnglish")) { prefs.autoCapEnglish = s.optBoolean("autoCapEnglish", true); count++ }
            if (s.has("englishAutoCorrect")) { prefs.englishAutoCorrect = s.optBoolean("englishAutoCorrect", false); count++ }
            if (s.has("doubleSpacePeriod")) { prefs.doubleSpacePeriod = s.optBoolean("doubleSpacePeriod", true); count++ }
            if (s.has("enterSendsInMultiline")) { prefs.enterSendsInMultiline = s.optBoolean("enterSendsInMultiline", false); count++ }
            if (s.has("personalLearningEnabled")) { prefs.personalLearningEnabled = s.optBoolean("personalLearningEnabled", true); count++ }
            if (s.has("keyboardThemeId")) { prefs.keyboardThemeId = s.optString("keyboardThemeId", "system"); count++ }
            if (s.has("keycapLayoutId")) { prefs.keycapLayoutId = s.optString("keycapLayoutId", "radical_primary"); count++ }
            if (s.has("showNumberRow")) { prefs.showNumberRow = s.optBoolean("showNumberRow", true); count++ }
            if (s.has("clipboardAutoSync")) { prefs.clipboardAutoSync = s.optBoolean("clipboardAutoSync", true); count++ }
            if (s.has("clipboardAutoExpire")) { prefs.clipboardAutoExpire = s.optBoolean("clipboardAutoExpire", false); count++ }
            if (s.has("voiceDefaultLang")) { prefs.voiceDefaultLang = s.optString("voiceDefaultLang", "auto"); count++ }
            if (s.has("voiceAutoStopOnPause")) { prefs.voiceAutoStopOnPause = s.optBoolean("voiceAutoStopOnPause", false); count++ }
            if (s.has("voiceLiveStreaming")) { prefs.voiceLiveStreaming = s.optBoolean("voiceLiveStreaming", true); count++ }
            if (s.has("voiceAutoPunctuation")) { prefs.voiceAutoPunctuation = s.optBoolean("voiceAutoPunctuation", true); count++ }
            if (s.has("translateSourceLang")) { prefs.translateSourceLang = s.optString("translateSourceLang", "auto"); count++ }
            if (s.has("translateTargetLang")) { prefs.translateTargetLang = s.optString("translateTargetLang", "en"); count++ }
            if (s.has("autoCheckUpdates")) { prefs.autoCheckUpdates = s.optBoolean("autoCheckUpdates", true); count++ }
            if (s.has("updateFeedUrl")) {
                val u = s.optString("updateFeedUrl", "").trim()
                if (u.startsWith("https://")) { prefs.updateFeedUrl = u; count++ }
            }
        }

        val toolbarRaw = root.optString("toolbarConfig", "")
        if (toolbarRaw.isNotBlank()) {
            prefs.saveToolbarItems(com.cangvoice.ime.model.ToolbarConfigLogic.parse(toolbarRaw))
            count++
        }

        var rulesCount = 0
        val rulesRaw = root.optString("punctuationRulesJson", "")
        if (rulesRaw.isNotBlank()) {
            val rules = com.cangvoice.ime.model.PunctuationRule.mergeMissingDefaults(
                com.cangvoice.ime.model.PunctuationRule.listFromJsonString(rulesRaw)
            )
            prefs.savePunctuationRules(rules)
            rulesCount = rules.size
        }

        val pinnedRaw = root.optString("clipboardPinnedJson", "")
        if (pinnedRaw.isNotBlank()) {
            val pinned = com.cangvoice.ime.model.ClipboardItem.listFromJsonString(pinnedRaw)
            if (pinned.isNotEmpty()) {
                val existing = prefs.getClipboardItems()
                val merged = (pinned + existing.filter { e -> pinned.none { it.text == e.text } }).take(40)
                prefs.saveClipboardItems(merged)
            }
        }

        var ngramPairs = 0
        val ngramsRaw = root.optString("personalNgramsJson", "")
        if (ngramsRaw.isNotBlank()) {
            val learner = PersonalPhraseLearner().apply { loadFromJson(ngramsRaw) }
            ngramPairs = learner.totalPairCount()
            prefs.savePersonalNgramsJson(learner.serialize())
        }

        root.optJSONObject("charFrequencies")?.let { freqObj ->
            val map = mutableMapOf<String, Int>()
            val keys = freqObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                map[k] = freqObj.optInt(k, 0)
            }
            if (map.isNotEmpty()) prefs.saveCharFrequencies(map)
        }

        return RestoreSummary(
            restoredPrefsCount = count,
            restoredNgramPairs = ngramPairs,
            restoredRulesCount = rulesCount
        )
    }
}
