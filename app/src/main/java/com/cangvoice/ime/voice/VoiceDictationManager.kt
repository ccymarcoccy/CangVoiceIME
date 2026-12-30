package com.cangvoice.ime.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Continuous Google SpeechRecognizer wrapper designed for running inside an InputMethodService.
 * Automatically chains recognition sessions across pauses until the user explicitly taps stop.
 */
class VoiceDictationManager(
    private val context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onListeningStateChanged(listening: Boolean, languageTag: String)
        fun onPartialResult(text: String)
        fun onFinalResult(text: String)
        fun onRmsChanged(rmsdB: Float)
        fun onErrorMessage(message: String, fatal: Boolean)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isActive = false
    private var currentLanguageTag = LANG_CANTONESE
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (isActive) {
            startSingleSession()
        }
    }

    fun isListening(): Boolean = isActive

    fun start(languageTag: String) {
        currentLanguageTag = languageTag
        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            listener.onErrorMessage("請先開啟麥克風權限", fatal = true)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onErrorMessage("此裝置未安裝 Google 語音辨識服務", fatal = true)
            return
        }

        isActive = true
        consecutiveErrors = 0
        listener.onListeningStateChanged(true, currentLanguageTag)
        mainHandler.post { startSingleSession() }
    }

    fun stop() {
        isActive = false
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.post {
            try {
                recognizer?.stopListening()
                recognizer?.cancel()
            } catch (_: Exception) {
            }
            listener.onListeningStateChanged(false, currentLanguageTag)
        }
    }

    fun destroy() {
        isActive = false
        mainHandler.removeCallbacks(restartRunnable)
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private fun ensureRecognizer(): SpeechRecognizer? {
        recognizer?.let { return it }
        val component = findGoogleRecognitionService()
        val created = try {
            if (component != null) {
                SpeechRecognizer.createSpeechRecognizer(context, component)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        } catch (_: Exception) {
            try {
                SpeechRecognizer.createSpeechRecognizer(context)
            } catch (_: Exception) {
                null
            }
        } ?: return null

        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                consecutiveErrors = 0
            }

            override fun onBeginningOfSpeech() {}

            override fun onRmsChanged(rmsdB: Float) {
                if (isActive) listener.onRmsChanged(rmsdB)
            }

            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                if (!isActive) return
                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                        // Normal pause during continuous dictation — seamlessly restart!
                        scheduleRestart(200L)
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                        recreateAndRestart(450L)
                    }
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        isActive = false
                        listener.onErrorMessage("麥克風權限未開啟，請前往「倉語輸入法」設定頁授權", fatal = true)
                        listener.onListeningStateChanged(false, currentLanguageTag)
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        consecutiveErrors++
                        if (consecutiveErrors >= 3) {
                            isActive = false
                            listener.onErrorMessage("網絡連線中斷，請檢查連線後再試", fatal = true)
                            listener.onListeningStateChanged(false, currentLanguageTag)
                        } else {
                            scheduleRestart(600L)
                        }
                    }
                    else -> {
                        consecutiveErrors++
                        if (consecutiveErrors >= 3) {
                            isActive = false
                            listener.onErrorMessage("語音服務暫時無法使用 (代碼 $error)", fatal = true)
                            listener.onListeningStateChanged(false, currentLanguageTag)
                        } else {
                            recreateAndRestart(350L)
                        }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull().orEmpty().trim()
                if (best.isNotEmpty()) {
                    listener.onFinalResult(best)
                }
                consecutiveErrors = 0
                if (isActive) {
                    scheduleRestart(160L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull().orEmpty().trim()
                if (best.isNotEmpty() && isActive) {
                    listener.onPartialResult(best)
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        recognizer = created
        return created
    }

    private fun startSingleSession() {
        if (!isActive) return
        val sr = ensureRecognizer() ?: run {
            isActive = false
            listener.onErrorMessage("無法啟動語音辨識引擎", fatal = true)
            listener.onListeningStateChanged(false, currentLanguageTag)
            return
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguageTag)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 3500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 2500L)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            sr.startListening(intent)
        } catch (_: Exception) {
            recreateAndRestart(300L)
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        mainHandler.removeCallbacks(restartRunnable)
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun recreateAndRestart(delayMs: Long) {
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
        scheduleRestart(delayMs)
    }

    private fun findGoogleRecognitionService(): ComponentName? {
        val intent = Intent("android.speech.RecognitionService")
        val services = context.packageManager.queryIntentServices(intent, 0)
        // Prefer Google TTS / Google Quick Search Box speech service for best Cantonese accuracy
        val preferredPackages = listOf(
            "com.google.android.tts",
            "com.google.android.googlequicksearchbox",
            "com.google.android.as"
        )
        for (pkg in preferredPackages) {
            val match = services.firstOrNull { it.serviceInfo.packageName == pkg }
            if (match != null) {
                return ComponentName(match.serviceInfo.packageName, match.serviceInfo.name)
            }
        }
        return null
    }

    companion object {
        const val LANG_CANTONESE = "yue-Hant-HK"
        const val LANG_ENGLISH = "en-US"
    }
}
