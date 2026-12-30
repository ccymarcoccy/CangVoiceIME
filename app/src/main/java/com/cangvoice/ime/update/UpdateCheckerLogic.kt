package com.cangvoice.ime.update

import org.json.JSONObject

data class UpdateRelease(
    val version: String,
    val apkUrl: String,
    val notes: String,
    val sizeBytes: Long = 0L
)

/**
 * Pure Kotlin update feed parsing and semantic version comparison (unit-testable).
 * Supports both GitHub Releases API JSON and custom {"version","apkUrl","notes"} JSON feeds.
 */
object UpdateCheckerLogic {
    fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore('-')

    fun isNewerVersion(currentVersion: String, candidateVersion: String): Boolean {
        val cur = parseParts(normalizeVersion(currentVersion))
        val cand = parseParts(normalizeVersion(candidateVersion))
        val maxLen = maxOf(cur.size, cand.size)
        for (i in 0 until maxLen) {
            val a = cur.getOrElse(i) { 0 }
            val b = cand.getOrElse(i) { 0 }
            if (b != a) return b > a
        }
        return false
    }

    private fun parseParts(v: String): List<Int> =
        v.split('.').map { part -> part.filter { it.isDigit() }.toIntOrNull() ?: 0 }

    fun parseReleaseJson(jsonText: String): UpdateRelease? {
        return try {
            val obj = JSONObject(jsonText)
            // Case 1: GitHub Releases API (/repos/{owner}/{repo}/releases/latest)
            if (obj.has("tag_name") && obj.has("assets")) {
                val tag = normalizeVersion(obj.optString("tag_name"))
                val notes = obj.optString("body").ifBlank { obj.optString("name", "新版本更新") }
                val assets = obj.optJSONArray("assets") ?: return null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    val url = asset.optString("browser_download_url")
                    val size = asset.optLong("size", 0L)
                    if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                        return UpdateRelease(
                            version = tag,
                            apkUrl = url,
                            notes = notes.trim(),
                            sizeBytes = size
                        )
                    }
                }
                return null
            }

            // Case 2: Simple custom JSON manifest
            val version = normalizeVersion(obj.optString("version"))
            val apkUrl = obj.optString("apkUrl")
            val notes = obj.optString("notes", "新版本更新")
            val size = obj.optLong("sizeBytes", 0L)
            if (version.isNotEmpty() && apkUrl.startsWith("http")) {
                UpdateRelease(version = version, apkUrl = apkUrl, notes = notes.trim(), sizeBytes = size)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }
}
