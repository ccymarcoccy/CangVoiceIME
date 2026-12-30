package com.cangvoice.ime.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerLogicTest {
    @Test
    fun comparesSemanticVersionsProperly() {
        assertTrue(UpdateCheckerLogic.isNewerVersion("1.1.0", "1.2.0"))
        assertTrue(UpdateCheckerLogic.isNewerVersion("1.2.0", "v1.10.0"))
        assertTrue(UpdateCheckerLogic.isNewerVersion("1.2.0", "1.2.1"))
        assertFalse(UpdateCheckerLogic.isNewerVersion("1.2.0", "1.2.0"))
        assertFalse(UpdateCheckerLogic.isNewerVersion("1.2.0", "v1.1.9"))
    }

    @Test
    fun parsesGitHubReleaseJson() {
        val sample = """
            {
              "tag_name": "v1.3.0",
              "name": "倉語輸入 v1.3.0",
              "body": "新增粵語字詞",
              "assets": [
                {
                  "name": "notes.txt",
                  "browser_download_url": "https://github.com/a/b/releases/download/v1.3.0/notes.txt",
                  "size": 100
                },
                {
                  "name": "CangVoiceIME-1.3.0.apk",
                  "browser_download_url": "https://github.com/a/b/releases/download/v1.3.0/CangVoiceIME-1.3.0.apk",
                  "size": 6291456
                }
              ]
            }
        """.trimIndent()
        val rel = UpdateCheckerLogic.parseReleaseJson(sample)
        assertNotNull(rel)
        assertEquals("1.3.0", rel?.version)
        assertEquals("新增粵語字詞", rel?.notes)
        assertTrue(rel?.apkUrl?.endsWith(".apk") == true)
        assertEquals(6291456L, rel?.sizeBytes)
    }

    @Test
    fun parsesCustomManifestJsonAndRejectsMissingApk() {
        val custom = """{"version":"2.0.0","apkUrl":"https://example.com/app.apk","notes":"大更新"}"""
        val rel = UpdateCheckerLogic.parseReleaseJson(custom)
        assertNotNull(rel)
        assertEquals("2.0.0", rel?.version)
        assertEquals("https://example.com/app.apk", rel?.apkUrl)

        val broken = """{"tag_name":"v2.0.0","assets":[]}"""
        assertNull(UpdateCheckerLogic.parseReleaseJson(broken))
    }
}
