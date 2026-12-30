package com.cangvoice.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Gboard-style in-keyboard Text Editing Panel with 4-way cursor pad (repeat on hold),
 * Select mode toggle, Select All, Copy, Cut, Paste, Line Home/End, Backspace, and Return.
 */
class TextEditPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onMoveCursorKey(keyCode: Int, extendSelection: Boolean)
        fun onSelectAll()
        fun onCopy()
        fun onCut()
        fun onPaste()
        fun onBackspace()
        fun onCloseTextEdit()
        fun onHaptic(strong: Boolean)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var palette: KeyboardPalette = KeyboardPalette.resolve(context, KeyboardTheme.SYSTEM)
    private var selectMode: Boolean = false

    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null

    private val actionButtons = mutableListOf<TextView>()
    private val navButtons = mutableListOf<TextView>()
    private var btnSelectToggle: TextView
    private var btnReturn: TextView
    private var headerTitle: TextView

    init {
        orientation = VERTICAL
        val pad = (8 * density).toInt()
        setPadding(pad, (6 * density).toInt(), pad, pad)

        // Header strip
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((4 * density).toInt(), 0, (4 * density).toInt(), (6 * density).toInt())
        }
        headerTitle = TextView(context).apply {
            text = "文字編輯"
            textSize = 13.5f
            paint.isFakeBoldText = true
        }
        header.addView(headerTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        btnReturn = TextView(context).apply {
            text = "返回鍵盤"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setPadding((12 * density).toInt(), (5 * density).toInt(), (12 * density).toInt(), (5 * density).toInt())
            setOnClickListener {
                listener?.onHaptic(false)
                selectMode = false
                refreshSelectButton()
                listener?.onCloseTextEdit()
            }
        }
        header.addView(btnReturn)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Main body: 3 columns — [Left: ◀ / 行首 / 全選] [Center: ▲ / 選取 / ▼] [Right: ▶ / 行尾 / 剪複貼⌫]
        val body = LinearLayout(context).apply {
            orientation = HORIZONTAL
        }

        // Column 1 (Left navigation + Select All)
        val col1 = LinearLayout(context).apply { orientation = VERTICAL }
        col1.addView(makeRepeatNavButton("◀", KeyEvent.KEYCODE_DPAD_LEFT), cellParams(2f))
        col1.addView(makeActionButton("行首") {
            listener?.onMoveCursorKey(KeyEvent.KEYCODE_MOVE_HOME, selectMode)
        }, cellParams(1f))
        col1.addView(makeActionButton("全選") { listener?.onSelectAll() }, cellParams(1f))

        // Column 2 (Up / Select toggle / Down)
        val col2 = LinearLayout(context).apply { orientation = VERTICAL }
        col2.addView(makeRepeatNavButton("▲", KeyEvent.KEYCODE_DPAD_UP), cellParams(1.25f))
        btnSelectToggle = TextView(context).apply {
            text = "選取"
            textSize = 14f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setOnClickListener {
                listener?.onHaptic(true)
                selectMode = !selectMode
                refreshSelectButton()
            }
        }
        col2.addView(btnSelectToggle, cellParams(1.5f))
        col2.addView(makeRepeatNavButton("▼", KeyEvent.KEYCODE_DPAD_DOWN), cellParams(1.25f))

        // Column 3 (Right navigation + Line End + Backspace)
        val col3 = LinearLayout(context).apply { orientation = VERTICAL }
        col3.addView(makeRepeatNavButton("▶", KeyEvent.KEYCODE_DPAD_RIGHT), cellParams(2f))
        col3.addView(makeActionButton("行尾") {
            listener?.onMoveCursorKey(KeyEvent.KEYCODE_MOVE_END, selectMode)
        }, cellParams(1f))
        col3.addView(makeActionButton("⌫") { listener?.onBackspace() }, cellParams(1f))

        // Column 4 (Copy / Cut / Paste)
        val col4 = LinearLayout(context).apply { orientation = VERTICAL }
        col4.addView(makeActionButton("複製") { listener?.onCopy() }, cellParams(1.33f))
        col4.addView(makeActionButton("剪下") { listener?.onCut() }, cellParams(1.33f))
        col4.addView(makeActionButton("貼上") { listener?.onPaste() }, cellParams(1.34f))

        body.addView(col1, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        body.addView(col2, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        body.addView(col3, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        body.addView(col4, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.95f))

        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        applyPalette(palette)
    }

    fun applyPalette(p: KeyboardPalette) {
        palette = p
        setBackgroundColor(p.bg)
        headerTitle.setTextColor(p.keyText)
        btnReturn.background = roundBg(p.pillBg, 14f)
        btnReturn.setTextColor(p.pillText)
        navButtons.forEach { btn ->
            btn.background = roundBg(p.keyBg, 10f)
            btn.setTextColor(p.keyText)
        }
        actionButtons.forEach { btn ->
            btn.background = roundBg(p.specialBg, 10f)
            btn.setTextColor(p.keyText)
        }
        refreshSelectButton()
    }

    fun resetSelectMode() {
        selectMode = false
        refreshSelectButton()
    }

    private fun refreshSelectButton() {
        btnSelectToggle.text = if (selectMode) "選取中" else "選取"
        btnSelectToggle.background = roundBg(
            if (selectMode) palette.pillBg else palette.specialBg,
            12f
        )
        btnSelectToggle.setTextColor(if (selectMode) palette.pillText else palette.keyText)
    }

    private fun cellParams(weight: Float): LayoutParams =
        LayoutParams(LayoutParams.MATCH_PARENT, 0, weight).apply {
            val m = (3 * density).toInt()
            setMargins(m, m, m, m)
        }

    private fun makeActionButton(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setOnClickListener {
                listener?.onHaptic(false)
                onClick()
            }
            actionButtons.add(this)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun makeRepeatNavButton(label: String, keyCode: Int): TextView {
        return TextView(context).apply {
            text = label
            textSize = 18f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        alpha = 0.7f
                        listener?.onHaptic(false)
                        listener?.onMoveCursorKey(keyCode, selectMode)
                        stopRepeat()
                        val r = object : Runnable {
                            override fun run() {
                                listener?.onMoveCursorKey(keyCode, selectMode)
                                repeatHandler.postDelayed(this, 75L)
                            }
                        }
                        repeatRunnable = r
                        repeatHandler.postDelayed(r, 340L)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        alpha = 1f
                        stopRepeat()
                        true
                    }
                    else -> false
                }
            }
            navButtons.add(this)
        }
    }

    private fun stopRepeat() {
        repeatRunnable?.let { repeatHandler.removeCallbacks(it) }
        repeatRunnable = null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopRepeat()
    }

    private fun roundBg(colorInt: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(colorInt)
        cornerRadius = radiusDp * density
    }
}
