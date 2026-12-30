package com.cangvoice.ime.data

/**
 * Candidate returned by continuous Cangjie stream segmentation.
 * - [consumedLen] indicates how many code letters at the start of the buffer
 *   this candidate consumes when selected (allowing prefix-by-prefix picking).
 */
data class CangjieCandidate(
    val text: String,
    val consumedLen: Int,
    val isFullMatch: Boolean
)

/**
 * Pure Kotlin dynamic-programming Cangjie continuous typing segmenter.
 * Lets users type multiple characters back-to-back (e.g. `onfvnd` -> `你好`,
 * `hdaetcu` -> `香港`, `oina` -> `今日`) without pressing Space between words.
 */
object CangjieStreamSegmenter {
    private const val MAX_CODE_LEN = 5

    fun resolveCandidates(
        rawStream: String,
        lookupExact: (String) -> List<String>,
        assocLookup: (String) -> List<String>,
        userFreq: (String) -> Int = { 0 },
        maxResults: Int = 36
    ): List<CangjieCandidate> {
        val stream = rawStream.lowercase().trim()
        if (stream.isEmpty()) return emptyList()

        // Wildcard queries use direct lookup only
        if (stream.contains('*')) {
            return lookupExact(stream)
                .take(maxResults)
                .map { CangjieCandidate(it, stream.length, true) }
        }

        val results = mutableListOf<CangjieCandidate>()
        val seenTexts = HashSet<String>()

        fun addCandidate(c: CangjieCandidate) {
            if (c.text.isNotEmpty() && seenTexts.add(c.text)) {
                results.add(c)
            }
        }

        val direct = if (stream.length <= MAX_CODE_LEN) lookupExact(stream) else emptyList()

        // If short code has exact matches, show top exact matches first (classic Cangjie behavior)
        if (direct.isNotEmpty()) {
            direct.forEach { addCandidate(CangjieCandidate(it, stream.length, true)) }
            // Also peek if it's a crisp 2-char phrase (e.g. `oina` = 今日 if not an exact single char? Usually only when direct empty, so don't pollute exact 1-char hits)
            return results.take(maxResults)
        }

        // Continuous multi-character DP segmentation when buffer > 5 OR no single-char exact match
        val bestPhrase = findBestSegmentation(stream, lookupExact, assocLookup, userFreq)
        if (bestPhrase != null && bestPhrase.text.isNotEmpty()) {
            addCandidate(CangjieCandidate(bestPhrase.text, stream.length, true))
        }

        // Offer longest valid prefix single-char candidates so user can commit the 1st char
        // and immediately keep composing the remainder of the stream (e.g. tap `你`, keep `vnd` -> `好`).
        val maxPrefix = minOf(MAX_CODE_LEN, stream.length - 1)
        for (len in maxPrefix downTo 1) {
            val prefix = stream.substring(0, len)
            val hits = lookupExact(prefix)
            if (hits.isNotEmpty()) {
                hits.take(if (len >= 3) 6 else 3).forEach { ch ->
                    addCandidate(CangjieCandidate(ch, len, false))
                }
                if (results.size >= maxResults) break
            }
        }

        return results.take(maxResults)
    }

    private data class DpNode(val text: String, val score: Int, val lastChar: String)

    private fun findBestSegmentation(
        stream: String,
        lookupExact: (String) -> List<String>,
        assocLookup: (String) -> List<String>,
        userFreq: (String) -> Int
    ): DpNode? {
        val n = stream.length
        val dp = arrayOfNulls<DpNode>(n + 1)
        dp[0] = DpNode("", 0, "")

        for (i in 0 until n) {
            val prev = dp[i] ?: continue
            val assocSet = if (prev.lastChar.isNotEmpty()) {
                assocLookup(prev.lastChar).toHashSet()
            } else {
                emptySet()
            }
            val maxEnd = minOf(n, i + MAX_CODE_LEN)
            var matchedAny = false

            for (j in (i + 1)..maxEnd) {
                val seg = stream.substring(i, j)
                val segLen = j - i
                val matches = lookupExact(seg)
                if (matches.isEmpty()) continue
                matchedAny = true

                // Inspect top few homophones for association / user frequency boost
                val topSlice = matches.take(6)
                var bestChar = topSlice.first()
                var bestCharBonus = -1

                topSlice.forEachIndexed { idx, ch ->
                    val rankBonus = when (idx) {
                        0 -> 10
                        1 -> 6
                        2 -> 3
                        else -> 1
                    }
                    val assocBonus = if (ch in assocSet || assocSet.any { it.startsWith(ch) }) 48 else 0
                    val freqBonus = (userFreq(ch) * 5).coerceAtMost(25)
                    val total = rankBonus + assocBonus + freqBonus
                    if (total > bestCharBonus) {
                        bestCharBonus = total
                        bestChar = ch
                    }
                }

                // Strongly reward longer valid Cangjie codes so e.g. `onf` beats `o`+`n`+`f`
                val lengthReward = when (segLen) {
                    1 -> 1
                    2 -> 14
                    3 -> 28
                    4 -> 42
                    else -> 54
                }
                val newScore = prev.score + lengthReward + bestCharBonus
                val existing = dp[j]
                if (existing == null || newScore > existing.score) {
                    dp[j] = DpNode(prev.text + bestChar, newScore, bestChar)
                }
            }

            // Fallback skip if an invalid code letter slips into the middle
            if (!matchedAny) {
                val fallback = DpNode(prev.text, prev.score - 30, prev.lastChar)
                val existing = dp[i + 1]
                if (existing == null || fallback.score > existing.score) {
                    dp[i + 1] = fallback
                }
            }
        }
        return dp[n]
    }
}
