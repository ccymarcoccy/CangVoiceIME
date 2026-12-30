package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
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
import androidx.core.graphics.drawable.DrawableCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.CangjieDictionary
import com.cangvoice.ime.model.InputMode
import com.cangvoice.ime.model.KeycapLayout

/**
 * Custom-drawn keyboard surface matching the user's Gboard Cangjie reference screenshot:
 * - Full-size pure white 1–0 number row (ON by default)
 * - Clean Cangjie radicals with lowercase bold top-right English letter hints
 * - Outlined Shift arrow (long-press in Cangjie inserts wildcard `*`) & outlined Backspace
 * - 3x4 Number pad & full punctuation symbol page
 * - Rounded Gboard floating key preview bubble
 */
class KeyboardCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onKeyText(text: String)
        fun onBackspace()
        fun onBackspaceSlideWordDelete()
        fun onShiftToggle(doubleTap: Boolean)
        fun onShiftLongPressWildcard()
        fun onToggleSymbolPage()
        fun onHaptic(strong: Boolean)
    }

    data class KeyDef(
        val label: String,
        val output: String = label,
        val subLabel: String? = null,
        val weight: Float = 1f,
        val kind: KeyKind = KeyKind.NORMAL,
        val isDigitRow: Boolean = false
    )

    enum class KeyKind {
        NORMAL, SPECIAL, SHIFT, BACKSPACE, SYMBOL_TOGGLE, SPACER
    }

    private data class LaidOutKey(
        val def: KeyDef,
        val bounds: RectF
    )

    var listener: Listener? = null

    private var palette: KeyboardPalette = KeyboardPalette.resolve(context, KeyboardTheme.SYSTEM)
    private var mode: InputMode = InputMode.CANGJIE
    private var showSymbolSubpage: Boolean = false
    private var symbolContextIsEnglish: Boolean = false
    private var isNumericField: Boolean = false
    private var shiftState: Int = 0
    private var fontScale: Float = 1.0f
    private var keycapLayout: KeycapLayout = KeycapLayout.RADICAL_PRIMARY
    private var showNumberRow: Boolean = true

    private val laidOutKeys = mutableListOf<LaidOutKey>()
    // Multi-touch pointer tracking (pointerId -> pressed key) for zero-drop rapid two-thumb typing!
    private val activePointers = LinkedHashMap<Int, LaidOutKey>()
    private var backspacePointerId: Int = -1
    private var backspaceStartX: Float = 0f
    private var backspaceSlideSteps: Int = 0
    private var shiftPointerId: Int = -1
    private var shiftLongPressed = false
    private var lastShiftTapMs = 0L

    private val density = resources.displayMetrics.density

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mainTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        isFakeBoldText = true
    }

    private val shiftIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_shift_outline)?.mutate()
    private val backspaceIcon: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_backspace_outline)?.mutate()

    private val repeatHandler = Handler(Looper.getMainLooper())
    private val repeatBackspace = object : Runnable {
        override fun run() {
            val k = activePointers[backspacePointerId] ?: return
            if (k.def.kind == KeyKind.BACKSPACE && backspaceSlideSteps == 0) {
                listener?.onBackspace()
                listener?.onHaptic(strong = false)
                repeatHandler.postDelayed(this, 55L)
            }
        }
    }
    private val shiftLongPressRunnable = Runnable {
        val k = activePointers[shiftPointerId] ?: return@Runnable
        if (k.def.kind == KeyKind.SHIFT && mode == InputMode.CANGJIE) {
            shiftLongPressed = true
            listener?.onHaptic(strong = true)
            listener?.onShiftLongPressWildcard()
        }
    }

    private var popupWindow: PopupWindow? = null
    private var popupText: TextView? = null

    fun applyPalette(newPalette: KeyboardPalette) {
        palette = newPalette
        invalidate()
    }

    fun setFontScale(scale: Float) {
        fontScale = scale.coerceIn(0.8f, 1.35f)
        invalidate()
    }

    fun setCangjieDisplayOptions(layout: KeycapLayout, numberRow: Boolean) {
        val changed = keycapLayout != layout || showNumberRow != numberRow
        keycapLayout = layout
        showNumberRow = numberRow
        if (changed) {
            layoutKeys(width, height)
            invalidate()
        }
    }

    fun setState(
        mode: InputMode,
        showSymbolSubpage: Boolean,
        shiftState: Int,
        symbolContextIsEnglish: Boolean = false,
        isNumericField: Boolean = false
    ) {
        this.mode = mode
        this.showSymbolSubpage = showSymbolSubpage
        this.shiftState = shiftState
        this.symbolContextIsEnglish = symbolContextIsEnglish
        this.isNumericField = isNumericField
        layoutKeys(width, height)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w, h)
    }

    private fun cangjieKey(c: Char): KeyDef {
        val rad = CangjieDictionary.RADICAL_MAP[c] ?: c.toString()
        val eng = c.toString() // Lowercase matching reference screenshot!
        return when (keycapLayout) {
            KeycapLayout.RADICAL_PRIMARY -> KeyDef(label = rad, output = c.toString(), subLabel = eng)
            KeycapLayout.ENGLISH_PRIMARY -> KeyDef(label = eng.uppercase(), output = c.toString(), subLabel = rad)
            KeycapLayout.RADICAL_ONLY -> KeyDef(label = rad, output = c.toString(), subLabel = null)
        }
    }

    private fun numberRow(): List<KeyDef> =
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map {
            KeyDef(label = it, output = it, kind = KeyKind.NORMAL, isDigitRow = true)
        }

    private fun buildRows(): List<List<KeyDef>> {
        if (mode == InputMode.NUMBER) {
            // Pure phone / numeric fields show big calculator keypad
            if (isNumericField && !showSymbolSubpage) {
                return listOf(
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
                        KeyDef("*", output = "*", kind = KeyKind.SPECIAL, weight = 0.85f),
                        KeyDef("7", weight = 1.15f),
                        KeyDef("8", weight = 1.15f),
                        KeyDef("9", weight = 1.15f),
                        KeyDef("", kind = KeyKind.BACKSPACE, weight = 0.85f)
                    ),
                    listOf(
                        KeyDef("=\\<", kind = KeyKind.SYMBOL_TOGGLE, weight = 0.85f),
                        KeyDef("#", kind = KeyKind.SPECIAL, weight = 1.15f),
                        KeyDef("0", weight = 1.15f),
                        KeyDef(".", weight = 1.15f),
                        KeyDef("=", kind = KeyKind.SPECIAL, weight = 0.85f)
                    )
                )
            }

            // Native Gboard English ?123 and =\< ASCII symbol pages
            if (symbolContextIsEnglish) {
                return if (!showSymbolSubpage) {
                    listOf(
                        numberRow(),
                        listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/").map { KeyDef(it) },
                        listOf(
                            KeyDef("=\\<", kind = KeyKind.SYMBOL_TOGGLE, weight = 1.48f),
                            KeyDef("*"), KeyDef("\""), KeyDef("'"), KeyDef(":"), KeyDef(";"), KeyDef("!"), KeyDef("?"),
                            KeyDef("", kind = KeyKind.BACKSPACE, weight = 1.48f)
                        )
                    )
                } else {
                    listOf(
                        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ").map { KeyDef(it) },
                        listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { KeyDef(it) },
                        listOf(
                            KeyDef("?123", kind = KeyKind.SYMBOL_TOGGLE, weight = 1.48f),
                            KeyDef("%"), KeyDef("©"), KeyDef("®"), KeyDef("™"), KeyDef("✓"), KeyDef("["), KeyDef("]"),
                            KeyDef("", kind = KeyKind.BACKSPACE, weight = 1.48f)
                        )
                    )
                }
            }

            // Chinese (Cangjie) ?123 and =\< fullwidth/Hong Kong symbol pages
            return if (!showSymbolSubpage) {
                listOf(
                    numberRow(),
                    listOf("@", "#", "$", "%", "&", "-", "+", "（", "）", "/").map { KeyDef(it) },
                    listOf(
                        KeyDef("=\\<", kind = KeyKind.SYMBOL_TOGGLE, weight = 1.48f),
                        KeyDef("、"), KeyDef("："), KeyDef("；"), KeyDef("「"), KeyDef("」"), KeyDef("？"), KeyDef("！"),
                        KeyDef("", kind = KeyKind.BACKSPACE, weight = 1.48f)
                    )
                )
            } else {
                listOf(
                    listOf("～", "·", "『", "』", "《", "》", "【", "】", "……", "——").map { KeyDef(it) },
                    listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { KeyDef(it) },
                    listOf(
                        KeyDef("?123", kind = KeyKind.SYMBOL_TOGGLE, weight = 1.48f),
                        KeyDef("*"), KeyDef("\""), KeyDef("'"), KeyDef("_"), KeyDef("×"), KeyDef("÷"), KeyDef("~"),
                        KeyDef("", kind = KeyKind.BACKSPACE, weight = 1.48f)
                    )
                )
            }
        }

        val optionalDigit = if (showNumberRow) listOf(numberRow()) else emptyList()

        return when (mode) {
            InputMode.CANGJIE -> optionalDigit + listOf(
                listOf('q', 'w', 'e', 'r', 't', 'y', 'u', 'i', 'o', 'p').map(::cangjieKey),
                listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.5f)) +
                    listOf('a', 's', 'd', 'f', 'g', 'h', 'j', 'k', 'l').map(::cangjieKey) +
                    listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.5f)),
                listOf(
                    KeyDef("", kind = KeyKind.SHIFT, weight = 1.48f)
                ) + listOf('z', 'x', 'c', 'v', 'b', 'n', 'm').map(::cangjieKey) + listOf(
                    KeyDef("", kind = KeyKind.BACKSPACE, weight = 1.48f)
                )
            )

            InputMode.ENGLISH -> {
                val up = shiftState > 0
                fun ch(c: String) = KeyDef(if (up) c.uppercase() else c, if (up) c.uppercase() else c)
                optionalDigit + listOf(
                    listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map(::ch),
                    listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.5f)) +
                        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map(::ch) +
                        listOf(KeyDef("", kind = KeyKind.SPACER, weight = 0.5f)),
                    listOf(KeyDef("", kind = KeyKind.SHIFT, weight = 1.48f)) +
                        listOf("z", "x", "c", "v", "b", "n", "m").map(::ch) +
                        listOf(KeyDef("", kind = KeyKind.BACKSPACE, weight = 1.48f))
                )
            }

            InputMode.NUMBER -> emptyList()
        }
    }

    private fun layoutKeys(w: Int, h: Int) {
        laidOutKeys.clear()
        if (w <= 0 || h <= 0) return

        val rows = buildRows()
        val rowCount = rows.size
        val hGap = 5f * density
        val vGap = 7.5f * density
        val padH = 4f * density
        val padV = 4f * density

        val usableH = h - padV * 2 - vGap * (rowCount - 1)
        val rowHeight = usableH / rowCount
        var top = padV

        for (row in rows) {
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val availW = w - padH * 2
            var cursorX = padH
            for (k in row) {
                val kw = availW * (k.weight / totalWeight)
                if (k.kind != KeyKind.SPACER) {
                    val rect = RectF(cursorX + hGap / 2f, top, cursorX + kw - hGap / 2f, top + rowHeight)
                    laidOutKeys.add(LaidOutKey(k, rect))
                }
                cursorX += kw
            }
            top += rowHeight + vGap
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        shadowPaint.color = palette.shadow
        val corner = 7.5f * density
        val isNumpad = mode == InputMode.NUMBER && isNumericField && !showSymbolSubpage

        for (item in laidOutKeys) {
            val isPressed = activePointers.values.contains(item)
            val def = item.def
            val r = item.bounds

            // Pure white keys for BOTH number row & letter rows (exact screenshot match!)
            val bgColor = when {
                def.kind == KeyKind.SHIFT && shiftState > 0 && mode == InputMode.ENGLISH ->
                    if (isPressed) palette.accentPressed else palette.accentBg
                def.kind == KeyKind.NORMAL ->
                    if (isPressed) palette.keyPressed else palette.keyBg
                else ->
                    if (isPressed) palette.specialPressed else palette.specialBg
            }

            val keyCorner = if (isNumpad && def.kind == KeyKind.NORMAL) {
                (r.height() * 0.42f).coerceAtMost(24f * density)
            } else {
                corner
            }

            if (palette.shadow != 0 && def.kind == KeyKind.NORMAL) {
                canvas.drawRoundRect(
                    r.left, r.top + 1.0f * density, r.right, r.bottom + 1.0f * density,
                    keyCorner, keyCorner, shadowPaint
                )
            }
            keyPaint.color = bgColor
            canvas.drawRoundRect(r, keyCorner, keyCorner, keyPaint)

            // Draw crisp outlined vector icons for Shift & Backspace
            if (def.kind == KeyKind.SHIFT) {
                shiftIcon?.let { d ->
                    val iconTint = if (shiftState > 0 && mode == InputMode.ENGLISH) palette.accentText else palette.keyText
                    DrawableCompat.setTint(d, iconTint)
                    val s = (22f * density * fontScale.coerceAtMost(1.15f)).toInt()
                    val cx = r.centerX().toInt()
                    val cy = r.centerY().toInt()
                    d.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
                    d.draw(canvas)
                }
                continue
            }

            if (def.kind == KeyKind.BACKSPACE) {
                backspaceIcon?.let { d ->
                    DrawableCompat.setTint(d, palette.keyText)
                    val s = (23f * density * fontScale.coerceAtMost(1.15f)).toInt()
                    val cx = r.centerX().toInt()
                    val cy = r.centerY().toInt()
                    d.setBounds(cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2)
                    d.draw(canvas)
                }
                continue
            }

            mainTextPaint.color = palette.keyText
            mainTextPaint.isFakeBoldText = isNumpad && def.kind == KeyKind.NORMAL

            val textSizeSp = when {
                def.isDigitRow -> 21f
                isNumpad && def.kind == KeyKind.NORMAL -> 22f
                def.label.length >= 2 && def.kind != KeyKind.NORMAL -> 13f
                def.label.length >= 2 -> 15f
                mode == InputMode.CANGJIE && def.kind == KeyKind.NORMAL && keycapLayout == KeycapLayout.RADICAL_ONLY -> 21f
                mode == InputMode.CANGJIE && def.kind == KeyKind.NORMAL -> 18f
                else -> 21f
            }
            mainTextPaint.textSize = sp(textSizeSp * fontScale)
            val fm = mainTextPaint.fontMetrics
            val yOffset = if (mode == InputMode.CANGJIE && def.subLabel != null) 2.5f * density else 0f
            val xOffset = if (mode == InputMode.CANGJIE && def.subLabel != null) -1.5f * density else 0f
            val baseline = r.centerY() + yOffset - (fm.ascent + fm.descent) / 2f
            canvas.drawText(def.label, r.centerX() + xOffset, baseline, mainTextPaint)

            if (def.subLabel != null) {
                subTextPaint.color = palette.subText
                subTextPaint.textSize = sp(10.5f * fontScale.coerceAtMost(1.2f))
                canvas.drawText(
                    def.subLabel,
                    r.right - 3.5f * density,
                    r.top + 11.5f * density * fontScale.coerceAtMost(1.12f),
                    subTextPaint
                )
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val x = event.getX(idx)
                val y = event.getY(idx)
                val hit = findNearestKey(x, y)

                if (hit != null) {
                    // Gboard-style fast two-thumb rollover: commit any earlier held text key immediately
                    // so rapid alternating thumbs ALWAYS land in exact press order with zero dropped keys!
                    if (hit.def.kind == KeyKind.NORMAL || hit.def.kind == KeyKind.SPECIAL) {
                        val toCommit = activePointers.entries.filter {
                            it.key != pid && (it.value.def.kind == KeyKind.NORMAL || it.value.def.kind == KeyKind.SPECIAL)
                        }
                        for ((oldPid, oldKey) in toCommit) {
                            activePointers.remove(oldPid)
                            listener?.onKeyText(oldKey.def.output)
                        }
                    }

                    activePointers[pid] = hit
                    listener?.onHaptic(strong = false)

                    when (hit.def.kind) {
                        KeyKind.BACKSPACE -> {
                            backspacePointerId = pid
                            backspaceStartX = x
                            backspaceSlideSteps = 0
                            listener?.onBackspace()
                            repeatHandler.removeCallbacks(repeatBackspace)
                            repeatHandler.postDelayed(repeatBackspace, 380L)
                        }
                        KeyKind.SHIFT -> {
                            shiftPointerId = pid
                            shiftLongPressed = false
                            repeatHandler.removeCallbacks(shiftLongPressRunnable)
                            repeatHandler.postDelayed(shiftLongPressRunnable, 480L)
                        }
                        KeyKind.NORMAL -> showPopup(hit)
                        else -> Unit
                    }
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                var changed = false
                for (i in 0 until event.pointerCount) {
                    val pid = event.getPointerId(i)
                    val x = event.getX(i)
                    val y = event.getY(i)

                    // Gboard Backspace slide-left whole-word delete!
                    if (pid == backspacePointerId) {
                        val slideLeftPx = backspaceStartX - x
                        val triggerPx = 28f * density
                        val stepPx = 24f * density
                        if (slideLeftPx >= triggerPx) {
                            repeatHandler.removeCallbacks(repeatBackspace)
                            val targetSteps = ((slideLeftPx - triggerPx) / stepPx).toInt() + 1
                            while (backspaceSlideSteps < targetSteps) {
                                backspaceSlideSteps++
                                listener?.onBackspaceSlideWordDelete()
                                listener?.onHaptic(strong = true)
                            }
                        }
                        continue
                    }

                    val prev = activePointers[pid] ?: continue
                    val hit = findNearestKey(x, y)
                    if (hit != prev) {
                        if (pid == shiftPointerId) repeatHandler.removeCallbacks(shiftLongPressRunnable)
                        if (hit != null) {
                            activePointers[pid] = hit
                            if (hit.def.kind == KeyKind.NORMAL) showPopup(hit) else dismissPopup()
                        } else {
                            activePointers.remove(pid)
                            dismissPopup()
                        }
                        changed = true
                    }
                }
                if (changed) invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                val idx = event.actionIndex
                val pid = event.getPointerId(idx)
                val released = activePointers.remove(pid)

                if (pid == backspacePointerId) {
                    repeatHandler.removeCallbacks(repeatBackspace)
                    backspacePointerId = -1
                    backspaceSlideSteps = 0
                }
                if (pid == shiftPointerId) {
                    repeatHandler.removeCallbacks(shiftLongPressRunnable)
                    shiftPointerId = -1
                }
                if (activePointers.isEmpty()) {
                    dismissPopup()
                }
                if (released != null) {
                    when (released.def.kind) {
                        KeyKind.NORMAL, KeyKind.SPECIAL -> listener?.onKeyText(released.def.output)
                        KeyKind.SHIFT -> {
                            if (!shiftLongPressed) {
                                val now = System.currentTimeMillis()
                                val isDouble = (now - lastShiftTapMs) < 350L
                                lastShiftTapMs = now
                                listener?.onShiftToggle(isDouble)
                            }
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
                repeatHandler.removeCallbacks(shiftLongPressRunnable)
                dismissPopup()
                activePointers.clear()
                backspacePointerId = -1
                backspaceSlideSteps = 0
                shiftPointerId = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findNearestKey(x: Float, y: Float): LaidOutKey? {
        laidOutKeys.firstOrNull { it.bounds.contains(x, y) }?.let { return it }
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
                elevation = 8f * density
            }
            popupText = tv
            popupWindow = PopupWindow(tv, (48f * density).toInt(), (54f * density).toInt(), false).apply {
                isTouchable = false
                isClippingEnabled = false
            }
        }
        val pw = popupWindow ?: return
        popupText?.apply {
            text = key.def.label
            setTextColor(palette.keyText)
            background = GradientDrawable().apply {
                setColor(palette.popupBg)
                cornerRadius = 14f * density
            }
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
        repeatHandler.removeCallbacks(shiftLongPressRunnable)
        dismissPopup()
    }
}
