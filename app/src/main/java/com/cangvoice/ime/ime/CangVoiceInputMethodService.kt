package com.cangvoice.ime.ime

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.drawable.GradientDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.CangjieCandidate
import com.cangvoice.ime.data.CangjieDictionary
import com.cangvoice.ime.data.EnglishDictionary
import com.cangvoice.ime.data.PersonalPhraseLearner
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.data.SystemClipboardWatcher
import com.cangvoice.ime.model.InputMode
import com.cangvoice.ime.model.KeycapLayout
import com.cangvoice.ime.model.PunctuationRule
import com.cangvoice.ime.model.ToolbarConfigLogic
import com.cangvoice.ime.translate.TranslationClient
import com.cangvoice.ime.ui.SettingsActivity
import com.cangvoice.ime.voice.CantoneseAutoPunctuator
import com.cangvoice.ime.voice.SpokenPunctuationConverter
import com.cangvoice.ime.voice.VoiceDictationManager
import com.cangvoice.ime.voice.VoiceTextFormatter

/**
 * 倉語輸入 v2.0.0 — Multi-touch Rollover, Backspace Slide Word-Delete, 25k English Fuzzy Correction
 * + Double-Space Period, Quick Punctuation Popup, 5-Col Candidate Grid, Cantonese Auto-Punctuation,
 * Text Editing Panel & JSON Backup/Restore
 */
