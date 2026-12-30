package com.cangvoice.ime.ime

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.CangjieCandidate
import com.cangvoice.ime.data.CangjieDictionary
import com.cangvoice.ime.data.EnglishDictionary
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.data.SystemClipboardWatcher
import com.cangvoice.ime.model.InputMode
import com.cangvoice.ime.model.KeycapLayout
import com.cangvoice.ime.model.PunctuationRule
import com.cangvoice.ime.model.ToolbarConfigLogic
import com.cangvoice.ime.ui.SettingsActivity
import com.cangvoice.ime.voice.SpokenPunctuationConverter
import com.cangvoice.ime.voice.VoiceDictationManager
import com.cangvoice.ime.voice.VoiceTextFormatter

/**
 * 倉語輸入法 v1.6.0 — Full Gboard Voice Typing + 1:1 Gboard Cangjie Layout
 */
class CangVoiceInputMethodService : InputMethodService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: PrefsManager
    private lateinit var cangjieDict: CangjieDictionary
    private lateinit var englishDict: EnglishDictionary
    private lateinit var punctConverter: SpokenPunctuationConverter
    private lateinit var voiceManager: VoiceDictationManager
    private lateinit var clipboardWatcher: SystemClipboardWatcher

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideQuickPasteRunnable = Runnable {
        quickPasteText = null
        btnQuickPaste?.visibility = View.GONE
    }

    // Views
    private var outerShell: FrameLayout? = null
    private var keyboardRoot: LinearLayout? = null
    private var keyboardContainer: LinearLayout? = null
    private var keyboardCanvas: KeyboardCanvasView? = null
    private var swipeSpaceBar: SwipeSpaceBarView? = null
    private var emojiPanel: EmojiPanelView? = null
    private var clipboardPanel: ClipboardPanelView? = null
    private var resizePanel: ResizePanelView? = null
    private var voiceOverlay: LinearLayout? = null

    private var composingBadge: TextView? = null
    private var candidateScroll: HorizontalScrollView? = null
    private var candidateContainer: LinearLayout? = null
    private var quickActionsBar: LinearLayout? = null
    private var toolbarIconsContainer: LinearLayout? = null
    private var btnMicInToolbar: ImageButton? = null
    private var btnUndoInToolbar: ImageButton? = null
    private var btnQuickPaste: TextView? = null

    // Gboard inline voice bar views
    private var voiceToolbarStrip: LinearLayout? = null
    private var voiceWaveBars: List<View> = emptyList()
    private var tvVoiceInlineStatus: TextView? = null
    private var btnVoiceInlineRevert: TextView? = null
    private var btnVoiceInlineLang: TextView? = null
    private var btnVoiceInlineStop: ImageButton? = null

    private var btnMode123: TextView? = null
    private var btnEmojiComma: LinearLayout? = null
    private var ivEmojiCommaIcon: ImageView? = null
    private var tvEmojiCommaChar: TextView? = null
    private var btnPeriodKey: TextView? = null
    private var btnEnterContainer: FrameLayout? = null
    private var ivEnterIcon: ImageView? = null
    private var btnEnterLabel: TextView? = null

    private var voiceStatusText: TextView? = null
    private var voicePartialPreview: TextView? = null
    private var voiceLevelBar: ProgressBar? = null
    private var btnVoiceRevertOverlay: TextView? = null
    private var btnVoiceLangToggle: TextView? = null

    // State
    private var currentMode: InputMode = InputMode.CANGJIE
    private var showSymbolSubpage: Boolean = false
    private var shiftState: Int = 0 // 0=lower, 1=shift, 2=caps
    private var isPasswordOrRestrictedField: Boolean = false
    private var currentVoiceLang: String = VoiceDictationManager.LANG_CANTONESE
    private var hasStreamingVoiceText: Boolean = false

    private val cangjieBuffer = StringBuilder()
    private val englishBuffer = StringBuilder()
    private var currentStreamCandidates: List<CangjieCandidate> = emptyList()
    private var lastCommittedChinese: String = ""

    private var quickPasteText: String? = null
    private var lastVoiceRaw: String? = null
    private var lastVoiceCommitted: String? = null
    private var lastDictatedSegmentLen: Int = 0

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        cangjieDict = CangjieDictionary(this, prefs)
        englishDict = EnglishDictionary(this)
        punctConverter = SpokenPunctuationConverter(prefs.getPunctuationRules())
        prefs.registerListener(this)

        clipboardWatcher = SystemClipboardWatcher(this, prefs) { newItem ->
            mainHandler.post {
                showQuickPasteChip(newItem.text)
                if (clipboardPanel?.visibility == View.VISIBLE) {
                    clipboardPanel?.refresh()
                }
            }
        }
        clipboardWatcher.start()

        Thread {
            cangjieDict.ensureLoaded(prefs.cangjieVersion)
            englishDict.ensureLoaded()
        }.start()

        voiceManager = VoiceDictationManager(this, object : VoiceDictationManager.Listener {
            override fun onListeningStateChanged(listening: Boolean, languageTag: String) {
                updateVoiceUiState(listening, languageTag)
            }

            override fun onPartialResult(text: String) {
                val preview = punctConverter.convert(text)
                val rawOut = if (preview.convertedText.isNotEmpty()) preview.convertedText else text
                val before = if (hasStreamingVoiceText) "" else currentInputConnection?.getTextBeforeCursor(6, 0)?.toString().orEmpty()
                val formatted = VoiceTextFormatter.formatForInsertion(
                    textBeforeCursor = before,
                    dictatedText = rawOut,
                    isEnglishMode = currentVoiceLang == VoiceDictationManager.LANG_ENGLISH
                )
                if (prefs.voiceLiveStreaming && formatted.isNotEmpty()) {
                    currentInputConnection?.setComposingText(formatted, 1)
                    hasStreamingVoiceText = true
                }
                tvVoiceInlineStatus?.apply {
                    setTextColor(activePalette().keyText)
                    this.text = if (formatted.isNotEmpty()) formatted else "聽寫中…"
                }
            }

            override fun onFinalResult(text: String) {
                handleFinalVoiceResult(text)
            }

            override fun onRmsChanged(rmsdB: Float) {
                updateWaveformBars(rmsdB)
            }

            override fun onErrorMessage(message: String, fatal: Boolean) {
                tvVoiceInlineStatus?.apply {
                    setTextColor(activePalette().voiceActive)
                    this.text = message
                }
                if (fatal) {
                    finishStreamingVoiceIfNeeded()
                    mainHandler.postDelayed({
                        if (!voiceManager.isListening()) updateVoiceUiState(false, currentVoiceLang)
                    }, 1800L)
                }
            }
        })
    }

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_root, null)

        outerShell = view.findViewById(R.id.keyboardOuterShell)
        keyboardRoot = view.findViewById(R.id.keyboardRoot)
        keyboardContainer = view.findViewById(R.id.keyboardContainer)
        keyboardCanvas = view.findViewById(R.id.keyboardCanvas)
        swipeSpaceBar = view.findViewById(R.id.swipeSpaceBar)
        emojiPanel = view.findViewById(R.id.emojiPanel)
        clipboardPanel = view.findViewById(R.id.clipboardPanel)
        resizePanel = view.findViewById(R.id.resizePanel)
        voiceOverlay = view.findViewById(R.id.voiceOverlay)

        composingBadge = view.findViewById(R.id.composingBadge)
        candidateScroll = view.findViewById(R.id.candidateScroll)
        candidateContainer = view.findViewById(R.id.candidateContainer)
        quickActionsBar = view.findViewById(R.id.quickActionsBar)
        toolbarIconsContainer = view.findViewById(R.id.toolbarIconsContainer)
        btnQuickPaste = view.findViewById(R.id.btnQuickPaste)

        voiceToolbarStrip = view.findViewById(R.id.voiceToolbarStrip)
        voiceWaveBars = listOf(
            view.findViewById(R.id.voiceWave1),
            view.findViewById(R.id.voiceWave2),
            view.findViewById(R.id.voiceWave3),
            view.findViewById(R.id.voiceWave4)
        )
        tvVoiceInlineStatus = view.findViewById(R.id.tvVoiceInlineStatus)
        btnVoiceInlineRevert = view.findViewById(R.id.btnVoiceInlineRevert)
        btnVoiceInlineLang = view.findViewById(R.id.btnVoiceInlineLang)
        btnVoiceInlineStop = view.findViewById(R.id.btnVoiceInlineStop)

        btnVoiceInlineRevert?.setOnClickListener { revertLastVoicePunctuation() }
        btnVoiceInlineLang?.setOnClickListener {
            vibrate(false)
            finishStreamingVoiceIfNeeded()
            currentVoiceLang = VoiceDictationManager.nextLanguage(currentVoiceLang)
            btnVoiceInlineLang?.text = VoiceDictationManager.shortBadge(currentVoiceLang)
            if (voiceManager.isListening()) {
                voiceManager.stop()
                voiceManager.start(currentVoiceLang, prefs.voiceAutoStopOnPause)
            }
        }
        btnVoiceInlineStop?.setOnClickListener {
            vibrate(false)
            stopVoiceAndShowKeyboard()
        }

        btnMode123 = view.findViewById(R.id.btnMode123)
        btnEmojiComma = view.findViewById(R.id.btnEmojiComma)
        ivEmojiCommaIcon = view.findViewById(R.id.ivEmojiCommaIcon)
        tvEmojiCommaChar = view.findViewById(R.id.tvEmojiCommaChar)
        btnPeriodKey = view.findViewById(R.id.btnPeriodKey)
        btnEnterContainer = view.findViewById(R.id.btnEnterContainer)
        ivEnterIcon = view.findViewById(R.id.ivEnterIcon)
        btnEnterLabel = view.findViewById(R.id.btnEnterLabel)

        voiceStatusText = view.findViewById(R.id.voiceStatusText)
        voicePartialPreview = view.findViewById(R.id.voicePartialPreview)
        voiceLevelBar = view.findViewById(R.id.voiceLevelBar)
        btnVoiceRevertOverlay = view.findViewById(R.id.btnVoiceRevertOverlay)
        btnVoiceLangToggle = view.findViewById(R.id.btnVoiceLangToggle)

        keyboardCanvas?.listener = object : KeyboardCanvasView.Listener {
            override fun onKeyText(text: String) = handleKeyText(text)
            override fun onBackspace() = handleBackspace()
            override fun onShiftToggle(doubleTap: Boolean) {
                if (currentMode == InputMode.CANGJIE) {
                    // Quick toggle to English just like Gboard Cangjie Shift key
                    commitAllComposing()
                    currentMode = InputMode.ENGLISH
                    shiftState = if (doubleTap) 2 else 1
                    refreshKeyboardState(animateSpacebar = true)
                } else {
                    shiftState = when {
                        doubleTap -> 2
                        shiftState == 0 -> 1
                        else -> 0
                    }
                    refreshKeyboardState()
                }
            }
            override fun onShiftLongPressWildcard() {
                if (currentMode == InputMode.CANGJIE) {
                    handleKeyText("*")
                }
            }
            override fun onToggleSymbolPage() {
                showSymbolSubpage = !showSymbolSubpage
                refreshKeyboardState()
            }
            override fun onHaptic(strong: Boolean) = vibrate(strong)
        }

        swipeSpaceBar?.listener = object : SwipeSpaceBarView.Listener {
            override fun onSpaceTap() = handleSpaceTap()
            override fun onModeSwipe(direction: Int) {
                commitAllComposing()
                showSymbolSubpage = false
                currentMode = if (direction > 0) currentMode.next() else currentMode.prev()
                if (!isPasswordOrRestrictedField) prefs.lastInputMode = currentMode
                updateAutoCapitalization()
                refreshKeyboardState(animateSpacebar = true)
            }
            override fun onCursorMove(step: Int) = moveCursor(step)
            override fun onHaptic(strong: Boolean) = vibrate(strong)
        }

        emojiPanel?.listener = object : EmojiPanelView.Listener {
            override fun onEmojiSelected(emoji: String) {
                commitAllComposing()
                currentInputConnection?.commitText(emoji, 1)
                vibrate(false)
            }
            override fun onCloseEmojiPanel() = showKeyboardArea()
            override fun onBackspace() = handleBackspace()
            override fun onOpenGboardStickers() = switchToGboardForStickers()
        }

        clipboardPanel?.bind(prefs, clipboardWatcher)
        clipboardPanel?.listener = object : ClipboardPanelView.Listener {
            override fun onPasteClip(text: String) {
                commitAllComposing()
                currentInputConnection?.commitText(text, 1)
                vibrate(false)
                showKeyboardArea()
            }
            override fun onCloseClipboardPanel() = showKeyboardArea()
        }

        resizePanel?.bind(prefs)
        resizePanel?.listener = object : ResizePanelView.Listener {
            override fun onSizingChanged() = applyKeyboardSizing()
            override fun onCloseResizePanel() = showKeyboardArea()
        }

        // Bottom row actions matching exact Gboard screenshot
        btnMode123?.setOnClickListener {
            vibrate(false)
            commitAllComposing()
            showSymbolSubpage = false
            currentMode = if (currentMode == InputMode.NUMBER) InputMode.CANGJIE else InputMode.NUMBER
            refreshKeyboardState(animateSpacebar = true)
        }

        btnEmojiComma?.setOnClickListener {
            vibrate(false)
            commitAllComposing()
            val comma = if (currentMode == InputMode.CANGJIE) "，" else ","
            currentInputConnection?.commitText(comma, 1)
        }
        btnEmojiComma?.setOnLongClickListener {
            vibrate(true)
            toggleEmojiPanel()
            true
        }

        btnPeriodKey?.setOnClickListener {
            vibrate(false)
            commitAllComposing()
            val period = if (currentMode == InputMode.CANGJIE) "。" else "."
            currentInputConnection?.commitText(period, 1)
        }
        btnPeriodKey?.setOnLongClickListener {
            vibrate(true)
            commitAllComposing()
            val q = if (currentMode == InputMode.CANGJIE) "？" else "?"
            currentInputConnection?.commitText(q, 1)
            true
        }

        btnEnterContainer?.setOnClickListener {
            vibrate(false)
            handleEnterKey()
        }

        btnQuickPaste?.setOnClickListener {
            val clip = quickPasteText ?: return@setOnClickListener
            commitAllComposing()
            currentInputConnection?.commitText(clip, 1)
            vibrate(false)
            mainHandler.removeCallbacks(hideQuickPasteRunnable)
            quickPasteText = null
            btnQuickPaste?.visibility = View.GONE
        }

        btnVoiceRevertOverlay?.setOnClickListener { revertLastVoicePunctuation() }
        view.findViewById<TextView>(R.id.btnVoiceBackspace).setOnClickListener {
            vibrate(false)
            handleBackspace()
        }
        view.findViewById<TextView>(R.id.btnVoiceDone).setOnClickListener {
            vibrate(false)
            stopVoiceAndShowKeyboard()
        }
        btnVoiceLangToggle?.setOnClickListener {
            vibrate(false)
            currentVoiceLang = if (currentVoiceLang == VoiceDictationManager.LANG_CANTONESE) {
                VoiceDictationManager.LANG_ENGLISH
            } else {
                VoiceDictationManager.LANG_CANTONESE
            }
            if (voiceManager.isListening()) {
                voiceManager.stop()
                voiceManager.start(currentVoiceLang)
            }
        }

        rebuildToolbarIcons()
        applyThemePalette()
        applyKeyboardSizing()
        refreshKeyboardState()
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        punctConverter.updateRules(prefs.getPunctuationRules())
        clearComposingBuffers()
        lastCommittedChinese = ""
        showSymbolSubpage = false
        showKeyboardArea()

        if (prefs.clipboardAutoSync) {
            clipboardWatcher.captureCurrentClip(notify = true)
        }

        val inputClass = (info?.inputType ?: 0) and InputType.TYPE_MASK_CLASS
        val variation = (info?.inputType ?: 0) and InputType.TYPE_MASK_VARIATION
        isPasswordOrRestrictedField = false

        currentMode = when {
            inputClass == InputType.TYPE_CLASS_NUMBER ||
                inputClass == InputType.TYPE_CLASS_PHONE ||
                inputClass == InputType.TYPE_CLASS_DATETIME -> {
                isPasswordOrRestrictedField = true
                InputMode.NUMBER
            }
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_URI -> {
                isPasswordOrRestrictedField = true
                shiftState = 0
                InputMode.ENGLISH
            }
            else -> prefs.lastInputMode
        }

        updateEnterLabel(info)
        updateAutoCapitalization()
        rebuildToolbarIcons()
        applyThemePalette()
        applyKeyboardSizing()
        refreshKeyboardState()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboardCanvas?.dismissPopup()
        if (voiceManager.isListening()) voiceManager.stop()
        clearComposingBuffers()
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(hideQuickPasteRunnable)
        prefs.unregisterListener(this)
        clipboardWatcher.stop()
        voiceManager.destroy()
    }

    override fun onSharedPreferenceChanged(sp: SharedPreferences?, key: String?) {
        when (key) {
            PrefsManager.KEY_PUNCT_RULES -> punctConverter.updateRules(prefs.getPunctuationRules())
            PrefsManager.KEY_HEIGHT_PERCENT,
            PrefsManager.KEY_FONT_SCALE_PERCENT,
            PrefsManager.KEY_WIDTH_PERCENT,
            PrefsManager.KEY_WIDTH_ALIGN,
            PrefsManager.KEY_BOTTOM_PADDING_DP -> mainHandler.post {
                applyKeyboardSizing()
                resizePanel?.syncFromPrefs()
            }
            PrefsManager.KEY_THEME_ID -> mainHandler.post { applyThemePalette() }
            PrefsManager.KEY_KEYCAP_LAYOUT,
            PrefsManager.KEY_SHOW_NUMBER_ROW -> mainHandler.post {
                applyKeyboardSizing()
                refreshKeyboardState()
            }
            PrefsManager.KEY_TOOLBAR_CONFIG -> mainHandler.post { rebuildToolbarIcons() }
            PrefsManager.KEY_CJ_VERSION -> Thread {
                cangjieDict.ensureLoaded(prefs.cangjieVersion)
            }.start()
            PrefsManager.KEY_CLIPBOARD_AUTO_SYNC,
            PrefsManager.KEY_CLIPBOARD_AUTO_EXPIRE -> mainHandler.post { clipboardPanel?.refresh() }
        }
    }

    // ---- Continuous Cangjie & Typing Logic ----

    private fun handleKeyText(text: String) {
        clearRevertState()
        val ic = currentInputConnection ?: return

        when (currentMode) {
            InputMode.CANGJIE -> {
                val ch = text.lowercase()
                if (ch.length == 1 && (ch[0] in 'a'..'z' || ch[0] == '*')) {
                    // Continuous multi-character Cangjie stream (up to 30 letters!)
                    if (cangjieBuffer.length < 30) {
                        cangjieBuffer.append(ch)
                        updateCangjieCandidates()
                    } else {
                        vibrate(true)
                    }
                } else {
                    // Digits from top 1–0 row commit any pending Cangjie phrase first
                    commitTopCangjieIfPending()
                    ic.commitText(text, 1)
                }
            }

            InputMode.ENGLISH -> {
                if (text.length == 1 && text[0].isLetter()) {
                    englishBuffer.append(text)
                    ic.setComposingText(englishBuffer.toString(), 1)
                    val suggestions = englishDict.suggest(englishBuffer.toString(), 6)
                    showStringCandidates(suggestions, isCangjie = false)
                    if (shiftState == 1) {
                        shiftState = 0
                        refreshKeyboardState()
                    }
                } else {
                    commitAllComposing()
                    ic.commitText(text, 1)
                    updateAutoCapitalization()
                }
            }

            InputMode.NUMBER -> {
                commitAllComposing()
                ic.commitText(text, 1)
            }
        }
    }

    private fun handleSpaceTap() {
        clearRevertState()
        val ic = currentInputConnection ?: return

        when (currentMode) {
            InputMode.CANGJIE -> {
                if (cangjieBuffer.isNotEmpty()) {
                    val top = currentStreamCandidates.firstOrNull()
                    if (top != null) {
                        selectCangjieCandidate(top)
                    } else {
                        clearComposingBuffers()
                        vibrate(true)
                    }
                } else {
                    ic.commitText(" ", 1)
                }
            }

            InputMode.ENGLISH -> {
                if (englishBuffer.isNotEmpty()) {
                    ic.finishComposingText()
                    englishBuffer.clear()
                    showStringCandidates(emptyList(), isCangjie = false)
                }
                ic.commitText(" ", 1)
                updateAutoCapitalization()
            }

            InputMode.NUMBER -> ic.commitText(" ", 1)
        }
    }

    private fun handleBackspace() {
        val ic = currentInputConnection ?: return
        when {
            currentMode == InputMode.CANGJIE && cangjieBuffer.isNotEmpty() -> {
                cangjieBuffer.deleteCharAt(cangjieBuffer.length - 1)
                if (cangjieBuffer.isEmpty()) {
                    ic.setComposingText("", 1)
                    showAssociationsIfAvailable()
                } else {
                    updateCangjieCandidates()
                }
            }
            currentMode == InputMode.ENGLISH && englishBuffer.isNotEmpty() -> {
                englishBuffer.deleteCharAt(englishBuffer.length - 1)
                if (englishBuffer.isEmpty()) {
                    ic.setComposingText("", 1)
                    showStringCandidates(emptyList(), isCangjie = false)
                } else {
                    ic.setComposingText(englishBuffer.toString(), 1)
                    showStringCandidates(englishDict.suggest(englishBuffer.toString(), 6), isCangjie = false)
                }
            }
            else -> {
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(1, 0)
                }
                if (currentMode == InputMode.ENGLISH) updateAutoCapitalization()
                if (lastCommittedChinese.isNotEmpty()) {
                    lastCommittedChinese = lastCommittedChinese.dropLast(1)
                }
            }
        }
    }

    private fun handleEnterKey() {
        val ic = currentInputConnection ?: return
        if (cangjieBuffer.isNotEmpty()) {
            val top = currentStreamCandidates.firstOrNull()
            if (top != null) {
                selectCangjieCandidate(top)
                return
            } else {
                ic.commitText(cangjieBuffer.toString(), 1)
                clearComposingBuffers()
                return
            }
        }
        commitAllComposing()

        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noEnterAction = ((info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        if (!noEnterAction && action in listOf(
                EditorInfo.IME_ACTION_GO,
                EditorInfo.IME_ACTION_SEARCH,
                EditorInfo.IME_ACTION_SEND,
                EditorInfo.IME_ACTION_NEXT,
                EditorInfo.IME_ACTION_DONE
            )
        ) {
            ic.performEditorAction(action)
        } else {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        if (currentMode == InputMode.ENGLISH) updateAutoCapitalization()
    }

    private fun updateCangjieCandidates() {
        val stream = cangjieBuffer.toString()
        val candidates = cangjieDict.lookupStream(stream, maxResults = 36)
        currentStreamCandidates = candidates

        // Show top segmented Chinese preview inline inside target app (true Gboard experience!)
        val composingPreview = candidates.firstOrNull()?.text ?: CangjieDictionary.codeToRadicals(stream)
        currentInputConnection?.setComposingText(composingPreview, 1)

        // Show radical hint badge (trimmed to last 8 radicals if stream is very long)
        val radicals = CangjieDictionary.codeToRadicals(stream)
        composingBadge?.apply {
            text = if (radicals.length > 7) "…" + radicals.takeLast(6) else radicals
            visibility = View.VISIBLE
        }
        showCangjieStreamCandidates(candidates)
    }

    private fun selectCangjieCandidate(candidate: CangjieCandidate) {
        val ic = currentInputConnection ?: return
        ic.commitText(candidate.text, 1)
        cangjieDict.recordSelection(candidate.text)
        lastCommittedChinese = (lastCommittedChinese + candidate.text).takeLast(4)

        val consumed = candidate.consumedLen.coerceIn(0, cangjieBuffer.length)
        cangjieBuffer.delete(0, consumed)

        if (cangjieBuffer.isEmpty()) {
            showAssociationsIfAvailable()
        } else {
            updateCangjieCandidates()
        }
    }

    private fun commitTopCangjieIfPending() {
        if (cangjieBuffer.isEmpty()) return
        val top = currentStreamCandidates.firstOrNull()
        if (top != null) {
            currentInputConnection?.commitText(top.text, 1)
            cangjieDict.recordSelection(top.text)
            lastCommittedChinese = (lastCommittedChinese + top.text).takeLast(4)
        } else {
            currentInputConnection?.setComposingText("", 1)
        }
        cangjieBuffer.clear()
        currentStreamCandidates = emptyList()
        composingBadge?.visibility = View.GONE
    }

    private fun showAssociationsIfAvailable() {
        composingBadge?.visibility = View.GONE
        val assoc = cangjieDict.getAssociations(lastCommittedChinese, maxResults = 14)
        currentStreamCandidates = assoc.map { CangjieCandidate(it, 0, false) }
        showStringCandidates(assoc, isCangjie = true, keepBadge = false)
    }

    private fun showCangjieStreamCandidates(items: List<CangjieCandidate>) {
        val container = candidateContainer ?: return
        container.removeAllViews()
        if (items.isEmpty()) {
            candidateScroll?.visibility = View.GONE
            quickActionsBar?.visibility = View.VISIBLE
            return
        }
        quickActionsBar?.visibility = View.GONE
        candidateScroll?.visibility = View.VISIBLE
        candidateScroll?.scrollTo(0, 0)

        val d = resources.displayMetrics.density
        val p = activePalette()
        items.forEachIndexed { idx, cand ->
            if (idx > 0) addCandidateDivider(container, p, d)
            val tv = TextView(this).apply {
                text = cand.text
                textSize = 18.5f
                setTextColor(if (idx == 0) p.pillText else p.keyText)
                paint.isFakeBoldText = idx == 0
                isSingleLine = true
                gravity = Gravity.CENTER
                val pH = (14 * d).toInt()
                setPadding(pH, 0, pH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setOnClickListener {
                    vibrate(false)
                    selectCangjieCandidate(cand)
                }
            }
            container.addView(tv)
        }
    }

    private fun showStringCandidates(items: List<String>, isCangjie: Boolean, keepBadge: Boolean = false) {
        val container = candidateContainer ?: return
        container.removeAllViews()
        if (!keepBadge) composingBadge?.visibility = View.GONE

        if (items.isEmpty() && !keepBadge) {
            candidateScroll?.visibility = View.GONE
            quickActionsBar?.visibility = View.VISIBLE
            return
        }

        quickActionsBar?.visibility = View.GONE
        candidateScroll?.visibility = View.VISIBLE
        candidateScroll?.scrollTo(0, 0)

        val d = resources.displayMetrics.density
        val p = activePalette()
        items.forEachIndexed { idx, word ->
            if (idx > 0) addCandidateDivider(container, p, d)
            val tv = TextView(this).apply {
                text = word
                textSize = if (isCangjie) 18f else 15.5f
                setTextColor(if (idx == 0) p.pillText else p.keyText)
                paint.isFakeBoldText = idx == 0
                isSingleLine = true
                gravity = Gravity.CENTER
                val pH = (13 * d).toInt()
                setPadding(pH, 0, pH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setOnClickListener {
                    vibrate(false)
                    if (isCangjie) {
                        currentInputConnection?.commitText(word, 1)
                        cangjieDict.recordSelection(word)
                        lastCommittedChinese = (lastCommittedChinese + word).takeLast(4)
                        showAssociationsIfAvailable()
                    } else {
                        currentInputConnection?.commitText("$word ", 1)
                        englishBuffer.clear()
                        showStringCandidates(emptyList(), isCangjie = false)
                        updateAutoCapitalization()
                    }
                }
            }
            container.addView(tv)
        }
    }

    private fun addCandidateDivider(container: LinearLayout, p: KeyboardPalette, d: Float) {
        val sep = View(this).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(
                (0.75f * d).toInt().coerceAtLeast(1),
                (18 * d).toInt()
            )
        }
        container.addView(sep)
    }

    private fun commitAllComposing() {
        val ic = currentInputConnection
        if (englishBuffer.isNotEmpty()) {
            ic?.finishComposingText()
            englishBuffer.clear()
        }
        if (cangjieBuffer.isNotEmpty()) {
            commitTopCangjieIfPending()
        }
        currentStreamCandidates = emptyList()
        showStringCandidates(emptyList(), isCangjie = true)
    }

    private fun clearComposingBuffers() {
        cangjieBuffer.clear()
        englishBuffer.clear()
        currentStreamCandidates = emptyList()
        composingBadge?.visibility = View.GONE
        candidateScroll?.visibility = View.GONE
        quickActionsBar?.visibility = View.VISIBLE
    }

    private fun moveCursor(step: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (step > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(step)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun updateAutoCapitalization() {
        if (currentMode != InputMode.ENGLISH || isPasswordOrRestrictedField || !prefs.autoCapEnglish) {
            if (shiftState == 1 && currentMode != InputMode.ENGLISH) shiftState = 0
            return
        }
        if (shiftState == 2) return
        val before = currentInputConnection?.getTextBeforeCursor(3, 0)?.toString().orEmpty()
        val shouldCap = before.isEmpty() || before.endsWith("\n") ||
            before.endsWith(". ") || before.endsWith("? ") || before.endsWith("! ")
        shiftState = if (shouldCap) 1 else 0
    }

    // ---- Voice dictation & spoken punctuation ----

    private fun resolveInitialVoiceLanguage(): String {
        val pref = prefs.voiceDefaultLang
        return if (pref == "auto") {
            if (currentMode == InputMode.ENGLISH) {
                VoiceDictationManager.LANG_ENGLISH
            } else {
                VoiceDictationManager.LANG_CANTONESE
            }
        } else {
            pref
        }
    }

    private fun toggleVoiceDictation() {
        commitAllComposing()
        if (voiceManager.isListening()) {
            stopVoiceAndShowKeyboard()
        } else {
            currentVoiceLang = resolveInitialVoiceLanguage()
            lastDictatedSegmentLen = 0
            hasStreamingVoiceText = false
            // Keep keyboard visible underneath so user can hit Backspace / Enter / punctuation live!
            showKeyboardArea()
            quickActionsBar?.visibility = View.GONE
            candidateScroll?.visibility = View.GONE
            composingBadge?.visibility = View.GONE
            voiceToolbarStrip?.visibility = View.VISIBLE
            btnVoiceInlineLang?.text = VoiceDictationManager.shortBadge(currentVoiceLang)
            btnVoiceInlineRevert?.visibility = if (lastVoiceRaw != null) View.VISIBLE else View.GONE
            tvVoiceInlineStatus?.apply {
                setTextColor(activePalette().keyText)
                text = when (currentVoiceLang) {
                    VoiceDictationManager.LANG_ENGLISH -> "Speak now…"
                    VoiceDictationManager.LANG_MANDARIN -> "請說話…"
                    else -> "講嘢中…"
                }
            }
            voiceManager.start(currentVoiceLang, prefs.voiceAutoStopOnPause)
        }
    }

    private fun stopVoiceAndShowKeyboard() {
        finishStreamingVoiceIfNeeded()
        voiceManager.stop()
        voiceToolbarStrip?.visibility = View.GONE
        quickActionsBar?.visibility = View.VISIBLE
    }

    private fun finishStreamingVoiceIfNeeded() {
        if (hasStreamingVoiceText) {
            currentInputConnection?.finishComposingText()
            hasStreamingVoiceText = false
        }
    }

    private fun updateWaveformBars(rmsdB: Float) {
        val d = resources.displayMetrics.density
        val norm = ((rmsdB + 2f) / 10f).coerceIn(0.1f, 1f)
        val multipliers = listOf(0.55f, 1.0f, 0.8f, 0.45f)
        voiceWaveBars.forEachIndexed { idx, v ->
            val hDp = (5f + 17f * norm * multipliers[idx]).coerceIn(4f, 22f)
            v.layoutParams = v.layoutParams?.apply {
                height = (hDp * d).toInt()
            }
            v.requestLayout()
        }
    }

    private fun updateVoiceUiState(listening: Boolean, languageTag: String) {
        val p = activePalette()
        btnMicInToolbar?.setColorFilter(if (listening) p.voiceActive else p.iconTint)
        btnVoiceInlineLang?.text = VoiceDictationManager.shortBadge(languageTag)

        if (listening) {
            quickActionsBar?.visibility = View.GONE
            candidateScroll?.visibility = View.GONE
            composingBadge?.visibility = View.GONE
            voiceToolbarStrip?.visibility = View.VISIBLE
            tvVoiceInlineStatus?.apply {
                setTextColor(p.keyText)
                text = when (languageTag) {
                    VoiceDictationManager.LANG_ENGLISH -> "Speak now…"
                    VoiceDictationManager.LANG_MANDARIN -> "請說話…"
                    else -> "講嘢中…"
                }
            }
        } else {
            finishStreamingVoiceIfNeeded()
            voiceToolbarStrip?.visibility = View.GONE
            if (cangjieBuffer.isEmpty() && englishBuffer.isEmpty()) {
                quickActionsBar?.visibility = View.VISIBLE
            }
        }
    }

    private fun handleFinalVoiceResult(rawText: String) {
        val ic = currentInputConnection ?: return
        val res = punctConverter.convert(rawText)

        // If live streaming wrote partial text into composing span, clear it cleanly before committing final result
        if (hasStreamingVoiceText) {
            ic.setComposingText("", 1)
            hasStreamingVoiceText = false
        }

        for (cmd in res.commands) {
            when (cmd) {
                PunctuationRule.CMD_DELETE_LAST_SENTENCE -> deleteLastSentence()
                PunctuationRule.CMD_DELETE_LAST_CHAR -> ic.deleteSurroundingText(1, 0)
                PunctuationRule.CMD_CLEAR_SESSION -> {
                    if (lastDictatedSegmentLen > 0) {
                        ic.deleteSurroundingText(lastDictatedSegmentLen, 0)
                        lastDictatedSegmentLen = 0
                    }
                }
                PunctuationRule.CMD_UNDO_PUNCT -> revertLastVoicePunctuation()
                PunctuationRule.CMD_SUBMIT_ENTER -> handleEnterKey()
            }
        }

        val before = ic.getTextBeforeCursor(6, 0)?.toString().orEmpty()
        val formatted = if (res.convertedText.isNotEmpty()) {
            VoiceTextFormatter.formatForInsertion(
                textBeforeCursor = before,
                dictatedText = res.convertedText,
                isEnglishMode = currentVoiceLang == VoiceDictationManager.LANG_ENGLISH
            )
        } else ""

        if (formatted.isNotEmpty()) {
            ic.commitText(formatted, 1)
            lastDictatedSegmentLen += formatted.length
            tvVoiceInlineStatus?.apply {
                setTextColor(activePalette().keyText)
                text = formatted.trim()
            }
        }

        if (res.wasConverted && res.convertedText != res.rawText) {
            lastVoiceRaw = res.rawText
            lastVoiceCommitted = formatted
            btnVoiceInlineRevert?.visibility = View.VISIBLE
            updateUndoBadgeState()
        } else {
            clearRevertState()
        }
    }

    private fun handleToolbarUndoTap() {
        if (lastVoiceRaw != null && lastVoiceCommitted != null) {
            revertLastVoicePunctuation()
        } else {
            // Friendly fallback: backspace 1 char when there's no pending punctuation revert
            handleBackspace()
        }
    }

    private fun revertLastVoicePunctuation() {
        val raw = lastVoiceRaw ?: return
        val committed = lastVoiceCommitted ?: return
        val ic = currentInputConnection ?: return
        if (committed.isNotEmpty()) {
            ic.deleteSurroundingText(committed.length, 0)
        }
        ic.commitText(raw, 1)
        lastDictatedSegmentLen = (lastDictatedSegmentLen - committed.length + raw.length).coerceAtLeast(0)
        voicePartialPreview?.text = raw
        clearRevertState()
        vibrate(false)
    }

    private fun clearRevertState() {
        lastVoiceRaw = null
        lastVoiceCommitted = null
        btnVoiceRevertOverlay?.visibility = View.INVISIBLE
        btnVoiceInlineRevert?.visibility = View.GONE
        updateUndoBadgeState()
    }

    private fun updateUndoBadgeState() {
        val p = activePalette()
        val hasRevert = lastVoiceRaw != null
        btnUndoInToolbar?.setColorFilter(if (hasRevert) p.pillText else p.iconTint)
    }

    private fun deleteLastSentence() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(200, 0)?.toString().orEmpty()
        if (before.isEmpty()) return
        val trimmedEnd = before.trimEnd()
        if (trimmedEnd.isEmpty()) {
            ic.deleteSurroundingText(before.length, 0)
            return
        }
        val boundaries = charArrayOf('。', '？', '！', '\n', '.', '?', '!')
        val searchArea = trimmedEnd.dropLast(1)
        val lastBoundary = searchArea.lastIndexOfAny(boundaries)
        val deleteCount = if (lastBoundary >= 0) before.length - (lastBoundary + 1) else before.length
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
            lastDictatedSegmentLen = (lastDictatedSegmentLen - deleteCount).coerceAtLeast(0)
        }
    }

    // ---- Clipboard quick paste ----

    private fun showQuickPasteChip(text: String) {
        if (isPasswordOrRestrictedField) return
        val clean = text.replace('\n', ' ').trim()
        if (clean.isEmpty()) return
        quickPasteText = text
        btnQuickPaste?.apply {
            this.text = "貼上：${clean.take(8)}${if (clean.length > 8) "…" else ""}"
            visibility = View.VISIBLE
        }
        mainHandler.removeCallbacks(hideQuickPasteRunnable)
        mainHandler.postDelayed(hideQuickPasteRunnable, 30_000L)
    }

    // ---- Panels ----

    private fun hideAllPanels() {
        keyboardContainer?.visibility = View.GONE
        voiceOverlay?.visibility = View.GONE
        emojiPanel?.visibility = View.GONE
        clipboardPanel?.visibility = View.GONE
        resizePanel?.visibility = View.GONE
    }

    private fun showKeyboardArea() {
        hideAllPanels()
        keyboardContainer?.visibility = View.VISIBLE
    }

    private fun toggleEmojiPanel() {
        commitAllComposing()
        if (voiceManager.isListening()) voiceManager.stop()
        if (emojiPanel?.visibility == View.VISIBLE) {
            showKeyboardArea()
        } else {
            hideAllPanels()
            emojiPanel?.reloadRecentsIfVisible()
            emojiPanel?.visibility = View.VISIBLE
        }
    }

    private fun toggleClipboardPanel() {
        commitAllComposing()
        if (voiceManager.isListening()) voiceManager.stop()
        if (clipboardPanel?.visibility == View.VISIBLE) {
            showKeyboardArea()
        } else {
            if (prefs.clipboardAutoSync) clipboardWatcher.captureCurrentClip(notify = false)
            hideAllPanels()
            clipboardPanel?.refresh()
            clipboardPanel?.visibility = View.VISIBLE
        }
    }

    private fun toggleResizePanel() {
        commitAllComposing()
        if (voiceManager.isListening()) voiceManager.stop()
        if (resizePanel?.visibility == View.VISIBLE) {
            showKeyboardArea()
        } else {
            hideAllPanels()
            resizePanel?.syncFromPrefs()
            resizePanel?.visibility = View.VISIBLE
        }
    }

    private fun switchToGboardForStickers() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val gboard = imm.enabledInputMethodList.firstOrNull {
            it.packageName == "com.google.android.inputmethod.latin"
        }
        if (gboard != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    switchInputMethod(gboard.id)
                } else {
                    @Suppress("DEPRECATION")
                    imm.setInputMethod(window.window?.attributes?.token, gboard.id)
                }
                return
            } catch (_: Exception) {
            }
        }
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToNextInputMethod(false)
        } else false
        if (!switched) {
            Toast.makeText(this, getString(R.string.gboard_not_found), Toast.LENGTH_SHORT).show()
        }
    }

    // ---- Visual & toolbar helpers ----

    private fun activePalette(): KeyboardPalette =
        KeyboardPalette.resolve(this, KeyboardTheme.fromId(prefs.keyboardThemeId))

    private fun refreshKeyboardState(animateSpacebar: Boolean = false) {
        val layout = KeycapLayout.fromId(prefs.keycapLayoutId)
        keyboardCanvas?.setCangjieDisplayOptions(layout, prefs.showNumberRow)
        keyboardCanvas?.setState(currentMode, showSymbolSubpage, shiftState)

        // Update bottom row labels matching exact mode
        btnMode123?.text = if (currentMode == InputMode.NUMBER) "倉頡" else "?123"
        tvEmojiCommaChar?.text = if (currentMode == InputMode.CANGJIE) "，" else ","
        btnPeriodKey?.text = if (currentMode == InputMode.CANGJIE) "。" else "."

        val badgeOverride = if (currentMode == InputMode.NUMBER && showSymbolSubpage) {
            getString(R.string.mode_symbol)
        } else null
        swipeSpaceBar?.setMode(currentMode, animate = animateSpacebar)
        swipeSpaceBar?.setLabelOverride(badgeOverride)
    }

    private fun rebuildToolbarIcons() {
        val container = toolbarIconsContainer ?: return
        container.removeAllViews()
        btnMicInToolbar = null
        btnUndoInToolbar = null

        val p = activePalette()
        val d = resources.displayMetrics.density
        val padPx = (9 * d).toInt()
        val items = prefs.getToolbarItems().filter { it.visible }

        for (item in items) {
            val iconRes = when (item.id) {
                ToolbarConfigLogic.ID_MENU -> R.drawable.ic_grid
                ToolbarConfigLogic.ID_RESIZE -> R.drawable.ic_resize
                ToolbarConfigLogic.ID_MIC -> R.drawable.ic_mic
                ToolbarConfigLogic.ID_CLIPBOARD -> R.drawable.ic_clipboard
                ToolbarConfigLogic.ID_EMOJI -> R.drawable.ic_emoji
                ToolbarConfigLogic.ID_GIF -> R.drawable.ic_gif
                ToolbarConfigLogic.ID_UNDO -> R.drawable.ic_undo
                else -> continue
            }

            // Evenly spaced full-width Gboard toolbar slots
            val slot = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
            val isUndo = item.id == ToolbarConfigLogic.ID_UNDO
            val btnSize = (38 * d).toInt()
            val btn = ImageButton(this).apply {
                setImageResource(iconRes)
                setColorFilter(p.iconTint)
                setPadding(padPx, padPx, padPx, padPx)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = item.label
                if (isUndo) {
                    // White circular chip matching far-right button in reference screenshot!
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(p.keyBg)
                    }
                    elevation = 1.5f * d
                } else {
                    val outValue = TypedValue()
                    context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
                    setBackgroundResource(outValue.resourceId)
                }
                layoutParams = FrameLayout.LayoutParams(btnSize, btnSize, Gravity.CENTER)
                setOnClickListener {
                    vibrate(item.id == ToolbarConfigLogic.ID_MIC)
                    when (item.id) {
                        ToolbarConfigLogic.ID_MENU -> {
                            startActivity(Intent(this@CangVoiceInputMethodService, SettingsActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }
                        ToolbarConfigLogic.ID_RESIZE -> toggleResizePanel()
                        ToolbarConfigLogic.ID_MIC -> toggleVoiceDictation()
                        ToolbarConfigLogic.ID_CLIPBOARD -> toggleClipboardPanel()
                        ToolbarConfigLogic.ID_EMOJI -> toggleEmojiPanel()
                        ToolbarConfigLogic.ID_GIF -> switchToGboardForStickers()
                        ToolbarConfigLogic.ID_UNDO -> handleToolbarUndoTap()
                    }
                }
            }
            if (item.id == ToolbarConfigLogic.ID_MIC) btnMicInToolbar = btn
            if (isUndo) btnUndoInToolbar = btn

            slot.addView(btn)
            container.addView(slot)
        }
        updateUndoBadgeState()
    }

    private fun applyThemePalette() {
        val p = activePalette()
        val root = keyboardRoot

        outerShell?.setBackgroundColor(p.bg)
        root?.setBackgroundColor(p.bg)
        keyboardContainer?.setBackgroundColor(p.bg)
        root?.findViewById<View>(R.id.toolbarRow)?.setBackgroundColor(p.toolbarBg)
        voiceOverlay?.setBackgroundColor(p.overlayBg)
        emojiPanel?.setBackgroundColor(p.bg)
        clipboardPanel?.setBackgroundColor(p.bg)
        resizePanel?.setBackgroundColor(p.overlayBg)

        keyboardCanvas?.applyPalette(p)
        swipeSpaceBar?.applyPalette(p)

        // Bottom row exact screenshot styling
        applyColorRoundedBg(btnMode123, p.specialBg, 22f)
        btnMode123?.setTextColor(p.keyText)

        applyColorRoundedBg(btnEmojiComma, p.specialBg, 9f)
        ivEmojiCommaIcon?.setColorFilter(p.keyText)
        tvEmojiCommaChar?.setTextColor(p.keyText)

        applyColorRoundedBg(btnPeriodKey, p.keyBg, 8f)
        btnPeriodKey?.setTextColor(p.keyText)

        applyColorRoundedBg(btnEnterContainer, p.accentBg, 22f)
        ivEnterIcon?.setColorFilter(p.accentText)
        btnEnterLabel?.setTextColor(p.accentText)

        applyColorRoundedBg(composingBadge, p.pillBg, 14f)
        composingBadge?.setTextColor(p.pillText)
        applyColorRoundedBg(btnQuickPaste, p.pillBg, 14f)
        btnQuickPaste?.setTextColor(p.pillText)
        applyColorRoundedBg(btnVoiceRevertOverlay, p.chipBg, 14f)
        btnVoiceRevertOverlay?.setTextColor(p.chipText)
        applyColorRoundedBg(btnVoiceLangToggle, p.chipBg, 14f)
        btnVoiceLangToggle?.setTextColor(p.chipText)
        applyColorRoundedBg(root?.findViewById(R.id.btnVoiceBackspace), p.specialBg, 20f)
        root?.findViewById<TextView>(R.id.btnVoiceBackspace)?.setTextColor(p.keyText)
        applyColorRoundedBg(root?.findViewById(R.id.btnVoiceDone), p.accentBg, 20f)
        root?.findViewById<TextView>(R.id.btnVoiceDone)?.setTextColor(p.accentText)
        applyColorRoundedBg(root?.findViewById(R.id.voicePulseDot), p.voiceActive, 5f)

        voiceStatusText?.setTextColor(p.keyText)
        voicePartialPreview?.setTextColor(p.subText)

        // Theme Gboard inline voice bar
        voiceWaveBars.forEach { bar ->
            applyColorRoundedBg(bar, p.pillText, 3f)
        }
        applyColorRoundedBg(btnVoiceInlineRevert, p.chipBg, 14f)
        btnVoiceInlineRevert?.setTextColor(p.chipText)
        applyColorRoundedBg(btnVoiceInlineLang, p.pillBg, 14f)
        btnVoiceInlineLang?.setTextColor(p.pillText)
        btnVoiceInlineStop?.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(p.voiceActive)
        }
        rebuildToolbarIcons()
    }

    private fun applyColorRoundedBg(view: View?, colorInt: Int, radiusDp: Float) {
        view ?: return
        val bg = GradientDrawable().apply {
            setColor(colorInt)
            cornerRadius = radiusDp * resources.displayMetrics.density
        }
        view.background = bg
    }

    private fun applyKeyboardSizing() {
        val d = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels

        val hScale = prefs.keyboardHeightPercent / 100f
        // Slightly taller base when 4-row full-size number row is enabled (exact screenshot proportions!)
        val baseCanvasDp = if (prefs.showNumberRow) 216f else 172f
        val canvasH = (baseCanvasDp * hScale * d).toInt()
        val overlayH = (canvasH + (54f * d).toInt()).coerceAtLeast((240f * d).toInt())

        keyboardCanvas?.setFontScale(prefs.keyFontScalePercent / 100f)
        keyboardCanvas?.layoutParams = keyboardCanvas?.layoutParams?.apply { height = canvasH }
        voiceOverlay?.layoutParams = voiceOverlay?.layoutParams?.apply { height = overlayH }
        emojiPanel?.layoutParams = emojiPanel?.layoutParams?.apply { height = overlayH }
        clipboardPanel?.layoutParams = clipboardPanel?.layoutParams?.apply { height = overlayH }
        resizePanel?.layoutParams = resizePanel?.layoutParams?.apply { height = overlayH }

        val wPct = prefs.keyboardWidthPercent
        val targetW = if (wPct >= 100) ViewGroup.LayoutParams.MATCH_PARENT else (screenW * (wPct / 100f)).toInt()
        val gravity = when (prefs.keyboardAlign) {
            0 -> Gravity.START
            2 -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }
        keyboardRoot?.layoutParams = (keyboardRoot?.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = targetW
            this.gravity = gravity
        } ?: FrameLayout.LayoutParams(targetW, ViewGroup.LayoutParams.WRAP_CONTENT, gravity)

        val bottomPadPx = (prefs.bottomPaddingDp * d).toInt()
        outerShell?.setPadding(0, 0, 0, bottomPadPx)
    }

    private fun updateEnterLabel(info: EditorInfo?) {
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val textLabel = when (action) {
            EditorInfo.IME_ACTION_SEARCH -> "搜尋"
            EditorInfo.IME_ACTION_SEND -> "傳送"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_NEXT -> "下個"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> null
        }
        if (textLabel != null) {
            ivEnterIcon?.visibility = View.GONE
            btnEnterLabel?.visibility = View.VISIBLE
            btnEnterLabel?.text = textLabel
        } else {
            btnEnterLabel?.visibility = View.GONE
            ivEnterIcon?.visibility = View.VISIBLE
        }
    }

    private fun vibrate(strong: Boolean) {
        val strength = prefs.hapticStrength
        if (strength <= 0) return
        val durationMs = if (strong) (16L + strength / 5L) else (8L + strength / 10L)
        val amplitude = ((strength / 100f) * (if (strong) 255 else 150)).toInt().coerceIn(1, 255)
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (vibrator.hasAmplitudeControl()) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
            } else {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }
}
