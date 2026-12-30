package com.cangvoice.ime.data

import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.regex.Pattern

/**
 * Fast offline Cangjie 3 / 5 dictionary with wildcard (`*`), HK Cantonese association,
 * and dynamic user-frequency ranking.
 */
class CangjieDictionary(
    private val context: Context,
    private val prefs: PrefsManager
) {
    private var loadedVersion: Int = -1
    private var table: HashMap<String, String> = HashMap()
    private var sortedCodes: List<String> = emptyList()
    private var assocMap: HashMap<String, List<String>> = HashMap()
    private var zhFreqMap: HashMap<String, Int> = HashMap()
    private var zhPhraseMap: HashMap<String, Int> = HashMap()
    private var userFreq: MutableMap<String, Int> = prefs.loadCharFrequencies()
    private var assocLoaded: Boolean = false

    @Synchronized
    fun ensureLoaded(version: Int = prefs.cangjieVersion) {
        if (!assocLoaded) {
            loadAssociations()
            loadLanguageModel()
            assocLoaded = true
        }
        if (loadedVersion == version && table.isNotEmpty()) return

        val assetName = if (version == 5) "cj5.tsv" else "cj3.tsv"
        val map = HashMap<String, String>(24000)
        try {
            context.assets.open(assetName).use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab > 0 && tab < line.length - 1) {
                            val code = line.substring(0, tab)
                            val chars = line.substring(tab + 1)
                            map[code] = chars
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Keep minimal fallback if asset missing in unit tests
        }
        table = map
        sortedCodes = map.keys.sorted()
        loadedVersion = version
    }

    private fun loadAssociations() {
        val map = HashMap<String, List<String>>(3200)
        try {
            context.assets.open("assoc.tsv").use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab > 0 && tab < line.length - 1) {
                            val prefix = line.substring(0, tab)
                            val items = line.substring(tab + 1).split(',').filter { it.isNotEmpty() }
                            if (items.isNotEmpty()) map[prefix] = items
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        assocMap = map
    }

    private fun loadLanguageModel() {
        val freq = HashMap<String, Int>(8000)
        try {
            context.assets.open("zh_freq.tsv").use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab > 0 && tab < line.length - 1) {
                            val ch = line.substring(0, tab)
                            val sc = line.substring(tab + 1).toIntOrNull() ?: continue
                            freq[ch] = sc
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        zhFreqMap = freq

        val phrases = HashMap<String, Int>(24000)
        try {
            context.assets.open("zh_phrases.tsv").use { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                    for (line in lines) {
                        val tab = line.indexOf('\t')
                        if (tab > 0 && tab < line.length - 1) {
                            val p = line.substring(0, tab)
                            val sc = line.substring(tab + 1).toIntOrNull() ?: continue
                            phrases[p] = sc
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        zhPhraseMap = phrases
    }

    fun lookup(rawCode: String, maxResults: Int = 40): List<String> {
        val code = rawCode.lowercase().trim()
        if (code.isEmpty()) return emptyList()
        ensureLoaded()

        if (!code.contains('*')) {
            val chars = table[code] ?: return emptyList()
            val list = chars.map { it.toString() }
            return rankByUserFreq(list).take(maxResults)
        }

        // Wildcard search: '*' matches exactly one radical (a-z) or multiple when user types e.g. a*c
        // In classic Cangjie on mobile, '*' is most useful as matching 1 or more characters.
        val regexBuilder = StringBuilder("^")
        for (ch in code) {
            when (ch) {
                '*' -> regexBuilder.append("[a-z]+")
                in 'a'..'z' -> regexBuilder.append(ch)
                else -> return emptyList()
            }
        }
        regexBuilder.append('$')
        val pattern = Pattern.compile(regexBuilder.toString())

        val candidates = LinkedHashMap<String, Int>()
        var hitCodes = 0
        val prefix = code.substringBefore('*')
        val codeIter = if (prefix.isNotEmpty()) {
            sortedCodes.filter { it.startsWith(prefix) && it.length <= 5 }
        } else {
            sortedCodes.filter { it.length <= 5 }
        }

        for (c in codeIter) {
            if (pattern.matcher(c).matches()) {
                val chars = table[c] ?: continue
                // Prioritize shorter exact matches and top chars within each code
                val baseRank = (6 - c.length) * 10
                chars.forEachIndexed { idx, ch ->
                    val s = ch.toString()
                    val score = baseRank + (40 - idx.coerceAtMost(40)) + (userFreq[s] ?: 0) * 100
                    val existing = candidates[s]
                    if (existing == null || score > existing) {
                        candidates[s] = score
                    }
                }
                hitCodes++
                if (hitCodes > 120 && candidates.size >= maxResults * 2) break
            }
        }

        return candidates.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(maxResults)
    }

    /**
     * Resolves single codes OR full continuous multi-character Cangjie sentences
     * (e.g. `hqioinavndanmtp` -> `我今日好開心`, up to 160+ letters continuously).
     */
    fun lookupStream(rawStream: String, maxResults: Int = 36): List<CangjieCandidate> {
        ensureLoaded()
        return CangjieStreamSegmenter.resolveCandidates(
            rawStream = rawStream,
            lookupExact = { code ->
                if (code.contains('*')) {
                    lookup(code, maxResults = maxResults)
                } else {
                    val raw = table[code]
                    if (raw == null) emptyList() else List(raw.length) { raw[it].toString() }
                }
            },
            assocLookup = { prev -> assocMap[prev].orEmpty() },
            userFreq = { ch -> userFreq[ch] ?: 0 },
            charFreq = { ch -> zhFreqMap[ch] ?: 0 },
            phraseFreq = { phrase -> zhPhraseMap[phrase] ?: 0 },
            maxResults = maxResults
        )
    }

    fun getAssociations(committedContext: String, maxResults: Int = 14): List<String> {
        if (committedContext.isEmpty()) return emptyList()
        ensureLoaded()

        val result = LinkedHashSet<String>()
        // Check 2-char suffix first for sharper phrases (e.g. "唔好" -> "意思")
        if (committedContext.length >= 2) {
            val tail2 = committedContext.takeLast(2)
            assocMap[tail2]?.let { result.addAll(it) }
        }
        // Then 1-char suffix (e.g. "唔" -> "好", "係", "知", ...)
        val tail1 = committedContext.takeLast(1)
        assocMap[tail1]?.let { result.addAll(it) }

        return rankByUserFreq(result.toList()).take(maxResults)
    }

    fun recordSelection(text: String) {
        if (text.isEmpty()) return
        val key = if (text.length == 1) text else text.take(1)
        userFreq[key] = (userFreq[key] ?: 0) + 1
        if (text.length > 1) {
            userFreq[text] = (userFreq[text] ?: 0) + 1
        }
        prefs.saveCharFrequencies(userFreq)
    }

    private fun rankByUserFreq(items: List<String>): List<String> {
        if (userFreq.isEmpty()) return items
        return items.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<String>> { userFreq[it.value] ?: 0 }
                    .thenBy { it.index }
            )
            .map { it.value }
    }

    companion object {
        val RADICAL_MAP: Map<Char, String> = mapOf(
            'a' to "日", 'b' to "月", 'c' to "金", 'd' to "木", 'e' to "水",
            'f' to "火", 'g' to "土", 'h' to "竹", 'i' to "戈", 'j' to "十",
            'k' to "大", 'l' to "中", 'm' to "一", 'n' to "弓", 'o' to "人",
            'p' to "心", 'q' to "手", 'r' to "口", 's' to "尸", 't' to "廿",
            'u' to "山", 'v' to "女", 'w' to "田", 'x' to "難", 'y' to "卜",
            'z' to "重", '*' to "＊"
        )

        fun codeToRadicals(code: String): String = buildString {
            code.lowercase().forEach { ch ->
                append(RADICAL_MAP[ch] ?: ch.uppercaseChar())
            }
        }
    }
}
