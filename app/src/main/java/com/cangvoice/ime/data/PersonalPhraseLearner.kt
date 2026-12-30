package com.cangvoice.ime.data

import org.json.JSONObject
import kotlin.math.exp

/**
 * 100% on-device offline personal N-gram phrase learner (no network, no API key).
 * Learns Bigram (prev1 -> next) and Trigram (prev2|prev1 -> next) transitions
 * from Cangjie selections, English words, and voice dictation, ranked by
 * frequency × recency so the user's own habits float to the front instantly.
 */
class PersonalPhraseLearner {

    data class TransitionStat(
        var count: Int = 0,
        var lastUsedMs: Long = 0L
    )

    data class LearnedPair(
        val context: String,
        val next: String,
        val count: Int,
        val isTrigram: Boolean
    )

    // key = "prev1" (bigram) or "prev2\u001Fprev1" (trigram)
    private val table: MutableMap<String, MutableMap<String, TransitionStat>> = mutableMapOf()
    var isDirty: Boolean = false
        private set

    fun recordTransition(
        prev2: String?,
        prev1: String?,
        next: String?,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanNext = normalizeToken(next) ?: return
        val cleanPrev1 = normalizeToken(prev1) ?: return
        if (cleanPrev1 == cleanNext) return

        // Bigram: prev1 -> next
        upsert(cleanPrev1, cleanNext, nowMs)

        // Trigram: prev2|prev1 -> next
        val cleanPrev2 = normalizeToken(prev2)
        if (cleanPrev2 != null && cleanPrev2 != cleanPrev1) {
            upsert("$cleanPrev2$SEP$cleanPrev1", cleanNext, nowMs)
        }
        trimIfNeeded()
        isDirty = true
    }

    /**
     * Extracts clean tokens from short phrases (e.g., voice dictation like
     * "我聽日 開 meeting" or English sentences) and learns consecutive pairs.
     */
    fun recordSequence(text: String, nowMs: Long = System.currentTimeMillis()) {
        if (text.length > 60) return
        val tokens = text
            .split(TOKEN_SPLIT_REGEX)
            .mapNotNull { normalizeToken(it) }
            .filter { it.length in 1..12 }
        if (tokens.size < 2) return
        for (i in 1 until tokens.size) {
            val prev2 = if (i >= 2) tokens[i - 2] else null
            val prev1 = tokens[i - 1]
            val next = tokens[i]
            recordTransition(prev2, prev1, next, nowMs)
        }
    }

    fun predict(
        prev2: String?,
        prev1: String?,
        maxResults: Int = 8,
        nowMs: Long = System.currentTimeMillis()
    ): List<String> {
        val cleanPrev1 = normalizeToken(prev1) ?: return emptyList()
        val scores = mutableMapOf<String, Double>()

        // Bigram scores (base weight = 1.0)
        table[cleanPrev1]?.forEach { (candidate, stat) ->
            if (candidate != cleanPrev1) {
                val s = scoreOf(stat, nowMs)
                scores[candidate] = (scores[candidate] ?: 0.0) + s
            }
        }

        // Trigram scores (stronger context boost = 2.6×)
        val cleanPrev2 = normalizeToken(prev2)
        if (cleanPrev2 != null) {
            table["$cleanPrev2$SEP$cleanPrev1"]?.forEach { (candidate, stat) ->
                if (candidate != cleanPrev1) {
                    val s = scoreOf(stat, nowMs) * 2.6
                    scores[candidate] = (scores[candidate] ?: 0.0) + s
                }
            }
        }

        return scores.entries
            .sortedByDescending { it.value }
            .take(maxResults)
            .map { it.key }
    }

    fun topPairs(limit: Int = 20): List<LearnedPair> {
        val all = mutableListOf<LearnedPair>()
        table.forEach { (key, nextMap) ->
            val isTri = key.contains(SEP)
            val displayCtx = key.replace(SEP, " + ")
            nextMap.forEach { (next, stat) ->
                all.add(LearnedPair(displayCtx, next, stat.count, isTri))
            }
        }
        return all.sortedWith(
            compareByDescending<LearnedPair> { it.count }.thenByDescending { it.isTrigram }
        ).take(limit)
    }

