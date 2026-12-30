package com.cangvoice.ime.ime

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.cangvoice.ime.data.PrefsManager
import kotlin.math.roundToInt

/**
 * Gboard-style live direct-drag resize overlay drawn ON TOP of the live keyboard.
 * - Drag TOP bar up/down  -> height (75%..140%)
 * - Drag BOTTOM bar up/down -> bottom lift (0..80 dp)
 * - Drag LEFT/RIGHT edge  -> width (80%..100%) & alignment
 * Uses raw screen coordinates (rawX/rawY) so the frame never oscillates while resizing.
 */
class ResizePanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onSizingChanged()
        fun onCloseResizePanel()
    }

    var listener: Listener? = null
    private var prefs: PrefsManager? = null

    private val density = resources.displayMetrics.density
    private val screenWidth = resources.displayMetrics.widthPixels

    private var accentColor: Int = Color.parseColor("#1A73E8")
    private var surfaceFillColor: Int = Color.parseColor("#141A73E8")
    private var pillBgColor: Int = Color.parseColor("#E6FFFFFF")
    private var pillTextColor: Int = Color.parseColor("#1F1F1F")
    private var accentTextColor: Int = Color.WHITE

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val frameRect = RectF()

    private enum class DragEdge { NONE, TOP, BOTTOM, LEFT, RIGHT }
    private var activeEdge = DragEdge.NONE
    private var startRawX = 0f
    private var startRawY = 0f
    private var startHeightPct = 100
    private var startWidthPct = 100
    private var startBottomDp = 6

    private val tvReadout: TextView
    private val btnReset: TextView
    private val btnDone: TextView
    private val controlBar: LinearLayout

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true

        // Compact floating control pill right in the center of the live keyboard
        controlBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            elevation = 6f * density
            val pH = (12 * density).toInt()
            val pV = (8 * density).toInt()
            setPadding(pH, pV, pH, pV)
        }

        tvReadout = TextView(context).apply {
            text = "上下拖拉藍框"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setPadding(0, 0, (10 * density).toInt(), 0)
        }
        controlBar.addView(tvReadout)

        btnReset = TextView(context).apply {
            text = "↺ 重設"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
            setOnClickListener {
                val p = prefs ?: return@setOnClickListener
                p.keyboardHeightPercent = PrefsManager.DEFAULT_HEIGHT_PERCENT
                p.keyboardWidthPercent = 100
                p.keyboardAlign = 1
                p.bottomPaddingDp = 6
                updateReadout()
                listener?.onSizingChanged()
                invalidate()
            }
        }
        controlBar.addView(btnReset)

        btnDone = TextView(context).apply {
            text = "✓ 完成"
            textSize = 12.5f
            paint.isFakeBoldText = true
            setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
            setOnClickListener { listener?.onCloseResizePanel() }
        }
        controlBar.addView(btnDone, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = (6 * density).toInt()
        })

        addView(
            controlBar,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )
        applyVisualStyles()
    }

    fun bind(prefsManager: PrefsManager) {
        prefs = prefsManager
        syncFromPrefs()
    }

    fun syncFromPrefs() {
        updateReadout()
        invalidate()
    }

    fun applyPalette(palette: KeyboardPalette) {
        // Use a crisp Gboard-blue accent on system light, or theme accent on custom themes
        accentColor = palette.accentBg
        accentTextColor = palette.accentText
        surfaceFillColor = Color.argb(
            24,
            Color.red(accentColor),
            Color.green(accentColor),
            Color.blue(accentColor)
        )
        pillBgColor = Color.argb(
            236,
            Color.red(palette.popupBg),
            Color.green(palette.popupBg),
            Color.blue(palette.popupBg)
        )
        pillTextColor = palette.keyText
        applyVisualStyles()
        invalidate()
    }

    private fun applyVisualStyles() {
        borderPaint.color = accentColor
        fillPaint.color = surfaceFillColor
        handlePaint.color = accentColor
        dotPaint.color = accentColor

        controlBar.background = GradientDrawable().apply {
            setColor(pillBgColor)
            cornerRadius = 24f * density
            setStroke((1.5f * density).toInt(), accentColor)
        }
        tvReadout.setTextColor(pillTextColor)
        btnReset.setTextColor(accentColor)
        btnDone.setTextColor(accentTextColor)
        btnDone.background = GradientDrawable().apply {
            setColor(accentColor)
            cornerRadius = 18f * density
        }
    }

    private fun updateReadout() {
        val p = prefs ?: return
        tvReadout.text = if (p.keyboardWidthPercent < 100) {
            "高 ${p.keyboardHeightPercent}% · 闊 ${p.keyboardWidthPercent}% · 底 ${p.bottomPaddingDp}dp"
        } else {
            "高度 ${p.keyboardHeightPercent}% · 底部 ${p.bottomPaddingDp}dp"
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val inset = 2f * density
        val radius = 12f * density
        frameRect.set(inset, inset, width - inset, height - inset)

        // Subtle translucent scrim + crisp rounded border framing the live keyboard
        canvas.drawRoundRect(frameRect, radius, radius, fillPaint)
        canvas.drawRoundRect(frameRect, radius, radius, borderPaint)

        // 4 corner circular dots (classic Gboard resize frame)
        val dotR = 5f * density
        canvas.drawCircle(frameRect.left + dotR, frameRect.top + dotR, dotR, dotPaint)
        canvas.drawCircle(frameRect.right - dotR, frameRect.top + dotR, dotR, dotPaint)
        canvas.drawCircle(frameRect.left + dotR, frameRect.bottom - dotR, dotR, dotPaint)
        canvas.drawCircle(frameRect.right - dotR, frameRect.bottom - dotR, dotR, dotPaint)

        // Top & bottom drag pill handles
        val pillW = 54f * density
        val pillH = 6f * density
        val cx = width / 2f
        val topRect = RectF(cx - pillW / 2f, inset + 2f * density, cx + pillW / 2f, inset + 2f * density + pillH)
        val botRect = RectF(cx - pillW / 2f, height - inset - 2f * density - pillH, cx + pillW / 2f, height - inset - 2f * density)
        canvas.drawRoundRect(topRect, pillH / 2f, pillH / 2f, handlePaint)
        canvas.drawRoundRect(botRect, pillH / 2f, pillH / 2f, handlePaint)

        // Left & right edge drag pill handles
        val cy = height / 2f
        val vPillW = 5f * density
        val vPillH = 40f * density
        val leftRect = RectF(inset + 2f * density, cy - vPillH / 2f, inset + 2f * density + vPillW, cy + vPillH / 2f)
        val rightRect = RectF(width - inset - 2f * density - vPillW, cy - vPillH / 2f, width - inset - 2f * density, cy + vPillH / 2f)
        canvas.drawRoundRect(leftRect, vPillW / 2f, vPillW / 2f, handlePaint)
        canvas.drawRoundRect(rightRect, vPillW / 2f, vPillW / 2f, handlePaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val p = prefs ?: return false
        val edgeBandY = 44f * density
        val edgeBandX = 36f * density

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val x = event.x
                val y = event.y
                activeEdge = when {
                    y <= edgeBandY -> DragEdge.TOP
                    y >= height - edgeBandY -> DragEdge.BOTTOM
                    x <= edgeBandX -> DragEdge.LEFT
                    x >= width - edgeBandX -> DragEdge.RIGHT
                    // Fallback: anywhere above/below center bar lets users drag top/bottom smoothly!
                    y < height / 2f -> DragEdge.TOP
                    else -> DragEdge.BOTTOM
                }
                startRawX = event.rawX
                startRawY = event.rawY
                startHeightPct = p.keyboardHeightPercent
                startWidthPct = p.keyboardWidthPercent
                startBottomDp = p.bottomPaddingDp
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - startRawY
                val dx = event.rawX - startRawX
                when (activeEdge) {
                    DragEdge.TOP -> {
                        // Drag UP (negative dy) increases keyboard height smoothly
                        val basePx = (if (p.showNumberRow) 216f else 172f) * density
                        val deltaPct = (-dy / basePx * 100f).roundToInt()
                        val nextPct = (startHeightPct + deltaPct).coerceIn(
                            PrefsManager.MIN_HEIGHT_PERCENT,
                            PrefsManager.MAX_HEIGHT_PERCENT
                        )
                        if (nextPct != p.keyboardHeightPercent) {
                            p.keyboardHeightPercent = nextPct
                            updateReadout()
                            listener?.onSizingChanged()
                        }
                    }
                    DragEdge.BOTTOM -> {
                        // Drag UP (negative dy) lifts keyboard up from screen bottom
                        val deltaDp = (-dy / density).roundToInt()
                        val nextDp = (startBottomDp + deltaDp).coerceIn(0, 80)
                        if (nextDp != p.bottomPaddingDp) {
                            p.bottomPaddingDp = nextDp
                            updateReadout()
                            listener?.onSizingChanged()
                        }
                    }
                    DragEdge.LEFT -> {
                        // Drag RIGHT (positive dx) narrows & aligns right
                        val deltaPct = (-dx / screenWidth * 100f * 1.4f).roundToInt()
                        val nextPct = (startWidthPct + deltaPct).coerceIn(80, 100)
                        if (nextPct != p.keyboardWidthPercent) {
                            p.keyboardWidthPercent = nextPct
                            if (nextPct < 100 && p.keyboardAlign == 1 && dx > 20 * density) {
                                p.keyboardAlign = 2
                            }
                            updateReadout()
                            listener?.onSizingChanged()
                        }
                    }
                    DragEdge.RIGHT -> {
                        // Drag LEFT (negative dx) narrows & aligns left
                        val deltaPct = (dx / screenWidth * 100f * 1.4f).roundToInt()
                        val nextPct = (startWidthPct + deltaPct).coerceIn(80, 100)
                        if (nextPct != p.keyboardWidthPercent) {
                            p.keyboardWidthPercent = nextPct
                            if (nextPct < 100 && p.keyboardAlign == 1 && dx < -20 * density) {
                                p.keyboardAlign = 0
                            }
                            updateReadout()
                            listener?.onSizingChanged()
                        }
                    }
                    DragEdge.NONE -> Unit
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                activeEdge = DragEdge.NONE
                parent?.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // Always let clicks inside the floating center pill reach 重設 / 完成
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val l = controlBar.left
            val t = controlBar.top
            val r = controlBar.right
            val b = controlBar.bottom
            if (ev.x >= l && ev.x <= r && ev.y >= t && ev.y <= b) {
                return false
            }
        }
        return super.onInterceptTouchEvent(ev)
    }
}
