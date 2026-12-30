package com.cangvoice.ime.translate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationClientTest {

    @Test
    fun parsesMultiSegmentGoogleTranslateResponse() {
        val json = """
            [
              [
                ["Hello, ", "你好，", null, null, 1],
                ["how are you?", "你好嗎？", null, null, 1]
              ],
              null,
              "zh-TW"
            ]
        """.trimIndent()
        assertEquals("Hello, how are you?", TranslationClient.parseGtxResponse(json))
    }

    @Test
    fun returnsNullOnMalformedResponse() {
        assertNull(TranslationClient.parseGtxResponse("not json"))
        assertNull(TranslationClient.parseGtxResponse("[]"))
    }

    @Test
    fun buildUrlEncodesUnicodeAndLangs() {
        val url = TranslationClient.buildUrl("香港你好", "zh-TW", "en")
        assertTrue(url.contains("sl=zh-TW"))
        assertTrue(url.contains("tl=en"))
        assertTrue(url.contains("client=gtx"))
        assertTrue(url.contains("%E9%A6%99%E6%B8%AF"))
    }
}
