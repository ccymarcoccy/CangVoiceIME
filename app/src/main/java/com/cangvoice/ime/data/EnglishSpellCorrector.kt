package com.cangvoice.ime.data

import kotlin.math.abs

/**
 * Fast on-device English suggestion + typo correction engine supporting:
 * - Frequency-ranked exact & prefix completion (25k word list)
 * - Adjacent transpositions (teh -> the, recieve -> receive, form -> from)
 * - QWERTY neighbor-weighted 1-edit substitution / insertion / deletion
 * - Case preservation (Teh -> The, THE -> THE)
 * - High-confidence auto-correction flag (only when input is NOT itself a valid word)
 */
class EnglishSpellCorrector(frequencyOrderedWords: List<String>) {

    data class SuggestionResult(
        val suggestions: List<String>,
        val autoCorrection: String?
    )

    private val words: List<String> = frequencyOrderedWords
    private val wordRank: Map<String, Int>
    private val byLength: Map<Int, List<String>>

    init {
        val rankMap = HashMap<String, Int>(frequencyOrderedWords.size * 2)
        val buckets = HashMap<Int, MutableList<String>>()
        frequencyOrderedWords.forEachIndexed { idx, w ->
            if (!rankMap.containsKey(w)) {
                rankMap[w] = idx
                buckets.getOrPut(w.length) { ArrayList() }.add(w)
            }
        }
        wordRank = rankMap
        byLength = buckets
    }

    fun isKnownWord(raw: String): Boolean = wordRank.containsKey(raw.lowercase())

    fun suggest(rawInput: String, maxResults: Int = 6): SuggestionResult {
        if (rawInput.isEmpty()) return SuggestionResult(emptyList(), null)
        val lower = rawInput.lowercase()
        val isAllCaps = rawInput.length > 1 && rawInput.all { it.isUpperCase() }
        val isTitleCase = rawInput[0].isUpperCase() && !isAllCaps

        val exactKnown = wordRank.containsKey(lower)
        val prefixHits = ArrayList<String>(maxResults)
        for (w in words) {
            if (w.startsWith(lower)) {
                prefixHits.add(w)
                if (prefixHits.size >= maxResults) break
            }
        }

        // Compute fuzzy distance-1 candidates when input is not an exact known word and length >= 3
        val fuzzyRanked = if (!exactKnown && lower.length >= 3) {
            findFuzzyCorrections(lower, limit = maxResults)
        } else {
            emptyList()
        }

        val combined = LinkedHashSet<String>()
        var autoCorrection: String? = null

        if (!exactKnown && fuzzyRanked.isNotEmpty()) {
            val topFuzzy = fuzzyRanked.first()
            // High-confidence auto-correction: top fuzzy hit is a common word (top 8000) and either
            // no prefix matches exist or the fuzzy hit is dramatically more common than any prefix match
            val topRank = wordRank[topFuzzy.word] ?: Int.MAX_VALUE
            val hasStrongPrefix = prefixHits.any { (wordRank[it] ?: Int.MAX_VALUE) < 2500 }
            if (topRank < 8000 && (!hasStrongPrefix || topFuzzy.score <= 1.25)) {
                autoCorrection = applyCasing(topFuzzy.word, isTitleCase, isAllCaps)
            }
            // Show best fuzzy corrections first when input isn't a valid prefix
            if (prefixHits.isEmpty()) {
                fuzzyRanked.forEach { combined.add(applyCasing(it.word, isTitleCase, isAllCaps)) }
            } else {
                // Blend top fuzzy correction right beside exact prefix hits
                combined.add(applyCasing(topFuzzy.word, isTitleCase, isAllCaps))
                prefixHits.forEach { combined.add(applyCasing(it, isTitleCase, isAllCaps)) }
                fuzzyRanked.drop(1).forEach { combined.add(applyCasing(it.word, isTitleCase, isAllCaps)) }
            }
        } else {
            prefixHits.forEach { combined.add(applyCasing(it, isTitleCase, isAllCaps)) }
        }

        return SuggestionResult(
            suggestions = combined.take(maxResults),
            autoCorrection = autoCorrection
        )
    }

