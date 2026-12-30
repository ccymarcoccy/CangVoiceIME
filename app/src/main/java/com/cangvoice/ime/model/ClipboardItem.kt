package com.cangvoice.ime.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * Single saved entry in the Gboard-style clipboard history.
 */
data class ClipboardItem(
    val id: String,
    val text: String,
    val timestampMs: Long,
    val pinned: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("text", text)
        put("timestampMs", timestampMs)
        put("pinned", pinned)
    }

    companion object {
        fun fromJson(obj: JSONObject): ClipboardItem = ClipboardItem(
            id = obj.optString("id", "${System.nanoTime()}"),
            text = obj.optString("text"),
            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
            pinned = obj.optBoolean("pinned", false)
        )

        fun listToJsonString(items: List<ClipboardItem>): String {
            val arr = JSONArray()
            items.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun listFromJsonString(json: String): List<ClipboardItem> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = fromJson(arr.getJSONObject(i))
                        if (item.text.isNotEmpty()) add(item)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
