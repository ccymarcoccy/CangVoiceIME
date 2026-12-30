package com.cangvoice.ime.data

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 25,000-word English dictionary backed by EnglishSpellCorrector for
 * fast prefix suggestions and fuzzy typo recovery.
 */
class EnglishDictionary(private val context: Context) {
    private var loaded = false
    private var corrector: EnglishSpellCorrector? = null

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
        val words = ArrayList<String>(25000)
        try {
            context.assets.open("en_words.txt").use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val w = line.trim().lowercase()
                        if (w.isNotEmpty()) words.add(w)
                    }
                }
            }
        } catch (_: Exception) {
        }
        corrector = EnglishSpellCorrector(words)
        loaded = true
    }

    fun suggestDetailed(rawPrefix: String, maxResults: Int = 6): EnglishSpellCorrector.SuggestionResult {
        if (rawPrefix.isEmpty()) return EnglishSpellCorrector.SuggestionResult(emptyList(), null)
        ensureLoaded()
        return corrector?.suggest(rawPrefix, maxResults)
            ?: EnglishSpellCorrector.SuggestionResult(emptyList(), null)
    }

    fun suggest(rawPrefix: String, maxResults: Int = 6): List<String> =
        suggestDetailed(rawPrefix, maxResults).suggestions
}