    fun totalPairCount(): Int = table.values.sumOf { it.size }

    fun clear() {
        table.clear()
        isDirty = true
    }

    fun markClean() {
        isDirty = false
    }

    fun serialize(): String {
        val root = JSONObject()
        table.forEach { (ctx, nextMap) ->
            val child = JSONObject()
            nextMap.forEach { (next, stat) ->
                child.put(next, "${stat.count}:${stat.lastUsedMs}")
            }
            root.put(ctx, child)
        }
        return root.toString()
    }

    fun loadFromJson(raw: String?) {
        table.clear()
        isDirty = false
        if (raw.isNullOrBlank()) return
        try {
            val root = JSONObject(raw)
            val keys = root.keys()
            while (keys.hasNext()) {
                val ctx = keys.next()
                val child = root.optJSONObject(ctx) ?: continue
                val map = mutableMapOf<String, TransitionStat>()
                val nextKeys = child.keys()
                while (nextKeys.hasNext()) {
                    val next = nextKeys.next()
                    val encoded = child.optString(next, "")
                    val parts = encoded.split(":")
                    val count = parts.getOrNull(0)?.toIntOrNull() ?: continue
                    val ts = parts.getOrNull(1)?.toLongOrNull() ?: 0L
                    if (count > 0) {
                        map[next] = TransitionStat(count, ts)
                    }
                }
                if (map.isNotEmpty()) {
                    table[ctx] = map
                }
            }
        } catch (_: Exception) {
            table.clear()
        }
    }

    private fun upsert(ctxKey: String, next: String, nowMs: Long) {
        val nextMap = table.getOrPut(ctxKey) { mutableMapOf() }
        val stat = nextMap.getOrPut(next) { TransitionStat(0, nowMs) }
        stat.count += 1
        stat.lastUsedMs = nowMs

        // Keep top MAX_NEXT_PER_CONTEXT transitions per context
        if (nextMap.size > MAX_NEXT_PER_CONTEXT) {
            val worstKey = nextMap.entries
                .minByOrNull { scoreOf(it.value, nowMs) }?.key
            if (worstKey != null && worstKey != next) {
                nextMap.remove(worstKey)
            }
        }
    }

    private fun trimIfNeeded() {
        if (table.size <= MAX_CONTEXTS) return
        val keysToDrop = table.entries
            .sortedBy { entry -> entry.value.values.maxOfOrNull { it.count } ?: 0 }
            .take(table.size - MAX_CONTEXTS + 40)
            .map { it.key }
        keysToDrop.forEach { table.remove(it) }
    }

    private fun scoreOf(stat: TransitionStat, nowMs: Long): Double {
        val ageDays = ((nowMs - stat.lastUsedMs).coerceAtLeast(0L)) / DAY_MS
        // Gentle half-life (~21 days) so recent habits surface faster while keeping strong classics
        val recency = 0.55 + 0.85 * exp(-ageDays / 21.0)
        return stat.count * recency
    }

    private fun normalizeToken(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().trim(*TRIM_PUNCT)
        if (cleaned.isEmpty() || cleaned.length > 16) return null
        // Skip pure digits or pure symbols
        if (cleaned.all { !it.isLetter() && it.code < 128 }) return null
        return cleaned
    }

    companion object {
        private const val SEP = "\u001F"
        private const val DAY_MS = 86_400_000.0
        private const val MAX_CONTEXTS = 400
        private const val MAX_NEXT_PER_CONTEXT = 8
        private val TOKEN_SPLIT_REGEX = Regex("[\\s,.;:?!，。？！：；、（）()\\[\\]「」『』《》\"'\\n]+")
        private val TRIM_PUNCT = charArrayOf(
            ',', '.', ';', ':', '?', '!', '，', '。', '？', '！', '：', '；', '、',
            '(', ')', '（', '）', '"', '\'', '「', '」', '『', '』'
        )
    }
}
