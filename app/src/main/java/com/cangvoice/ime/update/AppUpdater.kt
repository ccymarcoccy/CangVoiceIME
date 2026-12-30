package com.cangvoice.ime.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Handles checking, downloading (with progress), validating, and launching the
 * Android system package installer for in-app updates.
 */
class AppUpdater(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())

    interface CheckCallback {
        fun onUpdateAvailable(release: UpdateRelease)
        fun onUpToDate(currentVersion: String)
        fun onError(message: String)
    }

    interface DownloadCallback {
        fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long)
        fun onReadyToInstall(apkFile: File)
        fun onError(message: String)
    }

    fun checkForUpdate(currentVersion: String, feedUrl: String, callback: CheckCallback) {
        val urlStr = feedUrl.trim()
        if (urlStr.isEmpty()) {
            callback.onError("尚未設定更新網址（請先設定更新來源）")
            return
        }
        val fetchUrl = if (urlStr.contains("raw.githubusercontent.com")) {
            val sep = if (urlStr.contains("?")) "&" else "?"
            "$urlStr${sep}t=${System.currentTimeMillis()}"
        } else {
            urlStr
        }

        Thread {
            var conn: HttpURLConnection? = null
            try {
                conn = openFollowingRedirects(fetchUrl, accept = "application/vnd.github+json, application/json")
                val code = conn.responseCode
                if (code == 404) {
                    mainHandler.post { callback.onError("未搵到發佈版本（404），請確認更新網址是否已發佈 Release") }
                    return@Thread
                }
                if (code !in 200..299) {
                    mainHandler.post { callback.onError("檢查更新失敗（HTTP $code）") }
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val release = UpdateCheckerLogic.parseReleaseJson(body)
                if (release == null) {
                    mainHandler.post { callback.onError("更新資訊格式無法識別，或暫未包含 APK 檔案") }
                    return@Thread
                }
                mainHandler.post {
                    if (UpdateCheckerLogic.isNewerVersion(currentVersion, release.version)) {
                        callback.onUpdateAvailable(release)
                    } else {
                        callback.onUpToDate(currentVersion)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post { callback.onError("連線失敗：${e.localizedMessage ?: "請檢查網絡"}") }
            } finally {
                conn?.disconnect()
            }
        }.start()
    }

    fun downloadApk(release: UpdateRelease, callback: DownloadCallback) {
        Thread {
            var conn: HttpURLConnection? = null
            try {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(dir, "CangVoiceIME-${release.version}.apk")
                if (outFile.exists()) outFile.delete()

                conn = openFollowingRedirects(release.apkUrl, accept = "application/vnd.android.package-archive, */*")
                val code = conn.responseCode
                if (code !in 200..299) {
                    mainHandler.post { callback.onError("下載失敗（HTTP $code）") }
                    return@Thread
                }

                val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.sizeBytes
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read == -1) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    val snapDown = downloaded
                                    mainHandler.post { callback.onProgress(pct, snapDown, total) }
                                }
                            }
                        }
                        output.flush()
                    }
                }

                if (!isValidApkZipHeader(outFile)) {
                    outFile.delete()
                    mainHandler.post { callback.onError("下載檔案並非有效 APK，已自動清除") }
                    return@Thread
                }

                mainHandler.post { callback.onReadyToInstall(outFile) }
            } catch (e: Exception) {
                mainHandler.post { callback.onError("下載中斷：${e.localizedMessage ?: "未知錯誤"}") }
            } finally {
                conn?.disconnect()
            }
        }.start()
    }

    fun launchInstaller(apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }

    private fun openFollowingRedirects(startUrl: String, accept: String): HttpURLConnection {
        var url = startUrl
        repeat(6) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("Accept", accept)
                setRequestProperty("User-Agent", "CangVoiceIME-Android-Updater")
            }
            val code = conn.responseCode
            if (code in 301..303 || code == 307 || code == 308) {
                val loc = conn.getHeaderField("Location") ?: return conn
                conn.disconnect()
                url = if (loc.startsWith("http")) loc else URL(URL(url), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("重導向次數過多")
    }

    private fun isValidApkZipHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 1024L) return false
        return FileInputStream(file).use { fis ->
            val header = ByteArray(4)
            fis.read(header) == 4 &&
                header[0] == 'P'.code.toByte() &&
                header[1] == 'K'.code.toByte()
        }
    }
}
