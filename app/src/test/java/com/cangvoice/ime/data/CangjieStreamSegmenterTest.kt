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
}