class CangVoiceInputMethodService : InputMethodService(),
    SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var prefs: PrefsManager
    private lateinit var cangjieDict: CangjieDictionary
    private lateinit var englishDict: EnglishDictionary
    private lateinit var punctConverter: SpokenPunctuationConverter
    private lateinit var voiceManager: VoiceDictationManager
    private lateinit var clipboardWatcher: SystemClipboardWatcher
    private lateinit var quickPunctPopup: QuickPunctuationPopup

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
    private var textEditPanel: TextEditPanelView? = null
    private var candidateGridOverlay: CandidateGridOverlay? = null
    private var voiceOverlay: LinearLayout? = null

    private var composingBadge: TextView? = null
    private var candidateScroll: HorizontalScrollView? = null
    private var candidateContainer: LinearLayout? = null
    private var btnExpandCandidates: TextView? = null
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

    // Gboard inline translate bar views
    private var translatePanel: LinearLayout? = null
    private var btnTranslateSrc: TextView? = null
    private var btnTranslateSwap: ImageButton? = null
    private var btnTranslateTgt: TextView? = null
    private var btnTranslatePaste: TextView? = null
    private var btnTranslateClose: ImageButton? = null
    private var tvTranslateInput: TextView? = null
    private var tvTranslateOutput: TextView? = null
    private var btnTranslateInsert: TextView? = null

    private var btnMode123: TextView? = null
    private var btnEmojiComma: LinearLayout? = null
    private var ivEmojiCommaIcon: ImageView? = null
    private var tvEmojiCommaChar: TextView? = null
    private var btnGlobeKey: FrameLayout? = null
    private var ivGlobeIcon: ImageView? = null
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
    private var modeBeforeNumber: InputMode = InputMode.CANGJIE
    private var showSymbolSubpage: Boolean = false
    private var shiftState: Int = 0 // 0=lower, 1=shift, 2=caps
    private var isPasswordOrRestrictedField: Boolean = false
    private var isNumericField: Boolean = false
    private var currentVoiceLang: String = VoiceDictationManager.LANG_CANTONESE
    private var hasStreamingVoiceText: Boolean = false

    private val personalLearner = PersonalPhraseLearner()
    private var prev2Token: String? = null
    private var prev1Token: String? = null
    private var isSavingLearner: Boolean = false
    private val saveLearnerRunnable = Runnable { persistPersonalLearnerIfDirty() }

    private var isTranslateOpen: Boolean = false
    private val translateInputBuffer = StringBuilder()
    private var lastTranslatedOutput: String = ""
    private var translateRequestSeq: Int = 0
    private val translateRunnable = Runnable { runLiveTranslation() }

    private val cangjieBuffer = StringBuilder()
    private val englishBuffer = StringBuilder()
    private var currentStreamCandidates: List<CangjieCandidate> = emptyList()
    private var currentStringCandidates: List<String> = emptyList()
    private var currentStringCandidatesIsCangjie: Boolean = true
    private var currentGridIsCangjieStream: Boolean = false
    private var lastCommittedChinese: String = ""
    private var lastComposingEditMs: Long = 0L
    private var lastLocalEditMs: Long = 0L
    private var lastComposingLen: Int = 0
    private var lastComposingDelta: Int? = null

    // English fuzzy auto-correct + 1-tap Backspace undo + double-space period state
    private var pendingAutoCorrection: String? = null
    private var lastAutoCorrectOriginal: String? = null
    private var lastAutoCorrectReplaced: String? = null
    private var lastSpaceTapMs: Long = 0L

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
        quickPunctPopup = QuickPunctuationPopup(this)
        personalLearner.loadFromJson(prefs.loadPersonalNgramsJson())
        prefs.registerListener(this)

        clipboardWatcher = SystemClipboardWatcher(this, prefs) {
            mainHandler.post {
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
                if (prefs.voiceLiveStreaming && !isTranslateOpen && formatted.isNotEmpty()) {
                    markLocalEdit(composing = true)
                    currentInputConnection?.setComposingText(formatted, 1)
                    hasStreamingVoiceText = true
                }
                // Match Gboard: dictated words appear ONLY inside the app's text field,
                // never echoed inside the keyboard's top toolbar.
                tvVoiceInlineStatus?.apply {
                    setTextColor(activePalette().keyText)
                    this.text = voiceListeningLabel(currentVoiceLang)
                }
            }

            override fun onFinalResult(text: String) {
                handleFinalVoiceResult(text)
            }

            override fun onRmsChanged(rmsdB: Float) {
                updateWaveformBars(rmsdB)
            }

            override fun onDetectedLanguageChanged(languageTag: String) {
                btnVoiceInlineLang?.text = VoiceDictationManager.shortBadge(languageTag)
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
        textEditPanel = view.findViewById(R.id.textEditPanel)
        candidateGridOverlay = view.findViewById(R.id.candidateGridOverlay)
        voiceOverlay = view.findViewById(R.id.voiceOverlay)

        composingBadge = view.findViewById(R.id.composingBadge)
        candidateScroll = view.findViewById(R.id.candidateScroll)
        candidateContainer = view.findViewById(R.id.candidateContainer)
        btnExpandCandidates = view.findViewById(R.id.btnExpandCandidates)
        quickActionsBar = view.findViewById(R.id.quickActionsBar)
        toolbarIconsContainer = view.findViewById(R.id.toolbarIconsContainer)
        btnQuickPaste = view.findViewById(R.id.btnQuickPaste)

        btnExpandCandidates?.setOnClickListener {
            vibrate(false)
            toggleCandidateGrid()
        }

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

        // Gboard inline Translate bar
        translatePanel = view.findViewById(R.id.translatePanel)
        btnTranslateSrc = view.findViewById(R.id.btnTranslateSrc)
        btnTranslateSwap = view.findViewById(R.id.btnTranslateSwap)
        btnTranslateTgt = view.findViewById(R.id.btnTranslateTgt)
        btnTranslatePaste = view.findViewById(R.id.btnTranslatePaste)
        btnTranslateClose = view.findViewById(R.id.btnTranslateClose)
        tvTranslateInput = view.findViewById(R.id.tvTranslateInput)
        tvTranslateOutput = view.findViewById(R.id.tvTranslateOutput)
        btnTranslateInsert = view.findViewById(R.id.btnTranslateInsert)

        btnTranslateSrc?.setOnClickListener { showTranslateLangMenu(it, isSource = true) }
        btnTranslateTgt?.setOnClickListener { showTranslateLangMenu(it, isSource = false) }
        btnTranslateSwap?.setOnClickListener {
            vibrate(false)
            val oldSrc = prefs.translateSourceLang
            val oldTgt = prefs.translateTargetLang
            if (oldSrc == "auto") {
                prefs.translateSourceLang = oldTgt
                prefs.translateTargetLang = if (oldTgt == "zh-TW") "en" else "zh-TW"
            } else {
                prefs.translateSourceLang = oldTgt
                prefs.translateTargetLang = oldSrc
            }
            if (lastTranslatedOutput.isNotBlank()) {
                translateInputBuffer.clear()
                translateInputBuffer.append(lastTranslatedOutput)
                tvTranslateInput?.text = translateInputBuffer.toString()
            }
            refreshTranslateLabels()
            scheduleLiveTranslation(immediate = true)
        }
        btnTranslatePaste?.setOnClickListener {
            vibrate(false)
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
            if (clipText.isNotEmpty()) {
                translateInputBuffer.clear()
                translateInputBuffer.append(clipText)
                tvTranslateInput?.text = clipText
                scheduleLiveTranslation(immediate = true)
            } else {
                Toast.makeText(this, "剪貼簿無文字", Toast.LENGTH_SHORT).show()
            }
        }
        btnTranslateInsert?.setOnClickListener {
            vibrate(false)
            insertTranslatedText()
        }
        btnTranslateClose?.setOnClickListener {
            vibrate(false)
            closeTranslatePanel()
        }
        refreshTranslateLabels()

        btnMode123 = view.findViewById(R.id.btnMode123)
        btnEmojiComma = view.findViewById(R.id.btnEmojiComma)
        ivEmojiCommaIcon = view.findViewById(R.id.ivEmojiCommaIcon)
        tvEmojiCommaChar = view.findViewById(R.id.tvEmojiCommaChar)
        btnGlobeKey = view.findViewById(R.id.btnGlobeKey)
        ivGlobeIcon = view.findViewById(R.id.ivGlobeIcon)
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
            override fun onBackspaceSlideWordDelete() = handleBackspaceSlideWordDelete()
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
                if (!isPasswordOrRestrictedField && currentMode != InputMode.NUMBER) {
                    prefs.lastInputMode = currentMode
                }
                if (currentMode != InputMode.NUMBER) modeBeforeNumber = currentMode
                updateAutoCapitalization()
                refreshKeyboardState(animateSpacebar = true)
            }
            override fun onCursorMove(step: Int) = moveCursor(step)
            override fun onHaptic(strong: Boolean) = vibrate(strong)
        }

        emojiPanel?.listener = object : EmojiPanelView.Listener {
            override fun onEmojiSelected(emoji: String) {
                commitAllComposing()
                commitToTargetOrTranslate(emoji)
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
                commitToTargetOrTranslate(text)
                vibrate(false)
                showKeyboardArea()
            }
            override fun onEditPinnedClip(item: com.cangvoice.ime.model.ClipboardItem) {
                val intent = com.cangvoice.ime.ui.ClipboardPinEditActivity
                    .createEditIntent(this@CangVoiceInputMethodService, item.id, item.text)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
            }
            override fun onCloseClipboardPanel() = showKeyboardArea()
            override fun onHaptic(strong: Boolean) = vibrate(strong)
        }

        resizePanel?.bind(prefs)
        resizePanel?.listener = object : ResizePanelView.Listener {
            override fun onSizingChanged() = applyKeyboardSizing()
            override fun onCloseResizePanel() = showKeyboardArea()
        }

        textEditPanel?.listener = object : TextEditPanelView.Listener {
            override fun onMoveCursorKey(keyCode: Int, extendSelection: Boolean) {
                commitAllComposing()
                val ic = currentInputConnection ?: return
                resetSentenceContext()
                clearAutoCorrectUndo()
                markLocalEdit()
                val now = SystemClock.uptimeMillis()
                val meta = if (extendSelection) KeyEvent.META_SHIFT_ON else 0
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
                ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
            }
            override fun onSelectAll() {
                commitAllComposing()
                markLocalEdit()
                currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
            }
            override fun onCopy() {
                commitAllComposing()
                currentInputConnection?.performContextMenuAction(android.R.id.copy)
                Toast.makeText(this@CangVoiceInputMethodService, "已複製", Toast.LENGTH_SHORT).show()
            }
            override fun onCut() {
                commitAllComposing()
                markLocalEdit()
                currentInputConnection?.performContextMenuAction(android.R.id.cut)
            }
            override fun onPaste() {
                commitAllComposing()
                markLocalEdit()
                currentInputConnection?.performContextMenuAction(android.R.id.paste)
            }
            override fun onBackspace() = handleBackspace()
            override fun onCloseTextEdit() = showKeyboardArea()
            override fun onHaptic(strong: Boolean) = vibrate(strong)
        }

        candidateGridOverlay?.listener = object : CandidateGridOverlay.Listener {
            override fun onPickCandidateIndex(index: Int) {
                vibrate(false)
                showKeyboardArea()
                if (currentGridIsCangjieStream) {
                    currentStreamCandidates.getOrNull(index)?.let { selectCangjieCandidate(it) }
                } else {
                    currentStringCandidates.getOrNull(index)?.let {
                        commitStringCandidate(it, currentStringCandidatesIsCangjie)
                    }
                }
            }
            override fun onCloseGrid() = showKeyboardArea()
        }

        // Bottom row actions matching exact reference screenshots
        btnMode123?.setOnClickListener {
            vibrate(false)
            commitAllComposing()
            showSymbolSubpage = false
            if (currentMode == InputMode.NUMBER) {
                currentMode = modeBeforeNumber
            } else {
                modeBeforeNumber = currentMode
                currentMode = InputMode.NUMBER
            }
            refreshKeyboardState(animateSpacebar = true)
        }

        btnEmojiComma?.setOnClickListener {
            vibrate(false)
            commitAllComposing()
            val comma = if (isEnglishSymbolContext()) "," else "，"
            commitToTargetOrTranslate(comma)
        }
        btnEmojiComma?.setOnLongClickListener {
            vibrate(true)
            toggleEmojiPanel()
            true
        }

        btnGlobeKey?.setOnClickListener {
            vibrate(true)
            commitAllComposing()
            showSymbolSubpage = false
            currentMode = if (currentMode == InputMode.CANGJIE) InputMode.ENGLISH else InputMode.CANGJIE
            modeBeforeNumber = currentMode
            if (!isPasswordOrRestrictedField) prefs.lastInputMode = currentMode
            updateAutoCapitalization()
            refreshKeyboardState(animateSpacebar = true)
        }
        btnGlobeKey?.setOnLongClickListener {
            vibrate(true)
            commitAllComposing()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
            true
        }

        btnPeriodKey?.setOnClickListener {
            vibrate(false)
            commitAllComposing()
            val period = if (isEnglishSymbolContext()) "." else "。"
            commitToTargetOrTranslate(period)
        }
        btnPeriodKey?.setOnLongClickListener { anchor ->
            vibrate(true)
            quickPunctPopup.show(
                anchor = anchor,
                palette = activePalette(),
                isEnglish = isEnglishSymbolContext()
            ) { sym ->
                vibrate(false)
                commitAllComposing()
                commitToTargetOrTranslate(sym)
            }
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
        isNumericField = false

        currentMode = when {
            inputClass == InputType.TYPE_CLASS_NUMBER ||
                inputClass == InputType.TYPE_CLASS_PHONE ||
                inputClass == InputType.TYPE_CLASS_DATETIME -> {
                isPasswordOrRestrictedField = true
                isNumericField = true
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
            else -> {
                val saved = prefs.lastInputMode
                if (saved == InputMode.NUMBER) InputMode.CANGJIE else saved
            }
        }
        if (currentMode != InputMode.NUMBER) modeBeforeNumber = currentMode
        prev2Token = null
        prev1Token = null
        lastCommittedChinese = ""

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
        quickPunctPopup.dismiss()
        if (voiceManager.isListening()) voiceManager.stop()
        voiceToolbarStrip?.visibility = View.GONE
        currentInputConnection?.finishComposingText()
        hasStreamingVoiceText = false
        clearAutoCorrectUndo()
        lastSpaceTapMs = 0L
        clearComposingBuffers()
        persistPersonalLearnerIfDirty()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd
        )
        val now = SystemClock.uptimeMillis()
        val hasLocalComposing = cangjieBuffer.isNotEmpty() || englishBuffer.isNotEmpty() || hasStreamingVoiceText
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = hasLocalComposing,
            oldSelStart = oldSelStart,
            oldSelEnd = oldSelEnd,
            newSelStart = newSelStart,
            newSelEnd = newSelEnd,
            candidatesStart = candidatesStart,
            candidatesEnd = candidatesEnd,
            msSinceLastComposingEdit = now - lastComposingEditMs,
            msSinceLastLocalEdit = now - lastLocalEditMs,
            expectedComposingDelta = lastComposingDelta
        )
        when (action) {
            SelectionSyncLogic.Action.RESET_COMPOSING -> {
                // User tapped or moved cursor away from composing span:
                // Finish the editor's composing span cleanly without moving the user's new cursor!
                markLocalEdit()
                currentInputConnection?.finishComposingText()
                hasStreamingVoiceText = false
                clearAutoCorrectUndo()
                lastSpaceTapMs = 0L
                clearComposingBuffers()
                resetSentenceContext()
                updateAutoCapitalization()
                if (currentMode == InputMode.ENGLISH) refreshKeyboardState()
            }
            SelectionSyncLogic.Action.RESET_CONTEXT_ONLY -> {
                resetSentenceContext()
                clearAutoCorrectUndo()
                lastSpaceTapMs = 0L
                if (candidateScroll?.visibility == View.VISIBLE && cangjieBuffer.isEmpty() && englishBuffer.isEmpty()) {
                    candidateScroll?.visibility = View.GONE
                    btnExpandCandidates?.visibility = View.GONE
                    if (candidateGridOverlay?.visibility == View.VISIBLE) showKeyboardArea()
                    if (!voiceManager.isListening()) quickActionsBar?.visibility = View.VISIBLE
                }
                updateAutoCapitalization()
                if (currentMode == InputMode.ENGLISH) refreshKeyboardState()
            }
            SelectionSyncLogic.Action.KEEP_COMPOSING,
            SelectionSyncLogic.Action.NO_OP -> Unit
        }
    }

    private fun markLocalEdit(composing: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        lastLocalEditMs = now
        if (composing) lastComposingEditMs = now
    }

    private fun resetSentenceContext() {
        prev2Token = null
        prev1Token = null
        lastCommittedChinese = ""
    }

    private fun clearAutoCorrectUndo() {
        pendingAutoCorrection = null
        lastAutoCorrectOriginal = null
        lastAutoCorrectReplaced = null
    }

    override fun onDestroy() {
        super.onDestroy()
        quickPunctPopup.dismiss()
        mainHandler.removeCallbacks(hideQuickPasteRunnable)
        mainHandler.removeCallbacks(translateRunnable)
        mainHandler.removeCallbacks(saveLearnerRunnable)
        persistPersonalLearnerIfDirty()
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
            PrefsManager.KEY_CLIPBOARD_AUTO_EXPIRE,
            PrefsManager.KEY_CLIPBOARD_ITEMS -> mainHandler.post { clipboardPanel?.refresh() }
            PrefsManager.KEY_ENTER_SENDS_MULTILINE -> mainHandler.post { updateEnterLabel(currentInputEditorInfo) }
            PrefsManager.KEY_PERSONAL_NGRAMS -> {
                if (isSavingLearner) return
                val raw = prefs.loadPersonalNgramsJson()
                if (raw.isNullOrBlank()) {
                    personalLearner.clear()
                    personalLearner.markClean()
                } else {
                    personalLearner.loadFromJson(raw)
                    personalLearner.markClean()
                }
            }
        }
    }

    // ---- Continuous Cangjie & Typing Logic ----

    private fun handleKeyText(text: String) {
        clearRevertState()
        clearAutoCorrectUndo()
        lastSpaceTapMs = 0L
        val ic = currentInputConnection ?: return

        when (currentMode) {
            InputMode.CANGJIE -> {
                val ch = text.lowercase()
                if (ch.length == 1 && (ch[0] in 'a'..'z' || ch[0] == '*')) {
                    // Continuous full-sentence Cangjie stream (up to 160 letters / ~45 chars!)
                    if (cangjieBuffer.length < 160) {
                        cangjieBuffer.append(ch)
                        updateCangjieCandidates()
                    } else {
                        vibrate(true)
                    }
                } else {
                    // Digits from top 1–0 row commit any pending Cangjie phrase first
                    commitTopCangjieIfPending()
                    commitToTargetOrTranslate(text)
                }
            }

            InputMode.ENGLISH -> {
                if (text.length == 1 && text[0].isLetter()) {
                    if (isTranslateOpen || isPasswordOrRestrictedField) {
                        commitToTargetOrTranslate(text)
                    } else {
                        englishBuffer.append(text)
                        markLocalEdit(composing = true)
                        ic.setComposingText(englishBuffer.toString(), 1)
                        val res = englishDict.suggestDetailed(englishBuffer.toString(), 6)
                        pendingAutoCorrection = res.autoCorrection
                        showStringCandidates(res.suggestions, isCangjie = false)
                    }
                    if (shiftState == 1) {
                        shiftState = 0
                        refreshKeyboardState()
                    }
                } else {
                    commitAllComposing()
                    commitToTargetOrTranslate(text)
                    if (!isTranslateOpen) updateAutoCapitalization()
                }
            }

            InputMode.NUMBER -> {
                commitAllComposing()
                commitToTargetOrTranslate(text)
            }
        }
    }

    private fun handleSpaceTap() {
        clearRevertState()
        val ic = currentInputConnection ?: return

        when (currentMode) {
            InputMode.CANGJIE -> {
                clearAutoCorrectUndo()
                lastSpaceTapMs = 0L
                if (cangjieBuffer.isNotEmpty()) {
                    val top = currentStreamCandidates.firstOrNull()
                    if (top != null) {
                        selectCangjieCandidate(top)
                    } else {
                        clearEditorComposing(ic)
                        clearComposingBuffers()
                        vibrate(true)
                    }
                } else {
                    commitToTargetOrTranslate(" ")
                }
            }

            InputMode.ENGLISH -> {
                if (englishBuffer.isNotEmpty()) {
                    val word = englishBuffer.toString()
                    val correction = if (prefs.englishAutoCorrect && !isTranslateOpen && !isPasswordOrRestrictedField) {
                        pendingAutoCorrection
                    } else null
                    englishBuffer.clear()
                    pendingAutoCorrection = null
                    if (isTranslateOpen) {
                        clearAutoCorrectUndo()
                        clearEditorComposing(ic)
                        commitToTargetOrTranslate("$word ")
                    } else if (correction != null && correction != word) {
                        markLocalEdit()
                        ic.beginBatchEdit()
                        ic.commitText("$correction ", 1)
                        ic.finishComposingText()
                        ic.endBatchEdit()
                        lastAutoCorrectOriginal = word
                        lastAutoCorrectReplaced = "$correction "
                        recordLearnedToken(correction)
                    } else {
                        clearAutoCorrectUndo()
                        markLocalEdit()
                        ic.beginBatchEdit()
                        ic.finishComposingText()
                        ic.commitText(" ", 1)
                        ic.endBatchEdit()
                        recordLearnedToken(word)
                    }
                    lastSpaceTapMs = SystemClock.uptimeMillis()
                    val nextPreds = if (prefs.personalLearningEnabled && !isPasswordOrRestrictedField && !isTranslateOpen) {
                        personalLearner.predict(prev2Token, prev1Token, maxResults = 6)
                    } else emptyList()
                    showStringCandidates(nextPreds, isCangjie = false)
                } else {
                    clearAutoCorrectUndo()
                    val now = SystemClock.uptimeMillis()
                    if (prefs.doubleSpacePeriod && !isTranslateOpen && !isPasswordOrRestrictedField &&
                        (now - lastSpaceTapMs) in 1L..450L
                    ) {
                        val before = ic.getTextBeforeCursor(3, 0)?.toString().orEmpty()
                        if (before.length >= 2 && before.endsWith(" ")) {
                            val prevChar = before[before.length - 2]
                            if (prevChar.isLetterOrDigit() && prevChar.code < 128) {
                                markLocalEdit()
                                ic.beginBatchEdit()
                                ic.deleteSurroundingText(1, 0)
                                ic.commitText(". ", 1)
                                ic.endBatchEdit()
                                lastSpaceTapMs = 0L
                                updateAutoCapitalization()
                                refreshKeyboardState()
                                return
                            }
                        }
                    }
                    lastSpaceTapMs = now
                    commitToTargetOrTranslate(" ")
                }
                if (!isTranslateOpen) updateAutoCapitalization()
            }

            InputMode.NUMBER -> {
                clearAutoCorrectUndo()
                lastSpaceTapMs = 0L
                commitToTargetOrTranslate(" ")
            }
        }
    }

    private fun handleBackspace() {
        val ic = currentInputConnection ?: return
        lastSpaceTapMs = 0L

        // Instant 1-tap Backspace undo right after an English auto-correction
        if (englishBuffer.isEmpty() && cangjieBuffer.isEmpty() && !isTranslateOpen &&
            lastAutoCorrectOriginal != null && lastAutoCorrectReplaced != null
        ) {
            val orig = lastAutoCorrectOriginal!!
            val repl = lastAutoCorrectReplaced!!
            val before = ic.getTextBeforeCursor(repl.length, 0)?.toString().orEmpty()
            clearAutoCorrectUndo()
            if (before == repl) {
                markLocalEdit()
                ic.beginBatchEdit()
                ic.deleteSurroundingText(repl.length, 0)
                ic.commitText("$orig ", 1)
                ic.endBatchEdit()
                vibrate(false)
                return
            }
        }

        when {
            currentMode == InputMode.CANGJIE && cangjieBuffer.isNotEmpty() -> {
                cangjieBuffer.deleteCharAt(cangjieBuffer.length - 1)
                if (cangjieBuffer.isEmpty()) {
                    clearEditorComposing(ic)
                    showAssociationsIfAvailable()
                } else {
                    updateCangjieCandidates()
                }
            }
            currentMode == InputMode.ENGLISH && englishBuffer.isNotEmpty() -> {
                englishBuffer.deleteCharAt(englishBuffer.length - 1)
                if (englishBuffer.isEmpty()) {
                    pendingAutoCorrection = null
                    clearEditorComposing(ic)
                    showStringCandidates(emptyList(), isCangjie = false)
                    updateAutoCapitalization()
                    refreshKeyboardState()
                } else {
                    markLocalEdit(composing = true)
                    ic.setComposingText(englishBuffer.toString(), 1)
                    val res = englishDict.suggestDetailed(englishBuffer.toString(), 6)
                    pendingAutoCorrection = res.autoCorrection
                    showStringCandidates(res.suggestions, isCangjie = false)
                }
            }
            isTranslateOpen && translateInputBuffer.isNotEmpty() -> {
                translateInputBuffer.deleteCharAt(translateInputBuffer.length - 1)
                tvTranslateInput?.text = translateInputBuffer.toString()
                if (translateInputBuffer.isEmpty()) {
                    lastTranslatedOutput = ""
                    tvTranslateOutput?.text = ""
                    mainHandler.removeCallbacks(translateRunnable)
                } else {
                    scheduleLiveTranslation(immediate = false)
                }
            }
            else -> {
                markLocalEdit()
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                } else {
                    ic.deleteSurroundingText(1, 0)
                }
                prev1Token = null
                prev2Token = null
                if (currentMode == InputMode.ENGLISH) {
                    updateAutoCapitalization()
                    refreshKeyboardState()
                }
                if (lastCommittedChinese.isNotEmpty()) {
                    lastCommittedChinese = lastCommittedChinese.dropLast(1)
                    if (currentMode == InputMode.CANGJIE && candidateScroll?.visibility == View.VISIBLE) {
                        if (lastCommittedChinese.isEmpty()) {
                            showStringCandidates(emptyList(), isCangjie = true)
                        } else {
                            showAssociationsIfAvailable()
                        }
                    }
                }
            }
        }
    }

    private fun handleBackspaceSlideWordDelete() {
        val ic = currentInputConnection ?: return
        clearAutoCorrectUndo()
        lastSpaceTapMs = 0L

        if (cangjieBuffer.isNotEmpty() || englishBuffer.isNotEmpty()) {
            clearEditorComposing(ic)
            clearComposingBuffers()
            if (currentMode == InputMode.ENGLISH) {
                updateAutoCapitalization()
                refreshKeyboardState()
            }
            return
        }

        if (isTranslateOpen && translateInputBuffer.isNotEmpty()) {
            val s = translateInputBuffer.toString().trimEnd()
            val lastSpace = s.lastIndexOf(' ')
            val newText = if (lastSpace >= 0) s.substring(0, lastSpace + 1) else ""
            translateInputBuffer.clear()
            translateInputBuffer.append(newText)
            tvTranslateInput?.text = newText
            if (newText.isEmpty()) {
                lastTranslatedOutput = ""
                tvTranslateOutput?.text = ""
                mainHandler.removeCallbacks(translateRunnable)
            } else {
                scheduleLiveTranslation(immediate = false)
            }
            return
        }

        markLocalEdit()
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            resetSentenceContext()
            return
        }

        val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
        if (before.isEmpty()) return

        var i = before.length
        while (i > 0 && before[i - 1] == ' ') i--

        if (i > 0) {
            val c = before[i - 1]
            when {
                (c.isLetterOrDigit() && c.code < 128) || c == '\'' -> {
                    while (i > 0 && ((before[i - 1].isLetterOrDigit() && before[i - 1].code < 128) || before[i - 1] == '\'')) {
                        i--
                    }
                }
                c.code in 0x4E00..0x9FFF || c.code in 0x3400..0x4DBF -> {
                    var cjkRemoved = 0
                    while (i > 0 && cjkRemoved < 2 &&
                        (before[i - 1].code in 0x4E00..0x9FFF || before[i - 1].code in 0x3400..0x4DBF)
                    ) {
                        i--
                        cjkRemoved++
                    }
                }
                Character.isLowSurrogate(c) && i >= 2 -> {
                    i -= 2
                }
                else -> {
                    i--
                }
            }
        }

        val deleteCount = (before.length - i).coerceAtLeast(1)
        ic.deleteSurroundingText(deleteCount, 0)
        resetSentenceContext()
        if (currentMode == InputMode.ENGLISH) {
            updateAutoCapitalization()
            refreshKeyboardState()
        }
    }

    private fun handleEnterKey() {
        val ic = currentInputConnection ?: return
        clearAutoCorrectUndo()
        lastSpaceTapMs = 0L
        if (cangjieBuffer.isNotEmpty()) {
            val top = currentStreamCandidates.firstOrNull()
            if (top != null) {
                selectCangjieCandidate(top)
                return
            } else {
                val raw = cangjieBuffer.toString()
                clearEditorComposing(ic)
                commitToTargetOrTranslate(raw)
                clearComposingBuffers()
                return
            }
        }
        if (isTranslateOpen && translateInputBuffer.isNotEmpty()) {
            insertTranslatedText()
            return
        }
        commitAllComposing()

        val info = currentInputEditorInfo
        val imeOpts = info?.imeOptions ?: 0
        val inputType = info?.inputType ?: 0
        val action = imeOpts and EditorInfo.IME_MASK_ACTION
        val isMultiLine = (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        val decision = EnterKeyLogic.resolve(
            imeOptions = imeOpts,
            inputType = inputType,
            actionId = info?.actionId ?: 0,
            actionLabel = info?.actionLabel,
            preferSendInMultiline = prefs.enterSendsInMultiline
        )
        markLocalEdit()
        val actionToPerform = decision.actionIdToPerform
        val handled = if (actionToPerform != null) {
            ic.performEditorAction(actionToPerform)
        } else if (decision.kind == EnterKeyLogic.Kind.NEWLINE &&
            (isMultiLine || action == EditorInfo.IME_ACTION_SEND)
        ) {
            // Insert literal newline so messaging apps / web chat boxes never hijack KEYCODE_ENTER to send
            ic.commitText("\n", 1)
            true
        } else {
            false
        }
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        resetSentenceContext()
        if (currentMode == InputMode.ENGLISH) {
            updateAutoCapitalization()
            refreshKeyboardState()
        }
    }

    private fun updateCangjieCandidates() {
        val stream = cangjieBuffer.toString()
        val candidates = cangjieDict.lookupStream(stream, maxResults = 36)
        currentStreamCandidates = candidates

        // Show top segmented Chinese preview inline inside target app (true Gboard experience!)
        val composingPreview = candidates.firstOrNull()?.text ?: CangjieDictionary.codeToRadicals(stream)
        val newLen = composingPreview.length
        lastComposingDelta = newLen - lastComposingLen
        lastComposingLen = newLen
        markLocalEdit(composing = true)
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
        markLocalEdit()
        if (isTranslateOpen) {
            clearEditorComposing(ic)
            commitToTargetOrTranslate(candidate.text)
        } else {
            ic.beginBatchEdit()
            ic.commitText(candidate.text, 1)
            ic.finishComposingText()
            ic.endBatchEdit()
        }
        cangjieDict.recordSelection(candidate.text)
        recordLearnedToken(candidate.text)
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
        val ic = currentInputConnection
        val top = currentStreamCandidates.firstOrNull()
        if (top != null) {
            markLocalEdit()
            if (isTranslateOpen) {
                clearEditorComposing(ic)
                commitToTargetOrTranslate(top.text)
            } else {
                ic?.beginBatchEdit()
                ic?.commitText(top.text, 1)
                ic?.finishComposingText()
                ic?.endBatchEdit()
            }
            cangjieDict.recordSelection(top.text)
            recordLearnedToken(top.text)
            lastCommittedChinese = (lastCommittedChinese + top.text).takeLast(4)
        } else {
            clearEditorComposing(ic)
        }
        cangjieBuffer.clear()
        currentStreamCandidates = emptyList()
        composingBadge?.visibility = View.GONE
    }

    private fun showAssociationsIfAvailable() {
        composingBadge?.visibility = View.GONE
        val learned = if (prefs.personalLearningEnabled && !isPasswordOrRestrictedField && !isTranslateOpen) {
            personalLearner.predict(prev2Token, prev1Token, maxResults = 8)
        } else emptyList()
        val staticAssoc = cangjieDict.getAssociations(lastCommittedChinese, maxResults = 14)
        val merged = (learned + staticAssoc).distinct().take(14)
        currentStreamCandidates = merged.map { CangjieCandidate(it, 0, false) }
        showStringCandidates(merged, isCangjie = true, keepBadge = false)
    }

    private fun recordLearnedToken(token: String) {
        if (!prefs.personalLearningEnabled || isPasswordOrRestrictedField || isTranslateOpen) return
        val clean = token.trim()
        if (clean.isEmpty()) return
        if (prev1Token != null) {
            personalLearner.recordTransition(prev2Token, prev1Token, clean)
            scheduleLearnerPersist()
        }
        prev2Token = prev1Token
        prev1Token = clean
    }

    private fun scheduleLearnerPersist() {
        mainHandler.removeCallbacks(saveLearnerRunnable)
        mainHandler.postDelayed(saveLearnerRunnable, 2000L)
    }

    private fun persistPersonalLearnerIfDirty() {
        if (!personalLearner.isDirty) return
        val json = personalLearner.serialize()
        personalLearner.markClean()
        isSavingLearner = true
        try {
            prefs.savePersonalNgramsJson(json)
        } finally {
            isSavingLearner = false
        }
    }

    private fun showCangjieStreamCandidates(items: List<CangjieCandidate>) {
        val container = candidateContainer ?: return
        container.removeAllViews()
        currentGridIsCangjieStream = true
        if (items.isEmpty()) {
            candidateScroll?.visibility = View.GONE
            btnExpandCandidates?.visibility = View.GONE
            if (candidateGridOverlay?.visibility == View.VISIBLE) showKeyboardArea()
            if (!isVoiceBarActive()) quickActionsBar?.visibility = View.VISIBLE
            return
        }
        quickActionsBar?.visibility = View.GONE
        candidateScroll?.visibility = View.VISIBLE
        candidateScroll?.scrollTo(0, 0)
        btnExpandCandidates?.visibility = if (items.size > 4) View.VISIBLE else View.GONE
        if (candidateGridOverlay?.visibility == View.VISIBLE) {
            candidateGridOverlay?.submitCandidates(items.map { it.text })
        }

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
                    if (candidateGridOverlay?.visibility == View.VISIBLE) showKeyboardArea()
                    selectCangjieCandidate(cand)
                }
            }
            container.addView(tv)
        }
    }

    private fun showStringCandidates(items: List<String>, isCangjie: Boolean, keepBadge: Boolean = false) {
        val container = candidateContainer ?: return
        container.removeAllViews()
        currentGridIsCangjieStream = false
        currentStringCandidates = items
        currentStringCandidatesIsCangjie = isCangjie
        if (!keepBadge) composingBadge?.visibility = View.GONE

        if (items.isEmpty() && !keepBadge) {
            candidateScroll?.visibility = View.GONE
            btnExpandCandidates?.visibility = View.GONE
            if (candidateGridOverlay?.visibility == View.VISIBLE) showKeyboardArea()
            if (!isVoiceBarActive()) quickActionsBar?.visibility = View.VISIBLE
            return
        }

        quickActionsBar?.visibility = View.GONE
        candidateScroll?.visibility = View.VISIBLE
        candidateScroll?.scrollTo(0, 0)
        btnExpandCandidates?.visibility = if (items.size > 4) View.VISIBLE else View.GONE
        if (candidateGridOverlay?.visibility == View.VISIBLE) {
            candidateGridOverlay?.submitCandidates(items)
        }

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
                    if (candidateGridOverlay?.visibility == View.VISIBLE) showKeyboardArea()
                    commitStringCandidate(word, isCangjie)
                }
            }
            container.addView(tv)
        }
    }

    private fun commitStringCandidate(word: String, isCangjie: Boolean) {
        clearAutoCorrectUndo()
        if (isCangjie) {
            commitToTargetOrTranslate(word)
            cangjieDict.recordSelection(word)
            recordLearnedToken(word)
            lastCommittedChinese = (lastCommittedChinese + word).takeLast(4)
            showAssociationsIfAvailable()
        } else {
            val ic = currentInputConnection
            if (isTranslateOpen) {
                clearEditorComposing(ic)
                commitToTargetOrTranslate("$word ")
            } else {
                markLocalEdit()
                ic?.beginBatchEdit()
                ic?.commitText("$word ", 1)
                ic?.finishComposingText()
                ic?.endBatchEdit()
            }
            recordLearnedToken(word)
            englishBuffer.clear()
            pendingAutoCorrection = null
            lastSpaceTapMs = SystemClock.uptimeMillis()
            val nextPreds = if (prefs.personalLearningEnabled && !isPasswordOrRestrictedField && !isTranslateOpen) {
                personalLearner.predict(prev2Token, prev1Token, maxResults = 6)
            } else emptyList()
            showStringCandidates(nextPreds, isCangjie = false)
            if (!isTranslateOpen) {
                updateAutoCapitalization()
                refreshKeyboardState()
            }
        }
    }

    private fun toggleCandidateGrid() {
        if (candidateGridOverlay?.visibility == View.VISIBLE) {
            showKeyboardArea()
        } else {
            val labels = if (currentGridIsCangjieStream) {
                currentStreamCandidates.map { it.text }
            } else {
                currentStringCandidates
            }
            if (labels.isEmpty()) return
            hideAllPanels()
            candidateGridOverlay?.applyPalette(activePalette())
            candidateGridOverlay?.submitCandidates(labels)
            candidateGridOverlay?.visibility = View.VISIBLE
            btnExpandCandidates?.text = "⌃"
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

    private fun clearEditorComposing(ic: android.view.inputmethod.InputConnection?) {
        ic ?: return
        lastComposingLen = 0
        lastComposingDelta = null
        markLocalEdit()
        ic.beginBatchEdit()
        ic.commitText("", 1)
        ic.finishComposingText()
        ic.endBatchEdit()
    }

    private fun commitAllComposing() {
        val ic = currentInputConnection
        pendingAutoCorrection = null
        lastComposingLen = 0
        lastComposingDelta = null
        if (englishBuffer.isNotEmpty()) {
            val word = englishBuffer.toString()
            markLocalEdit()
            ic?.finishComposingText()
            recordLearnedToken(word)
            englishBuffer.clear()
        } else if (hasStreamingVoiceText) {
            markLocalEdit()
            ic?.finishComposingText()
            hasStreamingVoiceText = false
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
        pendingAutoCorrection = null
        lastComposingLen = 0
        lastComposingDelta = null
        currentStreamCandidates = emptyList()
        currentStringCandidates = emptyList()
        composingBadge?.visibility = View.GONE
        candidateScroll?.visibility = View.GONE
        btnExpandCandidates?.visibility = View.GONE
        if (candidateGridOverlay?.visibility == View.VISIBLE) showKeyboardArea()
        if (!isVoiceBarActive()) quickActionsBar?.visibility = View.VISIBLE
    }

    private fun moveCursor(step: Int) {
        val ic = currentInputConnection ?: return
        // Finish any active English/Cangjie composing BEFORE moving cursor so next input never teleports back!
        if (cangjieBuffer.isNotEmpty() || englishBuffer.isNotEmpty() || hasStreamingVoiceText) {
            commitAllComposing()
        }
        resetSentenceContext()
        clearAutoCorrectUndo()
        lastSpaceTapMs = 0L
        markLocalEdit()
        val keyCode = if (step > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(kotlin.math.abs(step)) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
        if (currentMode == InputMode.ENGLISH) {
            updateAutoCapitalization()
            refreshKeyboardState()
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

    private fun isVoiceBarActive(): Boolean =
        voiceManager.isListening() || voiceToolbarStrip?.visibility == View.VISIBLE

    private fun voiceListeningLabel(languageTag: String): String = when (languageTag) {
        VoiceDictationManager.LANG_ENGLISH -> "Speak now…"
        VoiceDictationManager.LANG_MANDARIN -> "請說話…"
        else -> "請說話…"
    }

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
            btnExpandCandidates?.visibility = View.GONE
            composingBadge?.visibility = View.GONE
            voiceToolbarStrip?.visibility = View.VISIBLE
            btnVoiceInlineLang?.text = VoiceDictationManager.shortBadge(currentVoiceLang)
            btnVoiceInlineRevert?.visibility = if (lastVoiceRaw != null) View.VISIBLE else View.GONE
            tvVoiceInlineStatus?.apply {
                setTextColor(activePalette().keyText)
                text = voiceListeningLabel(currentVoiceLang)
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
            markLocalEdit()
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
            btnExpandCandidates?.visibility = View.GONE
            composingBadge?.visibility = View.GONE
            voiceToolbarStrip?.visibility = View.VISIBLE
            tvVoiceInlineStatus?.apply {
                setTextColor(p.keyText)
                text = voiceListeningLabel(languageTag)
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
            clearEditorComposing(ic)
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

        val isEnglishVoice = currentVoiceLang == VoiceDictationManager.LANG_ENGLISH
        val punctuatedText = if (prefs.voiceAutoPunctuation && res.commands.isEmpty() && res.convertedText.isNotEmpty()) {
            CantoneseAutoPunctuator.apply(res.convertedText, isEnglishMode = isEnglishVoice)
        } else {
            res.convertedText
        }

        val before = ic.getTextBeforeCursor(6, 0)?.toString().orEmpty()
        val formatted = if (punctuatedText.isNotEmpty()) {
            VoiceTextFormatter.formatForInsertion(
                textBeforeCursor = before,
                dictatedText = punctuatedText,
                isEnglishMode = isEnglishVoice
            )
        } else ""

        if (formatted.isNotEmpty()) {
            commitToTargetOrTranslate(formatted)
            if (!isTranslateOpen) {
                lastDictatedSegmentLen += formatted.length
            }
            // Keep toolbar strictly clean like Gboard (never echo dictated words in toolbar)
            tvVoiceInlineStatus?.apply {
                setTextColor(activePalette().keyText)
                text = voiceListeningLabel(currentVoiceLang)
            }
        }

        val wasModified = (res.wasConverted && res.convertedText != res.rawText) || punctuatedText != res.rawText
        if (wasModified) {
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
        textEditPanel?.visibility = View.GONE
        candidateGridOverlay?.visibility = View.GONE
        btnExpandCandidates?.text = "⌄"
    }

    private fun showKeyboardArea() {
        hideAllPanels()
        keyboardContainer?.visibility = View.VISIBLE
    }

    private fun commitToTargetOrTranslate(text: String) {
        if (isTranslateOpen) {
            translateInputBuffer.append(text)
            tvTranslateInput?.text = translateInputBuffer.toString()
            scheduleLiveTranslation(immediate = false)
        } else {
            markLocalEdit()
            currentInputConnection?.commitText(text, 1)
        }
    }

    private fun toggleTranslatePanel() {
        commitAllComposing()
        if (isTranslateOpen) {
            closeTranslatePanel()
        } else {
            showKeyboardArea()
            isTranslateOpen = true
            translatePanel?.visibility = View.VISIBLE
            refreshTranslateLabels()
            // Auto-populate any selected text from the target app, just like Gboard!
            val selected = currentInputConnection?.getSelectedText(0)?.toString().orEmpty().trim()
            if (selected.isNotEmpty()) {
                translateInputBuffer.clear()
                translateInputBuffer.append(selected)
                tvTranslateInput?.text = selected
                scheduleLiveTranslation(immediate = true)
            } else {
                tvTranslateInput?.text = translateInputBuffer.toString()
                if (translateInputBuffer.isNotEmpty()) {
                    scheduleLiveTranslation(immediate = true)
                } else {
                    tvTranslateOutput?.text = ""
                }
            }
        }
    }

    private fun closeTranslatePanel() {
        isTranslateOpen = false
        mainHandler.removeCallbacks(translateRunnable)
        translatePanel?.visibility = View.GONE
    }

    private fun insertTranslatedText() {
        val output = lastTranslatedOutput.ifBlank { translateInputBuffer.toString() }.trim()
        if (output.isNotEmpty()) {
            currentInputConnection?.commitText(output, 1)
        }
        translateInputBuffer.clear()
        lastTranslatedOutput = ""
        tvTranslateInput?.text = ""
        tvTranslateOutput?.text = ""
        mainHandler.removeCallbacks(translateRunnable)
    }

    private fun showTranslateLangMenu(anchor: View, isSource: Boolean) {
        val menu = PopupMenu(this, anchor)
        val langs = if (isSource) {
            TranslationClient.SUPPORTED_SOURCE_LANGS
        } else {
            TranslationClient.SUPPORTED_TARGET_LANGS
        }
        langs.forEachIndexed { idx, lang ->
            menu.menu.add(0, idx, idx, lang.displayName)
        }
        menu.setOnMenuItemClickListener { item ->
            val picked = langs[item.itemId]
            if (isSource) {
                prefs.translateSourceLang = picked.code
            } else {
                prefs.translateTargetLang = picked.code
            }
            refreshTranslateLabels()
            scheduleLiveTranslation(immediate = true)
            true
        }
        menu.show()
    }

    private fun refreshTranslateLabels() {
        val src = TranslationClient.findSourceLang(prefs.translateSourceLang)
        val tgt = TranslationClient.findTargetLang(prefs.translateTargetLang)
        btnTranslateSrc?.text = "${src.shortLabel} ▾"
        btnTranslateTgt?.text = "${tgt.shortLabel} ▾"
    }

    private fun scheduleLiveTranslation(immediate: Boolean) {
        mainHandler.removeCallbacks(translateRunnable)
        if (translateInputBuffer.toString().trim().isEmpty()) {
            lastTranslatedOutput = ""
            tvTranslateOutput?.text = ""
            return
        }
        if (immediate) {
            runLiveTranslation()
        } else {
            mainHandler.postDelayed(translateRunnable, 380L)
        }
    }

    private fun runLiveTranslation() {
        val sourceText = translateInputBuffer.toString().trim()
        if (sourceText.isEmpty()) return
        val seq = ++translateRequestSeq
        tvTranslateOutput?.text = "翻譯中…"
        TranslationClient.translateAsync(
            text = sourceText,
            sourceLang = prefs.translateSourceLang,
            targetLang = prefs.translateTargetLang
        ) { result, error ->
            if (seq != translateRequestSeq || !isTranslateOpen) return@translateAsync
            if (result != null) {
                lastTranslatedOutput = result
                tvTranslateOutput?.text = result
            } else {
                lastTranslatedOutput = ""
                tvTranslateOutput?.text = error ?: "翻譯失敗"
            }
        }
    }

    private fun toggleEmojiPanel() {
        commitAllComposing()
        if (voiceManager.isListening()) voiceManager.stop()
        if (isTranslateOpen) closeTranslatePanel()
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
        if (isTranslateOpen) closeTranslatePanel()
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
        if (isTranslateOpen) closeTranslatePanel()
        if (resizePanel?.visibility == View.VISIBLE) {
            resizePanel?.visibility = View.GONE
        } else {
            // Keep the REAL keyboard visible underneath so user drags the Gboard-style frame live!
            hideAllPanels()
            keyboardContainer?.visibility = View.VISIBLE
            resizePanel?.applyPalette(activePalette())
            resizePanel?.syncFromPrefs()
            resizePanel?.visibility = View.VISIBLE
        }
    }

    private fun toggleTextEditPanel() {
        commitAllComposing()
        if (voiceManager.isListening()) voiceManager.stop()
        if (isTranslateOpen) closeTranslatePanel()
        if (textEditPanel?.visibility == View.VISIBLE) {
            showKeyboardArea()
        } else {
            hideAllPanels()
            textEditPanel?.resetSelectMode()
            textEditPanel?.applyPalette(activePalette())
            textEditPanel?.visibility = View.VISIBLE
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

    private fun isEnglishSymbolContext(): Boolean =
        currentMode == InputMode.ENGLISH ||
            (currentMode == InputMode.NUMBER && modeBeforeNumber == InputMode.ENGLISH)

    private fun refreshKeyboardState(animateSpacebar: Boolean = false) {
        val layout = KeycapLayout.fromId(prefs.keycapLayoutId)
        val engSymbols = isEnglishSymbolContext()
        keyboardCanvas?.setCangjieDisplayOptions(layout, prefs.showNumberRow)
        keyboardCanvas?.setState(
            mode = currentMode,
            showSymbolSubpage = showSymbolSubpage,
            shiftState = shiftState,
            symbolContextIsEnglish = engSymbols,
            isNumericField = isNumericField
        )

        // Update bottom row labels matching exact reference screenshots
        btnMode123?.text = if (currentMode == InputMode.NUMBER) {
            if (modeBeforeNumber == InputMode.ENGLISH) "ABC" else "倉頡"
        } else {
            "?123"
        }
        tvEmojiCommaChar?.text = ","
        btnPeriodKey?.text = if (engSymbols) "." else "。"

        val badgeOverride = if (currentMode == InputMode.NUMBER) {
            if (engSymbols) "English" else getString(R.string.mode_symbol)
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
        val fullItems = prefs.getToolbarItems().toMutableList()
        val visibleItems = fullItems.filter { it.visible }
        val padPx = if (visibleItems.size >= 8) (7 * d).toInt() else (8 * d).toInt()
        val btnSize = if (visibleItems.size >= 8) (34 * d).toInt() else (36 * d).toInt()
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        // Shared drag state across all toolbar slots (NO removeViewAt/addView during drag!)
        val visualOrder = visibleItems.map { it.id }.toMutableList()
        val slotById = mutableMapOf<String, FrameLayout>()
        val originalIndexById = mutableMapOf<String, Int>()
        val baseLeftById = mutableMapOf<String, Float>()
        var isAnyDragging = false

        for ((origIdx, item) in visibleItems.withIndex()) {
            val iconRes = when (item.id) {
                ToolbarConfigLogic.ID_MENU -> R.drawable.ic_settings
                ToolbarConfigLogic.ID_RESIZE -> R.drawable.ic_resize
                ToolbarConfigLogic.ID_TEXT_EDIT -> R.drawable.ic_text_edit
                ToolbarConfigLogic.ID_MIC -> R.drawable.ic_mic
                ToolbarConfigLogic.ID_TRANSLATE -> R.drawable.ic_translate
                ToolbarConfigLogic.ID_CLIPBOARD -> R.drawable.ic_clipboard
                ToolbarConfigLogic.ID_EMOJI -> R.drawable.ic_emoji
                ToolbarConfigLogic.ID_GIF -> R.drawable.ic_gif
                ToolbarConfigLogic.ID_UNDO -> R.drawable.ic_undo
                else -> continue
            }

            originalIndexById[item.id] = origIdx

            val slot = FrameLayout(this).apply {
                tag = item.id
                clipChildren = false
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
            slotById[item.id] = slot

            val isUndo = item.id == ToolbarConfigLogic.ID_UNDO
            val btn = ImageButton(this).apply {
                setImageResource(iconRes)
                setColorFilter(p.iconTint)
                setPadding(padPx, padPx, padPx, padPx)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                contentDescription = item.label
                if (isUndo) {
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
                        ToolbarConfigLogic.ID_TEXT_EDIT -> toggleTextEditPanel()
                        ToolbarConfigLogic.ID_MIC -> toggleVoiceDictation()
                        ToolbarConfigLogic.ID_TRANSLATE -> toggleTranslatePanel()
                        ToolbarConfigLogic.ID_CLIPBOARD -> toggleClipboardPanel()
                        ToolbarConfigLogic.ID_EMOJI -> toggleEmojiPanel()
                        ToolbarConfigLogic.ID_GIF -> switchToGboardForStickers()
                        ToolbarConfigLogic.ID_UNDO -> handleToolbarUndoTap()
                    }
                }
            }

            // Smooth Gboard-style long-press + drag reorder using ONLY translationX
            // (never detaches views mid-gesture so Android never fires spurious ACTION_CANCEL!)
            var downRawX = 0f
            var downRawY = 0f
            var isDragging = false
            var movedBeyondSlop = false
            var startOrderChanged = false
            var slotWidthPx = 1f
            var startSlotLeft = 0f

            val longPressRunnable = Runnable {
                if (isAnyDragging || visualOrder.size <= 1) return@Runnable
                isDragging = true
                isAnyDragging = true
                startOrderChanged = false
                vibrate(true)

                // Capture exact layout geometry at drag start
                slotWidthPx = slot.width.coerceAtLeast(1).toFloat()
                startSlotLeft = slot.left.toFloat()
                baseLeftById.clear()
                visualOrder.forEach { id ->
                    slotById[id]?.let { s -> baseLeftById[id] = s.left.toFloat() }
                }

                slot.translationZ = 12f * d
                slot.bringToFront()
                btn.animate().scaleX(1.24f).scaleY(1.24f).alpha(0.95f).setDuration(90).start()
                btn.elevation = 8f * d
                btn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(p.pillBg)
                }
                container.requestDisallowInterceptTouchEvent(true)
            }

            btn.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        isDragging = false
                        movedBeyondSlop = false
                        mainHandler.postDelayed(longPressRunnable, 320L)
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!isDragging) {
                            val dx = event.rawX - downRawX
                            val dy = event.rawY - downRawY
                            if (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop) {
                                movedBeyondSlop = true
                                mainHandler.removeCallbacks(longPressRunnable)
                            }
                            true
                        } else {
                            val rawDx = event.rawX - downRawX
                            val minLeft = 0f
                            val maxLeft = (container.width - slotWidthPx).coerceAtLeast(0f)
                            val clampedLeft = (startSlotLeft + rawDx).coerceIn(minLeft, maxLeft)
                            slot.translationX = clampedLeft - startSlotLeft

                            val centerX = clampedLeft + slotWidthPx / 2f
                            val targetIdx = (centerX / slotWidthPx).toInt()
                                .coerceIn(0, visualOrder.lastIndex)
                            val curIdx = visualOrder.indexOf(item.id)

                            if (curIdx >= 0 && targetIdx != curIdx) {
                                visualOrder.removeAt(curIdx)
                                visualOrder.add(targetIdx, item.id)
                                startOrderChanged = true
                                vibrate(false)

                                // Smoothly slide every other slot to its new home
                                visualOrder.forEachIndexed { posIdx, id ->
                                    if (id != item.id) {
                                        val otherSlot = slotById[id] ?: return@forEachIndexed
                                        val origLeft = baseLeftById[id] ?: otherSlot.left.toFloat()
                                        val targetLeft = posIdx * slotWidthPx
                                        otherSlot.animate()
                                            .translationX(targetLeft - origLeft)
                                            .setDuration(120)
                                            .start()
                                    }
                                }
                            }
                            true
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(longPressRunnable)
                        if (isDragging) {
                            isDragging = false
                            isAnyDragging = false
                            container.requestDisallowInterceptTouchEvent(false)
                            if (startOrderChanged) {
                                val hiddenItems = fullItems.filter { !it.visible }
                                val reorderedVisible = visualOrder.mapNotNull { id ->
                                    fullItems.firstOrNull { it.id == id }
                                }
                                prefs.saveToolbarItems(reorderedVisible + hiddenItems)
                            } else {
                                slot.animate().translationX(0f).setDuration(120).start()
                                slot.translationZ = 0f
                                btn.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(120).start()
                                mainHandler.postDelayed({ rebuildToolbarIcons() }, 130L)
                            }
                        } else if (event.actionMasked == MotionEvent.ACTION_UP && !movedBeyondSlop) {
                            v.performClick()
                        }
                        true
                    }
                    else -> false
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
        emojiPanel?.applyPalette(p)
        clipboardPanel?.setBackgroundColor(p.bg)
        // ResizePanelView stays transparent so live keyboard keys shine cleanly underneath!
        resizePanel?.applyPalette(p)
        textEditPanel?.applyPalette(p)
        candidateGridOverlay?.applyPalette(p)
        btnExpandCandidates?.setTextColor(p.iconTint)

        // Theme Gboard inline Translate bar
        translatePanel?.setBackgroundColor(p.toolbarBg)
        applyColorRoundedBg(btnTranslateSrc, p.chipBg, 14f)
        btnTranslateSrc?.setTextColor(p.chipText)
        applyColorRoundedBg(btnTranslateTgt, p.pillBg, 14f)
        btnTranslateTgt?.setTextColor(p.pillText)
        btnTranslateSwap?.setColorFilter(p.iconTint)
        applyColorRoundedBg(btnTranslatePaste, p.chipBg, 13f)
        btnTranslatePaste?.setTextColor(p.chipText)
        btnTranslateClose?.setColorFilter(p.iconTint)
        tvTranslateInput?.setTextColor(p.keyText)
        tvTranslateInput?.setHintTextColor(p.subText)
        tvTranslateOutput?.setTextColor(p.pillText)
        applyColorRoundedBg(btnTranslateInsert, p.accentBg, 17f)
        btnTranslateInsert?.setTextColor(p.accentText)

        keyboardCanvas?.applyPalette(p)
        swipeSpaceBar?.applyPalette(p)

        // Bottom row exact screenshot styling
        applyColorRoundedBg(btnMode123, p.specialBg, 22f)
        btnMode123?.setTextColor(p.keyText)

        applyColorRoundedBg(btnEmojiComma, p.specialBg, 9f)
        ivEmojiCommaIcon?.setColorFilter(p.keyText)
        tvEmojiCommaChar?.setTextColor(p.keyText)

        applyColorRoundedBg(btnGlobeKey, p.keyBg, 9f)
        ivGlobeIcon?.setColorFilter(p.keyText)

        applyColorRoundedBg(btnPeriodKey, p.specialBg, 9f)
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
        val bottomRowH = (52f * hScale.coerceIn(0.85f, 1.15f) * d).toInt()
        val overlayH = (canvasH + bottomRowH).coerceAtLeast((220f * d).toInt())

        keyboardCanvas?.setFontScale(prefs.keyFontScalePercent / 100f)
        keyboardCanvas?.layoutParams = keyboardCanvas?.layoutParams?.apply { height = canvasH }
        keyboardRoot?.findViewById<View>(R.id.bottomRow)?.apply {
            layoutParams = layoutParams?.apply { height = bottomRowH }
        }
        val bottomKeyH = (bottomRowH - (6 * d).toInt()).coerceAtLeast((36 * d).toInt())
        listOf(btnMode123, btnEmojiComma, btnGlobeKey, btnPeriodKey, btnEnterContainer).forEach { v ->
            v?.layoutParams = v?.layoutParams?.apply { height = bottomKeyH }
        }
        voiceOverlay?.layoutParams = voiceOverlay?.layoutParams?.apply { height = overlayH }
        emojiPanel?.layoutParams = emojiPanel?.layoutParams?.apply { height = overlayH }
        clipboardPanel?.layoutParams = clipboardPanel?.layoutParams?.apply { height = overlayH }
        textEditPanel?.layoutParams = textEditPanel?.layoutParams?.apply { height = overlayH }
        candidateGridOverlay?.layoutParams = candidateGridOverlay?.layoutParams?.apply { height = overlayH }
        // Keep resizePanel MATCH_PARENT so the frame hugs the exact live keyboard bounds!
        resizePanel?.requestLayout()
        resizePanel?.invalidate()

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
        val decision = EnterKeyLogic.resolve(
            imeOptions = info?.imeOptions ?: 0,
            inputType = info?.inputType ?: 0,
            actionId = info?.actionId ?: 0,
            actionLabel = info?.actionLabel,
            preferSendInMultiline = prefs.enterSendsInMultiline
        )
        val textLabel = decision.label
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
