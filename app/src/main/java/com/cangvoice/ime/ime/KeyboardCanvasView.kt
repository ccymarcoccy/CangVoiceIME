package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.CangjieDictionary
import com.cangvoice.ime.model.InputMode

/**
 * High-performance custom-drawn keyboard surface covering:
 * - Cangjie (radical primary + small English secondary, `*` wildcard, repeat backspace)
 * - English (QWERTY with Shift / CapsLock + repeat backspace)
 * - Number (3x4 big numpad with common math keys + toggle to full punctuation/symbol page)
 * - Symbol page (Chinese + English punctuation)
 */
class KeyboardCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKeyText(text: String)
        fun onBackspace()
        fun onShiftToggle(doubleTap: Boolean)
        fun onToggleSymbolPage()
        fun onHaptic(strong: Boolean)
    }

    data class KeyDef(
        val label: String,
        val output: String = label,
        val subLabel: String? = null,
        val weight: Float = 1f,
        val kind: KeyKind = KeyKind.NORMAL
    )

    enum class KeyKind {
        NORMAL, SPECIAL, SHIFT, BACKSPACE, SYMBOL_TOGGLE, SPACER
    }

    private data class LaidOutKey(
        val def: KeyDef,
        val bounds: RectF
    )

    var listener: Listener? = null

    private var mode: InputMode = InputMode.CANGJIE
    private var showSymbolSubpage: Boolean = false
    private var shiftState: Int = 0 // 0=lower, 1=shift, 2=caps lock
    private var fontScale: Float = 1.0f

    private val laidOutKeys = mutableListOf<LaidOutKey>()
    private var activeKey: LaidOutKey? = null
    private var lastShiftTapMs = 0L

    private val density = resources.displayMetrics.density

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    fun setFontScale(scale: Float) {
        fontScale = scale.coerceIn(0.8f, 1.35f)
        invalidate()
    }

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }

    private val repeatHandler = Handler(Looper.getMainLooper())
    private val repeatBackspace = object : Runnable {
        override fun run() {
            val k = activeKey ?: return
            if (k.def.kind == KeyKind.BACKSPACE) {
                listener?.onBackspace()
                listener?.onHaptic(strong = false)
                repeatHandler.postDelayed(this, 55L)
            }
        }
    }

    private var popupWindow: PopupWindow? = null
    private var popupText: TextView? = null

    fun setState(mode: InputMode, showSymbolSubpage: Boolean, shiftState: Int) {
        this.mode = mode
        this.showSymbolSubpage = showSymbolSubpage
        this.shiftState = shiftState
        layoutKeys(width, height)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w, h)
    }

    private fun buildRows(): List<List<KeyDef>> {
        if (mode == InputMode.NUMBER && showSymbolSubpage) {
            return listOf(
                listOf("，", "。", "？", "！", "、", "：", "；", "（", "）", "「").map { KeyDef(it) },
                listOf("」", "『", "』", "……", "——", "～", "@", "#", "$", "%").map { KeyDef(it) },
                listOf(
                    KeyDef("123", kind = KeyKind.SYMBOL_TOGGLE, weight = 1.45f),
                    KeyDef("&"), KeyDef("*"), KeyDef("\""), KeyDef("'"),
                    KeyDef("/"), KeyDef("\\"), KeyDef("_"), KeyDef("^"),
                    KeyDef("⌫", kind = KeyKind.BACKSPACE, weight = 1.45f)
                )
            )
        }

        return when (mode) {
            InputMode.CANGJIE -> listOf(
                listOf('q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p').map { c ->
                    KeyDef(
                        label = CangjieDictionary.RADICAL_MAP[c] ?: c.toString(),
                        output = c.toString(),
                        subLabel = c.uppercaseChar().toString()
                    )
                },
                listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.45f)) +
                    listOf('a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l').map { c ->
                        KeyDef(
                            label = CangjieDictionary.RADICAL_MAP[c] ?: c.toString(),
                            output = c.toString(),
                            subLabel = c.uppercaseChar().toString()
                        )
                    } +
                    listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.45f)),
                listOf(
                    KeyDef("＊", output = "*", subLabel = "萬用", kind = KeyKind.SPECIAL, weight = 1.3f)
                ) + listOf('z', 'x', 'c', 'v', 'b', 'n', 'm').map { c ->
                    KeyDef(
                        label = CangjieDictionary.RADICAL_MAP[c] ?: c.toString(),
                        output = c.toString(),
                        subLabel = c.uppercaseChar().toString()
                    )
                } + listOf(
                    KeyDef("⌫", kind = KeyKind.BACKSPACE, weight = 1.5f)
                )
            )

            InputMode.ENGLISH -> {
                val up = shiftState > 0
                fun ch(c: String) = KeyDef(if (up) c.uppercase() else c, if (up) c.uppercase() else c)
                val shiftLabel = when (shiftState) {
                    2 -> "⇪"
                    1 -> "⬆"
                    else -> "⇧"
                }
                listOf(
                    listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map(::ch),
                    listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.45f)) +
                        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map(::ch) +
                        listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.45f)),
                    listOf(KeyDef(shiftLabel, kind = KeyKind.SHIFT, weight = 1.45f)) +
                        listOf("z", "x", "c", "v", "b", "n", "m").map(::ch) +
                        listOf(KeyDef("⌫", kind = KeyKind.BACKSPACE, weight = 1.45f))
                )
            }

            InputMode.NUMBER -> listOf(
                listOf(
                    KeyDef("(", kind = KeyKind.SPECIAL, weight = 0.85f),
                    KeyDef("1", weight = 1.15f),
                    KeyDef("2", weight = 1.15f),
                    KeyDef("3", weight = 1.15f),
                    KeyDef(")", kind = KeyKind.SPECIAL, weight = 0.85f)
                ),
                listOf(
                    KeyDef("+", kind = KeyKind.SPECIAL, weight = 0.85f),
                    KeyDef("4", weight = 1.15f),
                    KeyDef("5", weight = 1.15f),
                    KeyDef("6", weight = 1.15f),
                    KeyDef("-", kind = KeyKind.SPECIAL, weight = 0.85f)
                ),
                listOf(
                    KeyDef("×", output = "×", kind = KeyKind.SPECIAL, weight = 0.85f),
                    KeyDef("7", weight = 1.15f),
                    KeyDef("8", weight = 1.15f),
                    KeyDef("9", weight = 1.15f),
                    KeyDef("⌫", kind = KeyKind.BACKSPACE, weight = 0.85f)
                ),
                listOf(
                    KeyDef("符號", kind = KeyKind.SYMBOL_TOGGLE, weight = 0.85f),
                    KeyDef("%", kind = KeyKind.SPECIAL, weight = 1.15f),
                    KeyDef("0", weight = 1.15f),
                    KeyDef(".", weight = 1.15f),
                    KeyDef("=", kind = KeyKind.SPECIAL, weight = 0.85f)
                )
            )
        }
    }

    private fun layoutKeys(w: Int, h: Int) {
        laidOutKeys.clear()
        if (w <= 0 || h <= 0) return

        val rows = buildRows()
        val rowCount = rows.size
        val hGap = 4f * density
        val vGap = 6f * density
        val padH = 4f * density
        val padV = 4f * density

        val rowHeight = (h - padV * 2 - vGap * (rowCount - 1)) / rowCount
        rows.forEachIndexed { rIdx, row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val availW = w - padH * 2
            var cursorX = padH
            val top = padV + rIdx * (rowHeight + vGap)
            for (k in row) {
                val kw = availW * (k.weight / totalWeight)
                if (k.kind != KeyKind.SPACER) {
                    val rect = RectF(cursorX + hGap / 2f, top, cursorX + kw - hGap / 2f, top + rowHeight)
                    laidOutKeys.add(LaidOutKey(k, rect))
                }
                cursorX += kw
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        shadowPaint.color = ContextCompat.getColor(context, R.color.kb_key_shadow)
        val corner = 7f * density

        val isNumpad = mode == InputMode.NUMBER && !showSymbolSubpage

        for (item in laidOutKeys) {
            val isPressed = activeKey == item
            val def = item.def
            val r = item.bounds

            val bgRes = when {
                def.kind == KeyKind.SHIFT && shiftState > 0 ->
                    if (isPressed) R.color.kb_key_accent_pressed else R.color.kb_key_accent_bg
                def.kind == KeyKind.NORMAL ->
                    if (isPressed) R.color.kb_key_pressed else R.color.kb_key_bg
                else ->
                    if (isPressed) R.color.kb_key_special_pressed else R.color.kb_key_special_bg
            }

            // Key drop shadow
            canvas.drawRoundRect(
                r.left, r.top + 1.5f * density, r.right, r.bottom + 1.5f * density,
                corner, corner, shadowPaint
            )
            // Key face
            keyPaint.color = ContextCompat.getColor(context, bgRes)
            canvas.drawRoundRect(r, corner, corner, keyPaint)

            // Primary label
            val primaryColor = if (def.kind == KeyKind.SHIFT && shiftState > 0) {
                ContextCompat.getColor(context, R.color.kb_key_accent_text)
            } else {
                ContextCompat.getColor(context, R.color.kb_key_text)
            }
            mainTextPaint.color = primaryColor
            mainTextPaint.isFakeBoldText = isNumpad && def.kind == KeyKind.NORMAL

            val textSizeSp = when {
                isNumpad && def.kind == KeyKind.NORMAL -> 22f
                def.label.length >= 2 && def.kind != KeyKind.NORMAL -> 13f
                def.label.length >= 2 -> 15f
                mode == InputMode.CANGJIE && def.kind == KeyKind.NORMAL -> 19f
                else -> 20f
            }
            mainTextPaint.textSize = sp(textSizeSp * fontScale)
            val fm = mainTextPaint.fontMetrics
            val yOffset = if (mode == InputMode.CANGJIE && def.subLabel != null) 2f * density else 0f
            val baseline = r.centerY() + yOffset - (fm.ascent + fm.descent) / 2f
            canvas.drawText(def.label, r.centerX(), baseline, mainTextPaint)

            // Sub-label (English letter hint on Cangjie keys)
            if (def.subLabel != null) {
                subTextPaint.color = ContextCompat.getColor(context, R.color.kb_key_subtext)
                subTextPaint.textSize = sp((if (def.subLabel.length > 1) 8f else 9.5f) * fontScale.coerceAtMost(1.2f))
                canvas.drawText(def.subLabel, r.right - 3.5f * density, r.top + 11f * density * fontScale.coerceAtMost(1.15f), subTextPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = findNearestKey(event.x, event.y)
                activeKey = hit
                if (hit != null) {
                    listener?.onHaptic(strong = false)
                    if (hit.def.kind == KeyKind.BACKSPACE) {
                        listener?.onBackspace()
                        repeatHandler.removeCallbacks(repeatBackspace)
                        repeatHandler.postDelayed(repeatBackspace, 380L)
                    } else if (hit.def.kind == KeyKind.NORMAL) {
                        showPopup(hit)
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val hit = findNearestKey(event.x, event.y)
                if (hit != activeKey) {
                    repeatHandler.removeCallbacks(repeatBackspace)
                    activeKey = hit
                    if (hit != null && hit.def.kind == KeyKind.NORMAL) {
                        showPopup(hit)
                    } else {
                        dismissPopup()
                    }
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                repeatHandler.removeCallbacks(repeatBackspace)
                dismissPopup()
                val released = activeKey
                activeKey = null
                if (released != null) {
                    when (released.def.kind) {
                        KeyKind.NORMAL, KeyKind.SPECIAL -> listener?.onKeyText(released.def.output)
                        KeyKind.SHIFT -> {
                            val now = System.currentTimeMillis()
                            val isDouble = (now - lastShiftTapMs) < 350L
                            lastShiftTapMs = now
                            listener?.onShiftToggle(isDouble)
                        }
                        KeyKind.SYMBOL_TOGGLE -> listener?.onToggleSymbolPage()
                        KeyKind.BACKSPACE, KeyKind.SPACER -> Unit
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                repeatHandler.removeCallbacks(repeatBackspace)
                dismissPopup()
                activeKey = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findNearestKey(x: Float, y: Float): LaidOutKey? {
        laidOutKeys.firstOrNull { it.bounds.contains(x, y) }?.let { return it }
        // Slightly forgiving nearest-key lookup for edge touches
        return laidOutKeys.minByOrNull { k ->
            val dx = x - k.bounds.centerX()
            val dy = y - k.bounds.centerY()
            dx * dx + dy * dy
        }?.takeIf { k ->
            val pad = 16f * density
            x in (k.bounds.left - pad)..(k.bounds.right + pad) &&
                y in (k.bounds.top - pad)..(k.bounds.bottom + pad)
        }
    }

    private fun showPopup(key: LaidOutKey) {
        if (key.def.label.isEmpty() || key.def.kind != KeyKind.NORMAL) return
        if (popupWindow == null) {
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                textSize = 24f
                setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
                setBackgroundColor(ContextCompat.getColor(context, R.color.kb_popup_bg))
                elevation = 8f * density
            }
            popupText = tv
            popupWindow = PopupWindow(tv, (48f * density).toInt(), (52f * density).toInt(), false).apply {
                isTouchable = false
                isClippingEnabled = false
            }
        }
        val pw = popupWindow ?: return
        popupText?.apply {
            text = key.def.label
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
            setBackgroundColor(ContextCompat.getColor(context, R.color.kb_popup_bg))
        }
        val loc = IntArray(2)
        getLocationInWindow(loc)
        val x = (loc[0] + key.bounds.centerX() - pw.width / 2f).toInt()
        val y = (loc[1] + key.bounds.top - pw.height - 4f * density).toInt()
        if (pw.isShowing) {
            pw.update(x, y, pw.width, pw.height)
        } else {
            try {
                pw.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
            } catch (_: Exception) {
            }
        }
    }

    fun dismissPopup() {
        try {
            popupWindow?.dismiss()
        } catch (_: Exception) {
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        repeatHandler.removeCallbacks(repeatBackspace)
        dismissPopup()
    }
}
