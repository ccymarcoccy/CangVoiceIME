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
 * Gboard-style continuous full-sentence Cangjie decoder powered by
 * Negative-Log-Likelihood Top-K Beam Search (Viterbi DP) with:
 * - Unigram Traditional Chinese / Hong Kong Cantonese character frequencies
 * - 2- to 4-character Traditional Chinese & Cantonese phrase language model
 * - Association & personal user-frequency boosts
 *
 * Supports continuous typing of entire sentences (up to 160+ Cangjie letters)
 * without pressing Space between characters.
 */
object CangjieStreamSegmenter {
    private const val MAX_CODE_LEN = 5
    private const val BEAM_WIDTH = 8
    private const val MAX_CHARS_PER_CODE = 5

    fun resolveCandidates(
        rawStream: String,
        lookupExact: (String) -> List<String>,
        assocLookup: (String) -> List<String>,
        userFreq: (String) -> Int = { 0 },
        charFreq: (String) -> Int = { 50 },
        phraseFreq: (String) -> Int = { 0 },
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

        // For 1-letter radical or exact single-char codes with common characters,
        // keep exact single-character hits first (classic Cangjie feel),
        // while still offering multi-char segmentation if stream >= 3!
        if (direct.isNotEmpty()) {
            val topDirectFreq = charFreq(direct.first())
            val multiBeam = if (stream.length >= 3) {
                runViterbiBeam(stream, lookupExact, assocLookup, userFreq, charFreq, phraseFreq)
                    .filter { it.text.length >= 2 }
            } else emptyList()

            val bestMulti = multiBeam.firstOrNull()
            // If exact single-char hit is ultra-rare (freq == 0) while multi-char is a real known phrase,
            // surface the phrase first (e.g. "今日" over an archaic 4-letter glyph)
            if (topDirectFreq <= 0 && bestMulti != null && phraseFreq(bestMulti.text) > 0) {
                addCandidate(CangjieCandidate(bestMulti.text, stream.length, true))
                direct.forEach { addCandidate(CangjieCandidate(it, stream.length, true)) }
            } else {
                direct.forEach { addCandidate(CangjieCandidate(it, stream.length, true)) }
                if (bestMulti != null && phraseFreq(bestMulti.text) >= 20) {
                    addCandidate(CangjieCandidate(bestMulti.text, stream.length, true))
                }
            }
            return results.take(maxResults)
        }

        // Full-sentence Beam Search decoding (handles arbitrary continuous sentence length!)
        val beamResults = runViterbiBeam(
            stream = stream,
            lookupExact = lookupExact,
            assocLookup = assocLookup,
            userFreq = userFreq,
            charFreq = charFreq,
            phraseFreq = phraseFreq
        )
        beamResults.take(4).forEach { node ->
            addCandidate(CangjieCandidate(node.text, stream.length, true))
        }

        // Also offer the first decoded word/char and longest valid prefix single-char candidates
        // so users can tap a front segment to tweak a homophone and keep composing the rest!
        val maxPrefix = minOf(MAX_CODE_LEN, stream.length - 1)
        for (len in maxPrefix downTo 1) {
            val prefix = stream.substring(0, len)
            val hits = lookupExact(prefix)
            if (hits.isNotEmpty()) {
                hits.take(if (len >= 3) 5 else 3).forEach { ch ->
                    addCandidate(CangjieCandidate(ch, len, false))
                }
                if (results.size >= maxResults) break
            }
        }

        return results.take(maxResults)
    }

    private data class BeamNode(val score: Double, val text: String)

