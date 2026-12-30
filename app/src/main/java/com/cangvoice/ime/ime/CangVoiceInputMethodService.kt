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
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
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

/**
 * 倉語輸入 (CangVoice IME) v1.4.0 — Gboard Material You Redesign
 * - Spacebar short-swipe left/right cycles: 倉頡 <-> 英文 <-> 數字
 * - Spacebar long-press 500ms + drag moves cursor smoothly
 * - User-reorderable top toolbar shortcuts + pinned Gboard-style Mic button
 * - Dedicated Mic button runs continuous Google SpeechRecognizer with real-time
 *   Cantonese/English spoken punctuation conversion and one-tap revert
 * - Gboard-style auto-sync Clipboard panel + one-tap quick-paste suggestion chip
 * - Live adjustable keyboard height, key font size, width (L/C/R), and bottom lift
 * - Built-in native Google Noto Color Emoji panel + one-tap Gboard Stickers/GIF shortcut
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
    private var btnMic: ImageButton? = null
    private var btnQuickPaste: TextView? = null
    private var btnRevertVoice: TextView? = null
    private var btnEnter: TextView? = null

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

    private val cangjieBuffer = StringBuilder()
    private val englishBuffer = StringBuilder()
    private var currentCandidates: List<String> = emptyList()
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

        // Start automatic system clipboard syncing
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
                voicePartialPreview?.apply {
                    setTextColor(ContextCompat.getColor(this@CangVoiceInputMethodService, R.color.kb_voice_text))
                    this.text = if (preview.convertedText.isNotEmpty()) preview.convertedText else text
                }
            }

            override fun onFinalResult(text: String) {
                handleFinalVoiceResult(text)
            }

            override fun onRmsChanged(rmsdB: Float) {
                val pct = ((rmsdB + 2f) * 8f).toInt().coerceIn(8, 100)
                voiceLevelBar?.progress = pct
            }

            override fun onErrorMessage(message: String, fatal: Boolean) {
                voicePartialPreview?.apply {
                    setTextColor(ContextCompat.getColor(this@CangVoiceInputMethodService, R.color.kb_voice_active))
                    this.text = message
                }
                Toast.makeText(this@CangVoiceInputMethodService, message, Toast.LENGTH_SHORT).show()
                if (fatal) {
                    updateVoiceUiState(false, currentVoiceLang)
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
        btnMic = view.findViewById(R.id.btnMic)
        btnQuickPaste = view.findViewById(R.id.btnQuickPaste)
        btnRevertVoice = view.findViewById(R.id.btnRevertVoice)
        btnEnter = view.findViewById(R.id.btnEnter)

        voiceStatusText = view.findViewById(R.id.voiceStatusText)
        voicePartialPreview = view.findViewById(R.id.voicePartialPreview)
        voiceLevelBar = view.findViewById(R.id.voiceLevelBar)
        btnVoiceRevertOverlay = view.findViewById(R.id.btnVoiceRevertOverlay)
        btnVoiceLangToggle = view.findViewById(R.id.btnVoiceLangToggle)

        // Gboard-style pill bottom buttons & chips
        applyRoundedBg(view.findViewById(R.id.btnEmojiBottom), R.color.kb_key_special_bg, 21f)
        applyRoundedBg(btnEnter, R.color.kb_key_accent_bg, 21f)
        applyRoundedBg(composingBadge, R.color.kb_space_pill, 14f)
        applyRoundedBg(btnQuickPaste, R.color.kb_space_pill, 14f)
        applyRoundedBg(btnRevertVoice, R.color.kb_chip_bg, 14f)
        applyRoundedBg(btnVoiceRevertOverlay, R.color.kb_chip_bg, 14f)
        applyRoundedBg(btnVoiceLangToggle, R.color.kb_chip_bg, 14f)
        applyRoundedBg(view.findViewById(R.id.btnVoiceBackspace), R.color.kb_key_special_bg, 20f)
        applyRoundedBg(view.findViewById(R.id.btnVoiceDone), R.color.kb_key_accent_bg, 20f)
        applyRoundedBg(view.findViewById(R.id.voicePulseDot), R.color.kb_voice_active, 5f)

        keyboardCanvas?.listener = object : KeyboardCanvasView.Listener {
            override fun onKeyText(text: String) = handleKeyText(text)
            override fun onBackspace() = handleBackspace()
            override fun onShiftToggle(doubleTap: Boolean) {
                shiftState = when {
                    doubleTap -> 2
                    shiftState == 0 -> 1
                    else -> 0
                }
                refreshKeyboardState()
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
                if (!isPasswordOrRestrictedField) {
                    prefs.lastInputMode = currentMode
                }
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

        // Dynamic user-ordered top toolbar icons
        rebuildToolbarIcons()
        view.findViewById<ImageButton>(R.id.btnEmojiBottom).setOnClickListener { toggleEmojiPanel() }

        btnQuickPaste?.setOnClickListener {
            val clip = quickPasteText ?: return@setOnClickListener
            commitAllComposing()
            currentInputConnection?.commitText(clip, 1)
            vibrate(false)
            mainHandler.removeCallbacks(hideQuickPasteRunnable)
            quickPasteText = null
            btnQuickPaste?.visibility = View.GONE
        }

        btnMic?.setOnClickListener {
            vibrate(true)
            toggleVoiceDictation()
        }

        btnEnter?.setOnClickListener {
            vibrate(false)
            handleEnterKey()
        }

        btnRevertVoice?.setOnClickListener { revertLastVoicePunctuation() }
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

        // Pull any clip copied while the keyboard was hidden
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
        applyThemePalette()
        applyKeyboardSizing()
        refreshKeyboardState()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        keyboardCanvas?.dismissPopup()
        if (voiceManager.isListening()) {
            voiceManager.stop()
        }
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
            PrefsManager.KEY_THEME_ID -> mainHandler.post {
                applyThemePalette()
            }
            PrefsManager.KEY_KEYCAP_LAYOUT,
            PrefsManager.KEY_SHOW_NUMBER_ROW -> mainHandler.post {
                refreshKeyboardState()
            }
            PrefsManager.KEY_TOOLBAR_CONFIG -> mainHandler.post {
                rebuildToolbarIcons()
            }
            PrefsManager.KEY_CJ_VERSION -> Thread {
                cangjieDict.ensureLoaded(prefs.cangjieVersion)
            }.start()
            PrefsManager.KEY_CLIPBOARD_AUTO_SYNC,
            PrefsManager.KEY_CLIPBOARD_AUTO_EXPIRE -> mainHandler.post {
                clipboardPanel?.refresh()
            }
        }
    }

    // ---- Typing logic ----

    private fun handleKeyText(text: String) {
        clearRevertButton()
        val ic = currentInputConnection ?: return

        when (currentMode) {
            InputMode.CANGJIE -> {
                val ch = text.lowercase()
                if (ch.length == 1 && (ch[0] in 'a'..'z' || ch[0] == '*')) {
                    if (cangjieBuffer.length < 5) {
                        cangjieBuffer.append(ch)
                        updateCangjieCandidates()
                    } else {
                        vibrate(true)
                    }
                } else {
                    commitAllComposing()
                    ic.commitText(text, 1)
                }
            }

            InputMode.ENGLISH -> {
                if (text.length == 1 && text[0].isLetter()) {
                    englishBuffer.append(text)
                    ic.setComposingText(englishBuffer.toString(), 1)
                    val suggestions = englishDict.suggest(englishBuffer.toString(), 6)
                    showCandidates(suggestions, isCangjie = false)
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
        clearRevertButton()
        val ic = currentInputConnection ?: return

        when (currentMode) {
            InputMode.CANGJIE -> {
                if (cangjieBuffer.isNotEmpty()) {
                    if (currentCandidates.isNotEmpty()) {
                        selectCandidate(currentCandidates.first(), isCangjie = true)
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
                    showCandidates(emptyList(), isCangjie = false)
                }
                ic.commitText(" ", 1)
                updateAutoCapitalization()
            }

            InputMode.NUMBER -> {
                ic.commitText(" ", 1)
            }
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
                    showCandidates(emptyList(), isCangjie = false)
                } else {
                    ic.setComposingText(englishBuffer.toString(), 1)
                    showCandidates(englishDict.suggest(englishBuffer.toString(), 6), isCangjie = false)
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
            if (currentCandidates.isNotEmpty()) {
                selectCandidate(currentCandidates.first(), isCangjie = true)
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
        val code = cangjieBuffer.toString()
        val radicals = CangjieDictionary.codeToRadicals(code)
        currentInputConnection?.setComposingText(radicals, 1)
        val matches = cangjieDict.lookup(code, maxResults = 36)
        currentCandidates = matches
        composingBadge?.apply {
            text = radicals
            visibility = View.VISIBLE
        }
        showCandidates(matches, isCangjie = true, keepBadge = true)
    }

    private fun selectCandidate(word: String, isCangjie: Boolean) {
        val ic = currentInputConnection ?: return
        if (isCangjie) {
            ic.commitText(word, 1)
            cangjieBuffer.clear()
            cangjieDict.recordSelection(word)
            lastCommittedChinese = (lastCommittedChinese + word).takeLast(4)
            showAssociationsIfAvailable()
        } else {
            ic.commitText("$word ", 1)
            englishBuffer.clear()
            showCandidates(emptyList(), isCangjie = false)
            updateAutoCapitalization()
        }
    }

    private fun showAssociationsIfAvailable() {
        composingBadge?.visibility = View.GONE
        val assoc = cangjieDict.getAssociations(lastCommittedChinese, maxResults = 14)
        currentCandidates = assoc
        showCandidates(assoc, isCangjie = true, keepBadge = false)
    }

    private fun showCandidates(items: List<String>, isCangjie: Boolean, keepBadge: Boolean = false) {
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
        val palette = KeyboardPalette.resolve(this, KeyboardTheme.fromId(prefs.keyboardThemeId))
        items.forEachIndexed { idx, word ->
            if (idx > 0) {
                val sep = View(this).apply {
                    setBackgroundColor(palette.divider)
                    layoutParams = LinearLayout.LayoutParams(
                        (0.75f * d).toInt().coerceAtLeast(1),
                        (18 * d).toInt()
                    )
                }
                container.addView(sep)
            }
            val tv = TextView(this).apply {
                text = word
                textSize = if (isCangjie) 18f else 15.5f
                setTextColor(if (idx == 0) palette.accentBg else palette.keyText)
                isSingleLine = true
                gravity = Gravity.CENTER
                val pH = (12 * d).toInt()
                setPadding(pH, 0, pH, 0)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setOnClickListener {
                    vibrate(false)
                    selectCandidate(word, isCangjie)
                }
            }
            container.addView(tv)
        }
    }

    private fun commitAllComposing() {
        val ic = currentInputConnection
        if (englishBuffer.isNotEmpty()) {
            ic?.finishComposingText()
            englishBuffer.clear()
        }
        if (cangjieBuffer.isNotEmpty()) {
            ic?.setComposingText("", 1)
            cangjieBuffer.clear()
        }
        currentCandidates = emptyList()
        showCandidates(emptyList(), isCangjie = true)
    }

    private fun clearComposingBuffers() {
        cangjieBuffer.clear()
        englishBuffer.clear()
        currentCandidates = emptyList()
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

    private fun toggleVoiceDictation() {
        commitAllComposing()
        if (voiceManager.isListening()) {
            stopVoiceAndShowKeyboard()
        } else {
            currentVoiceLang = if (currentMode == InputMode.ENGLISH) {
                VoiceDictationManager.LANG_ENGLISH
            } else {
                VoiceDictationManager.LANG_CANTONESE
            }
            lastDictatedSegmentLen = 0
            hideAllPanels()
            voiceOverlay?.visibility = View.VISIBLE
            voicePartialPreview?.apply {
                setTextColor(ContextCompat.getColor(this@CangVoiceInputMethodService, R.color.kb_key_subtext))
                text = if (currentVoiceLang == VoiceDictationManager.LANG_CANTONESE) {
                    "直接講「逗號」「句號」「問號」「換行」會自動轉成符號"
                } else {
                    "Say \"comma\", \"period\", \"question mark\", or \"new line\""
                }
            }
            voiceManager.start(currentVoiceLang)
        }
    }

    private fun stopVoiceAndShowKeyboard() {
        voiceManager.stop()
        showKeyboardArea()
    }

    private fun updateVoiceUiState(listening: Boolean, languageTag: String) {
        val micTint = ContextCompat.getColor(
            this,
            if (listening) R.color.kb_voice_active else R.color.kb_icon_tint
        )
        btnMic?.setColorFilter(micTint)
        voiceStatusText?.text = if (listening) {
            if (languageTag == VoiceDictationManager.LANG_CANTONESE) {
                getString(R.string.voice_listening_hk)
            } else {
                getString(R.string.voice_listening_en)
            }
        } else {
            "語音已暫停"
        }
        btnVoiceLangToggle?.text = if (languageTag == VoiceDictationManager.LANG_CANTONESE) {
            "粵語 ⇄ EN"
        } else {
            "EN ⇄ 粵語"
        }
    }

    private fun handleFinalVoiceResult(rawText: String) {
        val ic = currentInputConnection ?: return
        val res = punctConverter.convert(rawText)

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

        if (res.convertedText.isNotEmpty()) {
            ic.commitText(res.convertedText, 1)
            lastDictatedSegmentLen += res.convertedText.length
        }

        voicePartialPreview?.apply {
            setTextColor(ContextCompat.getColor(this@CangVoiceInputMethodService, R.color.kb_voice_text))
            text = if (res.convertedText.isNotEmpty()) res.convertedText else rawText
        }

        if (res.wasConverted && res.convertedText != res.rawText) {
            lastVoiceRaw = res.rawText
            lastVoiceCommitted = res.convertedText
            btnRevertVoice?.visibility = View.VISIBLE
            btnVoiceRevertOverlay?.visibility = View.VISIBLE
        } else {
            clearRevertButton()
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
        clearRevertButton()
        vibrate(false)
    }

    private fun clearRevertButton() {
        lastVoiceRaw = null
        lastVoiceCommitted = null
        btnRevertVoice?.visibility = View.GONE
        btnVoiceRevertOverlay?.visibility = View.INVISIBLE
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
        val deleteCount = if (lastBoundary >= 0) {
            before.length - (lastBoundary + 1)
        } else {
            before.length
        }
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
            this.text = "貼上：${clean.take(10)}${if (clean.length > 10) "…" else ""}"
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
            if (prefs.clipboardAutoSync) {
                clipboardWatcher.captureCurrentClip(notify = false)
            }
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
        } else {
            false
        }
        if (!switched) {
            Toast.makeText(this, getString(R.string.gboard_not_found), Toast.LENGTH_SHORT).show()
        }
    }

    // ---- Visual & sizing helpers ----

    private fun refreshKeyboardState(animateSpacebar: Boolean = false) {
        val layout = KeycapLayout.fromId(prefs.keycapLayoutId)
        keyboardCanvas?.setCangjieDisplayOptions(layout, prefs.showNumberRow)
        keyboardCanvas?.setState(currentMode, showSymbolSubpage, shiftState)
        val badgeOverride = if (currentMode == InputMode.NUMBER && showSymbolSubpage) {
            getString(R.string.mode_symbol)
        } else {
            null
        }
        swipeSpaceBar?.setMode(currentMode, animate = animateSpacebar)
        swipeSpaceBar?.setLabelOverride(badgeOverride)
    }

    private fun rebuildToolbarIcons() {
        val container = toolbarIconsContainer ?: return
        container.removeAllViews()
        val p = KeyboardPalette.resolve(this, KeyboardTheme.fromId(prefs.keyboardThemeId))
        val d = resources.displayMetrics.density
        val sizePx = (38 * d).toInt()
        val padPx = (8 * d).toInt()

        val items = prefs.getToolbarItems().filter { it.visible }
        for (item in items) {
            val iconRes = when (item.id) {
                ToolbarConfigLogic.ID_SETTINGS -> R.drawable.ic_settings
                ToolbarConfigLogic.ID_CLIPBOARD -> R.drawable.ic_clipboard
                ToolbarConfigLogic.ID_RESIZE -> R.drawable.ic_resize
                ToolbarConfigLogic.ID_STICKERS -> R.drawable.ic_stickers
                ToolbarConfigLogic.ID_EMOJI -> R.drawable.ic_emoji
                else -> continue
            }
            val btn = ImageButton(this).apply {
                setImageResource(iconRes)
                setColorFilter(p.iconTint)
                setPadding(padPx, padPx, padPx, padPx)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                contentDescription = item.label
                val outValue = android.util.TypedValue()
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, outValue, true)
                setBackgroundResource(outValue.resourceId)
                layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
                setOnClickListener {
                    vibrate(false)
                    when (item.id) {
                        ToolbarConfigLogic.ID_SETTINGS -> {
                            startActivity(Intent(this@CangVoiceInputMethodService, SettingsActivity::class.java).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }
                        ToolbarConfigLogic.ID_CLIPBOARD -> toggleClipboardPanel()
                        ToolbarConfigLogic.ID_RESIZE -> toggleResizePanel()
                        ToolbarConfigLogic.ID_STICKERS -> switchToGboardForStickers()
                        ToolbarConfigLogic.ID_EMOJI -> toggleEmojiPanel()
                    }
                }
            }
            container.addView(btn)
        }
    }

    private fun applyThemePalette() {
        val theme = KeyboardTheme.fromId(prefs.keyboardThemeId)
        val p = KeyboardPalette.resolve(this, theme)
        val v = window?.window?.decorView?.findViewById<View>(R.id.keyboardRoot) ?: keyboardRoot
        val root = keyboardRoot ?: v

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

        // Rebuild / re-tint dynamic toolbar icons
        toolbarIconsContainer?.let { tc ->
            for (i in 0 until tc.childCount) {
                (tc.getChildAt(i) as? ImageButton)?.setColorFilter(p.iconTint)
            }
        }
        btnMic?.setColorFilter(if (voiceManager.isListening()) p.voiceActive else p.iconTint)

        // Gboard-style full pill bottom buttons & chips
        applyColorRoundedBg(root?.findViewById(R.id.btnEmojiBottom), p.specialBg, 21f)
        root?.findViewById<ImageButton>(R.id.btnEmojiBottom)?.setColorFilter(p.keyText)
        applyColorRoundedBg(btnEnter, p.accentBg, 21f)
        btnEnter?.setTextColor(p.accentText)

        applyColorRoundedBg(composingBadge, p.pillBg, 14f)
        composingBadge?.setTextColor(p.pillText)

        applyColorRoundedBg(btnQuickPaste, p.pillBg, 14f)
        btnQuickPaste?.setTextColor(p.pillText)

        applyColorRoundedBg(btnRevertVoice, p.chipBg, 14f)
        btnRevertVoice?.setTextColor(p.chipText)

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

        // 1. Height & font scale
        val hScale = prefs.keyboardHeightPercent / 100f
        val canvasH = (172f * hScale * d).toInt()
        val overlayH = (canvasH + (52f * d).toInt()).coerceAtLeast((224f * d).toInt())

        keyboardCanvas?.setFontScale(prefs.keyFontScalePercent / 100f)
        keyboardCanvas?.layoutParams = keyboardCanvas?.layoutParams?.apply { height = canvasH }
        voiceOverlay?.layoutParams = voiceOverlay?.layoutParams?.apply { height = overlayH }
        emojiPanel?.layoutParams = emojiPanel?.layoutParams?.apply { height = overlayH }
        clipboardPanel?.layoutParams = clipboardPanel?.layoutParams?.apply { height = overlayH }
        resizePanel?.layoutParams = resizePanel?.layoutParams?.apply { height = overlayH }

        // 2. Width & horizontal alignment (left / center / right)
        val wPct = prefs.keyboardWidthPercent
        val targetW = if (wPct >= 100) {
            ViewGroup.LayoutParams.MATCH_PARENT
        } else {
            (screenW * (wPct / 100f)).toInt()
        }
        val gravity = when (prefs.keyboardAlign) {
            0 -> Gravity.START
            2 -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }
        keyboardRoot?.layoutParams = (keyboardRoot?.layoutParams as? FrameLayout.LayoutParams)?.apply {
            width = targetW
            this.gravity = gravity
        } ?: FrameLayout.LayoutParams(targetW, ViewGroup.LayoutParams.WRAP_CONTENT, gravity)

        // 3. Vertical lift from bottom edge (0..80 dp)
        val bottomPadPx = (prefs.bottomPaddingDp * d).toInt()
        outerShell?.setPadding(0, 0, 0, bottomPadPx)
    }

    private fun updateEnterLabel(info: EditorInfo?) {
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val label = when (action) {
            EditorInfo.IME_ACTION_SEARCH -> "搜尋"
            EditorInfo.IME_ACTION_SEND -> "傳送"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_NEXT -> "下一步"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> "⏎"
        }
        btnEnter?.text = label
        btnEnter?.textSize = if (label.length > 1) 14f else 18f
    }

    private fun applyRoundedBg(view: View?, colorRes: Int, radiusDp: Float) {
        view ?: return
        val bg = GradientDrawable().apply {
            setColor(ContextCompat.getColor(this@CangVoiceInputMethodService, colorRes))
            cornerRadius = radiusDp * resources.displayMetrics.density
        }
        view.background = bg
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