    private data class ScoredCandidate(val word: String, val score: Double)

    private fun findFuzzyCorrections(target: String, limit: Int): List<ScoredCandidate> {
        val len = target.length
        val scored = ArrayList<ScoredCandidate>()

        for (candLen in (len - 1)..(len + 1)) {
            val bucket = byLength[candLen] ?: continue
            // Only scan top frequency band per length bucket for ultra-low latency (<2ms)
            for (w in bucket) {
                val rank = wordRank[w] ?: continue
                if (rank > 14000) continue
                // Quick reject: at least first or second character must appear in first 2 chars
                if (w[0] != target[0] &&
                    !(w.length >= 2 && target.length >= 2 && w[0] == target[1] && w[1] == target[0]) &&
                    !areQwertyNeighbors(w[0], target[0])
                ) {
                    continue
                }
                val editCost = damerau1Cost(target, w) ?: continue
                // Combine edit cost with log-like frequency penalty
                val freqPenalty = (rank / 4000.0)
                scored.add(ScoredCandidate(w, editCost + freqPenalty))
            }
        }
        return scored.sortedBy { it.score }.take(limit)
    }

    /**
     * Returns edit cost <= 1.3 if Damerau-Levenshtein distance == 1, else null.
     * - Adjacent transposition (teh <-> the, recieve <-> receive): cost 0.75
     * - QWERTY neighbor substitution (hellp <-> hello): cost 0.85
     * - Other 1-char substitution / insertion / deletion: cost 1.15
     */
    private fun damerau1Cost(a: String, b: String): Double? {
        val la = a.length
        val lb = b.length
        if (abs(la - lb) > 1) return null

        if (la == lb) {
            var firstDiff = -1
            var secondDiff = -1
            for (i in 0 until la) {
                if (a[i] != b[i]) {
                    if (firstDiff == -1) {
                        firstDiff = i
                    } else if (secondDiff == -1) {
                        secondDiff = i
                    } else {
                        return null
                    }
                }
            }
            if (firstDiff == -1) return null
            if (secondDiff == -1) {
                return if (areQwertyNeighbors(a[firstDiff], b[firstDiff])) 0.85 else 1.15
            }
            // Check adjacent transposition
            if (secondDiff == firstDiff + 1 &&
                a[firstDiff] == b[secondDiff] &&
                a[secondDiff] == b[firstDiff]
            ) {
                return 0.75
            }
            return null
        }

        // Insertion / deletion of 1 char
        val shorter = if (la < lb) a else b
        val longer = if (la < lb) b else a
        var i = 0
        var j = 0
        var skipped = 0
        while (i < shorter.length && j < longer.length) {
            if (shorter[i] == longer[j]) {
                i++; j++
            } else {
                skipped++
                if (skipped > 1) return null
                j++
            }
        }
        return 1.10
    }

    private fun applyCasing(word: String, titleCase: Boolean, allCaps: Boolean): String = when {
        allCaps -> word.uppercase()
        titleCase -> word.replaceFirstChar { it.titlecase() }
        else -> word
    }

    companion object {
        private val QWERTY_NEIGHBORS: Map<Char, String> = mapOf(
            'q' to "wa", 'w' to "qase", 'e' to "wsdr", 'r' to "edft", 't' to "rfgy",
            'y' to "tghu", 'u' to "yhji", 'i' to "ujko", 'o' to "iklp", 'p' to "ol",
            'a' to "qwsz", 's' to "qwedxz", 'd' to "erfcxs", 'f' to "rtgvcd", 'g' to "tyhbvf",
            'h' to "yujnbg", 'j' to "uikmnh", 'k' to "iolmj", 'l' to "opk",
            'z' to "asx", 'x' to "zsdc", 'c' to "xdfv", 'v' to "cfgb",
            'b' to "vghn", 'n' to "bhjm", 'm' to "njk"
        )

        fun areQwertyNeighbors(c1: Char, c2: Char): Boolean =
            QWERTY_NEIGHBORS[c1]?.contains(c2) == true
    }
}
