package com.cangvoice.ime.data

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.abs

/**
 * Lightweight English dictionary for prefix suggestions and basic typo recovery.
 */
class EnglishDictionary(private val context: Context) {
    private var loaded = false
    private val words = ArrayList<String>(6000)

    @Synchronized
    fun ensureLoaded() {
        if (loaded) return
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
        loaded = true
    }

    fun suggest(rawPrefix: String, maxResults: Int = 5): List<String> {
        if (rawPrefix.isEmpty()) return emptyList()
        ensureLoaded()
        val lower = rawPrefix.lowercase()
        val isAllCaps = rawPrefix.length > 1 && rawPrefix.all { it.isUpperCase() }
        val isTitleCase = rawPrefix[0].isUpperCase() && !isAllCaps

        val results = LinkedHashSet<String>()
        // Exact & prefix matches (words list is already ordered by frequency!)
        for (w in words) {
            if (w.startsWith(lower)) {
                results.add(applyCasing(w, isTitleCase, isAllCaps))
                if (results.size >= maxResults) break
            }
        }

        // Light fallback for 1-char typo when no prefix match found
        if (results.isEmpty() && lower.length >= 3) {
            for (w in words) {
                if (abs(w.length - lower.length) <= 1 && w[0] == lower[0] && isCloseMatch(w, lower)) {
                    results.add(applyCasing(w, isTitleCase, isAllCaps))
                    if (results.size >= maxResults) break
                }
            }
        }

        return results.toList()
    }

    private fun applyCasing(word: String, titleCase: Boolean, allCaps: Boolean): String = when {
        allCaps -> word.uppercase()
        titleCase -> word.replaceFirstChar { it.titlecase() }
        else -> word
    }

    private fun isCloseMatch(a: String, b: String): Boolean {
        if (a.length == b.length) {
            var diff = 0
            for (i in a.indices) {
                if (a[i] != b[i]) {
                    diff++
                    if (diff > 1) return false
                }
            }
            return diff == 1
        }
        val shorter = if (a.length < b.length) a else b
        val longer = if (a.length < b.length) b else a
        var i = 0
        var j = 0
        var skipped = 0
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++; j++
            } else {
                skipped++
                if (skipped > 1) return false
                j++
            }
        }
        return true
    }
}
