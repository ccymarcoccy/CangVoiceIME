package com.cangvoice.ime.translate

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

data class TranslateLang(
    val code: String,
    val shortLabel: String,
    val displayName: String
)

/**
 * Lightweight zero-API-key Google Translate client using HTTPS gtx endpoint,
 * matching Gboard's inline keyboard translation workflow.
 */
object TranslationClient {

    val SUPPORTED_SOURCE_LANGS: List<TranslateLang> = listOf(
        TranslateLang("auto", "偵測", "自動偵測"),
        TranslateLang("zh-TW", "繁中", "繁體中文"),
        TranslateLang("zh-CN", "簡中", "簡體中文"),
        TranslateLang("en", "英文", "英文 (English)"),
        TranslateLang("ja", "日文", "日文 (日本語)"),
        TranslateLang("ko", "韓文", "韓文 (한국어)"),
        TranslateLang("th", "泰文", "泰文 (ไทย)"),
        TranslateLang("fr", "法文", "法文 (Français)"),
        TranslateLang("es", "西文", "西班牙文 (Español)"),
        TranslateLang("de", "德文", "德文 (Deutsch)")
    )

    val SUPPORTED_TARGET_LANGS: List<TranslateLang> = SUPPORTED_SOURCE_LANGS.filter { it.code != "auto" }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    fun findSourceLang(code: String?): TranslateLang =
        SUPPORTED_SOURCE_LANGS.firstOrNull { it.code == code } ?: SUPPORTED_SOURCE_LANGS.first()

    fun findTargetLang(code: String?): TranslateLang =
        SUPPORTED_TARGET_LANGS.firstOrNull { it.code == code } ?: findTargetOrDefault("en")

    private fun findTargetOrDefault(code: String): TranslateLang =
        SUPPORTED_TARGET_LANGS.firstOrNull { it.code == code } ?: SUPPORTED_TARGET_LANGS.first()

    fun buildUrl(text: String, sourceLang: String, targetLang: String): String {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val sl = URLEncoder.encode(sourceLang.ifBlank { "auto" }, "UTF-8")
        val tl = URLEncoder.encode(targetLang.ifBlank { "en" }, "UTF-8")
        return "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=$tl&dt=t&q=$encoded"
    }

    /**
     * Parses the nested JSON array response returned by translate_a/single?client=gtx.
     * Pure JVM function covered by unit tests.
     */
    fun parseGtxResponse(body: String): String? {
        return try {
            val root = JSONArray(body)
            val sentences = root.optJSONArray(0) ?: return null
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val seg = sentences.optJSONArray(i) ?: continue
                val piece = seg.optString(0, "")
                if (piece.isNotEmpty() && piece != "null") {
                    sb.append(piece)
                }
            }
            sb.toString().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    fun translateAsync(
        text: String,
        sourceLang: String,
        targetLang: String,
        callback: (result: String?, error: String?) -> Unit
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            mainHandler.post { callback("", null) }
            return
        }
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                val url = URL(buildUrl(trimmed, sourceLang, targetLang))
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 6000
                    readTimeout = 6000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    mainHandler.post { callback(null, "翻譯服務暫時無回應（$code）") }
                    return@execute
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
                val translated = parseGtxResponse(body)
                mainHandler.post {
                    if (translated != null) {
                        callback(translated, null)
                    } else {
                        callback(null, "無法解析翻譯結果")
                    }
                }
            } catch (_: Exception) {
                mainHandler.post { callback(null, "網絡未連線，無法翻譯") }
            } finally {
                conn?.disconnect()
            }
        }
    }
}
