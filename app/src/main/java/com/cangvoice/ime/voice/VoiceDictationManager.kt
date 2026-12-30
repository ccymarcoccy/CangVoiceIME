package com.cangvoice.ime.voice

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * Gboard-grade Google SpeechRecognizer wrapper supporting:
 * - Bilingual code-switching across Cantonese (yue-Hant-HK), English (en-US), and Mandarin (cmn-Hant-TW)
 * - Android 14+ official ENABLE_LANGUAGE_DETECTION & LANGUAGE_SWITCH_QUICK_RESPONSE
 * - Legacy EXTRA_ADDITIONAL_LANGUAGES hint for Android 13 and older
 * - Continuous dictation (auto-restarts across pauses) OR Gboard-style auto-stop on silence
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
        fun onDetectedLanguageChanged(languageTag: String) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var isActive = false
    private var currentLanguageTag = LANG_CANTONESE
    private var autoStopOnPause = false
    private var consecutiveErrors = 0

    private val restartRunnable = Runnable {
        if (isActive && !autoStopOnPause) {
            startSingleSession()
        }
    }

    fun isListening(): Boolean = isActive

    fun start(languageTag: String, autoStopAfterSilence: Boolean = false) {
        currentLanguageTag = languageTag
        autoStopOnPause = autoStopAfterSilence

        if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            listener.onErrorMessage("請前往「倉語輸入」開啟麥克風權限", fatal = true)
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onErrorMessage("未安裝 Google 語音辨識服務", fatal = true)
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
                        if (autoStopOnPause) {
                            isActive = false
                            listener.onListeningStateChanged(false, currentLanguageTag)
                        } else {
                            scheduleRestart(180L)
                        }
                    }
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> recreateAndRestart(420L)
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        isActive = false
                        listener.onErrorMessage("請前往「倉語輸入」開啟麥克風權限", fatal = true)
                        listener.onListeningStateChanged(false, currentLanguageTag)
                    }
                    SpeechRecognizer.ERROR_NETWORK,
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                        consecutiveErrors++
                        if (consecutiveErrors >= 3) {
                            isActive = false
                            listener.onErrorMessage("網絡中斷，請再試", fatal = true)
                            listener.onListeningStateChanged(false, currentLanguageTag)
                        } else {
                            scheduleRestart(550L)
                        }
                    }
                    else -> {
                        consecutiveErrors++
                        if (consecutiveErrors >= 3) {
                            isActive = false
                            listener.onErrorMessage("語音暫時未能連線 ($error)", fatal = true)
                            listener.onListeningStateChanged(false, currentLanguageTag)
                        } else {
                            recreateAndRestart(320L)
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
                if (autoStopOnPause) {
                    isActive = false
                    listener.onListeningStateChanged(false, currentLanguageTag)
                } else if (isActive) {
                    scheduleRestart(140L)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val best = matches?.firstOrNull().orEmpty().trim()
                if (best.isNotEmpty() && isActive) {
                    listener.onPartialResult(best)
                }
            }

            override fun onLanguageDetection(results: Bundle) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val detected = results.getString(SpeechRecognizer.DETECTED_LANGUAGE)
                    if (!detected.isNullOrBlank()) {
                        listener.onDetectedLanguageChanged(detected)
                    }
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
            listener.onErrorMessage("無法啟動 Google 語音引擎", fatal = true)
            listener.onListeningStateChanged(false, currentLanguageTag)
            return
        }

        val allowedLangs = allowedLanguagesFor(currentLanguageTag)
        val secondaryLangs = allowedLangs.drop(1).toTypedArray()

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, currentLanguageTag)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, currentLanguageTag)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            // Use cloud multilingual model whenever online so Cantonese/English code-switching works cleanly
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            // Legacy multilingual hint respected by older Google Speech Services (API <= 33)
            putExtra("android.speech.extra.EXTRA_ADDITIONAL_LANGUAGES", secondaryLangs)
            // Official Android 14+ (API 34+) automatic language detection & quick switching
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES,
                    ArrayList(allowedLangs)
                )
                putExtra(
                    RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH,
                    RecognizerIntent.LANGUAGE_SWITCH_QUICK_RESPONSE
                )
                putStringArrayListExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES,
                    ArrayList(allowedLangs)
                )
            }
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (autoStopOnPause) 2200L else 3800L
            )
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                if (autoStopOnPause) 1500L else 2600L
            )
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        try {
            sr.startListening(intent)
        } catch (_: Exception) {
            recreateAndRestart(280L)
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
        const val LANG_MANDARIN = "cmn-Hant-TW"

        /**
         * Always lists the active primary mode FIRST, followed by the remaining
         * Cantonese / English / Mandarin tags so mixed-language speech (粵英夾雜
         * or speaking Chinese while in English mode) is accurately recognized.
         */
        fun allowedLanguagesFor(primaryTag: String): List<String> {
            val base = listOf(LANG_CANTONESE, LANG_ENGLISH, LANG_MANDARIN)
            return buildList {
                add(if (primaryTag in base) primaryTag else LANG_CANTONESE)
                base.forEach { if (it !in this) add(it) }
            }
        }

        fun shortBadge(tag: String): String = when {
            tag.startsWith("en", ignoreCase = true) -> "EN/粵"
            tag.startsWith("cmn", ignoreCase = true) || tag.startsWith("zh-TW", ignoreCase = true) -> "國/EN"
            else -> "粵/EN"
        }

        fun nextLanguage(tag: String): String = when (tag) {
            LANG_CANTONESE -> LANG_ENGLISH
            LANG_ENGLISH -> LANG_MANDARIN
            else -> LANG_CANTONESE
        }
    }
}
