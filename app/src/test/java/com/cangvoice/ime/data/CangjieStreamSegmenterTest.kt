package com.cangvoice.ime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CangjieStreamSegmenterTest {
    private val sampleDict = mapOf(
        "o" to listOf("人"),
        "n" to listOf("弓"),
        "f" to listOf("火"),
        "a" to listOf("日"),
        "onf" to listOf("你"),
        "vnd" to listOf("好"),
        "oin" to listOf("今"),
        "hda" to listOf("香"),
        "etcu" to listOf("港"),
        "hqi" to listOf("我"),
        "rgpd" to listOf("哋"),
        "rmmr" to listOf("唔"),
        "raiu" to listOf("嘅")
    )

    private val sampleAssoc = mapOf(
        "你" to listOf("好", "哋"),
        "今" to listOf("日", "晚"),
        "香" to listOf("港"),
        "我" to listOf("哋", "們")
    )

    @Test
    fun segmentsContinuousStreamIntoMultiCharPhrase() {
        val res = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "onfvnd",
            lookupExact = { sampleDict[it].orEmpty() },
            assocLookup = { sampleAssoc[it].orEmpty() }
        )
        assertTrue(res.isNotEmpty())
        assertEquals("你好", res.first().text)
        assertEquals(6, res.first().consumedLen)
        // Also provides prefix single-char candidate so user can pick 1st char and keep typing
        assertTrue(res.any { it.text == "你" && it.consumedLen == 3 && !it.isFullMatch })
    }

    @Test
    fun segmentsFourCharShortStreamWhenNoExactSingleChar() {
        val res = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "oina",
            lookupExact = { sampleDict[it].orEmpty() },
            assocLookup = { sampleAssoc[it].orEmpty() }
        )
        assertEquals("今日", res.first().text)
        assertEquals(4, res.first().consumedLen)
    }

    @Test
    fun segmentsHkCantoneseContinuousStream() {
        val res = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "hqirgpd",
            lookupExact = { sampleDict[it].orEmpty() },
            assocLookup = { sampleAssoc[it].orEmpty() }
        )
        assertEquals("我哋", res.first().text)
    }

    @Test
    fun returnsExactSingleCharFirstWhenStreamIsSingleCode() {
        val res = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "onf",
            lookupExact = { sampleDict[it].orEmpty() },
            assocLookup = { sampleAssoc[it].orEmpty() }
        )
        assertEquals("你", res.first().text)
        assertTrue(res.first().isFullMatch)
    }

    @Test
    fun viterbiBeamResolvesTrickyFullCantoneseSentencesWithLanguageModel() {
        val trickyDict = mapOf(
            "hqi" to listOf("我"),
            "hq" to listOf("牛"),
            "oin" to listOf("今"),
            "ioin" to listOf("庈"),
            "a" to listOf("日"),
            "vnd" to listOf("好"),
            "v" to listOf("女"),
            "nd" to listOf("子"),
            "rmmr" to listOf("唔"),
            "r" to listOf("口"),
            "m" to listOf("一"),
            "ytap" to listOf("意"),
            "yta" to listOf("音"),
            "wp" to listOf("思"),
            "pwp" to listOf("愢"),
            "mbll" to listOf("而"),
            "b" to listOf("月"),
            "l" to listOf("中"),
            "jmso" to listOf("家")
        )
        val freq = mapOf(
            "我" to 99, "今" to 88, "日" to 95, "好" to 96, "唔" to 95, "意" to 89, "思" to 88,
            "而" to 92, "家" to 93, "牛" to 60, "女" to 85, "子" to 88, "口" to 80, "一" to 100,
            "月" to 88, "中" to 92, "音" to 72
            // Archaic 庈 / 愢 absent -> freq 0
        )
        val phrases = mapOf(
            "今日" to 92, "唔好" to 95, "意思" to 90, "唔好意思" to 98, "而家" to 95, "女子" to 65, "一月" to 70
        )

        val r1 = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "hqioina",
            lookupExact = { trickyDict[it].orEmpty() },
            assocLookup = { emptyList() },
            charFreq = { freq[it] ?: 0 },
            phraseFreq = { phrases[it] ?: 0 }
        )
        assertEquals("我今日", r1.first().text)

        val r2 = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "rmmrvndytapwp",
            lookupExact = { trickyDict[it].orEmpty() },
            assocLookup = { emptyList() },
            charFreq = { freq[it] ?: 0 },
            phraseFreq = { phrases[it] ?: 0 }
        )
        assertEquals("唔好意思", r2.first().text)

        val r3 = CangjieStreamSegmenter.resolveCandidates(
            rawStream = "mblljmso",
            lookupExact = { trickyDict[it].orEmpty() },
            assocLookup = { emptyList() },
            charFreq = { freq[it] ?: 0 },
            phraseFreq = { phrases[it] ?: 0 }
        )
        assertEquals("而家", r3.first().text)
    }
}