    private fun runViterbiBeam(
        stream: String,
        lookupExact: (String) -> List<String>,
        assocLookup: (String) -> List<String>,
        userFreq: (String) -> Int,
        charFreq: (String) -> Int,
        phraseFreq: (String) -> Int
    ): List<BeamNode> {
        val n = stream.length
        val dp = Array(n + 1) { ArrayList<BeamNode>() }
        dp[0].add(BeamNode(0.0, ""))

        // Cache exact code lookups + top scored chars across beam states
        val segCache = HashMap<String, List<Pair<Double, String>>>(n * 4)
        val assocCache = HashMap<String, Set<String>>(64)

        for (i in 0 until n) {
            val statesAtI = dp[i]
            if (statesAtI.isEmpty()) continue

            // Prune to top BEAM_WIDTH states with distinct 3-char context tails
            if (statesAtI.size > BEAM_WIDTH) {
                statesAtI.sortByDescending { it.score }
                val kept = ArrayList<BeamNode>(BEAM_WIDTH)
                val seenTails = HashSet<String>(BEAM_WIDTH * 2)
                for (node in statesAtI) {
                    val tail = if (node.text.length > 3) node.text.substring(node.text.length - 3) else node.text
                    if (seenTails.add(tail)) {
                        kept.add(node)
                        if (kept.size >= BEAM_WIDTH) break
                    }
                }
                dp[i] = kept
            }
            val beam = dp[i]

            val maxSegLen = minOf(MAX_CODE_LEN, n - i)
            var matchedAny = false

            for (segLen in 1..maxSegLen) {
                val seg = stream.substring(i, i + segLen)
                val topChars = segCache.getOrPut(seg) {
                    val rawMatches = lookupExact(seg)
                    if (rawMatches.isEmpty()) {
                        emptyList()
                    } else {
                        val scored = ArrayList<Pair<Double, String>>(minOf(rawMatches.size, 12))
                        val limit = minOf(rawMatches.size, 12)
                        for (idx in 0 until limit) {
                            val ch = rawMatches[idx]
                            val cf = charFreq(ch)
                            val uf = userFreq(ch)
                            // True negative log-likelihood per emitted character (strictly < 0):
                            // Prevents splitting 1 real 4-letter char into 4 single-letter radicals!
                            val uni = if (cf > 0) {
                                -70.0 + cf * 0.55
                            } else {
                                -115.0
                            }
                            val userBoost = (uf * 2.0).coerceAtMost(12.0)
                            val rankPen = -idx * 2.5
                            val radPen = if (segLen == 1) -8.0 else 0.0
                            scored.add((uni + userBoost + rankPen + radPen) to ch)
                        }
                        scored.sortByDescending { it.first }
                        if (scored.size > MAX_CHARS_PER_CODE) scored.subList(0, MAX_CHARS_PER_CODE) else scored
                    }
                }

                if (topChars.isEmpty()) continue
                matchedAny = true

                val nextBucket = dp[i + segLen]
                for (prev in beam) {
                    val prevTxt = prev.text
                    val prevLast = if (prevTxt.isNotEmpty()) prevTxt.substring(prevTxt.length - 1) else ""
                    for ((charSc, ch) in topChars) {
                        val newTxt = prevTxt + ch
                        var phraseBonus = 0.0

                        // Check 4-, 3-, and 2-char phrase completions in HK Traditional Chinese LM
                        val newLen = newTxt.length
                        for (plen in 4 downTo 2) {
                            if (newLen >= plen) {
                                val sub = newTxt.substring(newLen - plen)
                                val ps = phraseFreq(sub)
                                if (ps > 0) {
                                    val mult = when (plen) {
                                        4 -> 0.34
                                        3 -> 0.28
                                        else -> 0.22
                                    }
                                    val b = ps * mult + (plen - 1) * 5.0
                                    if (b > phraseBonus) phraseBonus = b
                                }
                            }
                        }

                        // Secondary bigram boost from assoc.tsv when not already in phrase LM
                        if (phraseBonus == 0.0 && prevLast.isNotEmpty()) {
                            val aset = assocCache.getOrPut(prevLast) { assocLookup(prevLast).toHashSet() }
                            if (ch in aset) {
                                phraseBonus = 10.0
                            }
                        }

                        nextBucket.add(BeamNode(prev.score + charSc + phraseBonus, newTxt))
                    }
                }
            }

            // Graceful fallback skip if an invalid radical sequence is mid-stream
            if (!matchedAny) {
                val skipLimit = minOf(beam.size, 2)
                for (k in 0 until skipLimit) {
                    val prev = beam[k]
                    dp[i + 1].add(BeamNode(prev.score - 140.0, prev.text))
                }
            }
        }

        val finalBucket = dp[n]
        if (finalBucket.isEmpty()) return emptyList()
        finalBucket.sortByDescending { it.score }

        val out = ArrayList<BeamNode>(5)
        val seen = HashSet<String>(8)
        for (node in finalBucket) {
            if (node.text.isNotEmpty() && seen.add(node.text)) {
                out.add(node)
                if (out.size >= 5) break
            }
        }
        return out
    }
}
