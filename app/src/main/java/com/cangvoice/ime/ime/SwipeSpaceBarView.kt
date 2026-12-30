package com.cangvoice.ime.ime

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.cangvoice.ime.model.InputMode
import kotlin.math.abs

/**
 * Custom spacebar implementing the core gesture design:
 * - Tap: commit space (or first candidate in Cangjie)
 * - Short horizontal swipe (left/right): cycle input mode (倉頡 <-> EN <-> 123)
 * - Long-press (500ms) + drag left/right: smoothly move editor cursor
 */
class SwipeSpaceBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onSpaceTap()
        fun onModeSwipe(direction: Int) // +1 right (next), -1 left (prev)
        fun onCursorMove(step: Int)     // +1 right, -1 left
        fun onHaptic(strong: Boolean)
    }

    var listener: Listener? = null

    private var palette: KeyboardPalette = KeyboardPalette.resolve(context, KeyboardTheme.SYSTEM)
    private var currentMode: InputMode = InputMode.CANGJIE
    private var labelOverride: String? = null
    private var isPressedState = false
    private var isCursorMode = false
    private var modeSwitchedInGesture = false

    private var downX = 0f
    private var lastCursorX = 0f
    private var dragOffsetX = 0f

    private val density = resources.displayMetrics.density
    private val swipeThresholdPx = 38f * density
    private val cursorStepPx = 14f * density
    private val longPressMs = 500L

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val chevronPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private val pillRect = RectF()

    private var pillFlash = 0f
    private var flashAnimator: ValueAnimator? = null

    private val handler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        if (isPressedState && !modeSwitchedInGesture && abs(dragOffsetX) < swipeThresholdPx * 0.6f) {
            isCursorMode = true
            lastCursorX = downX + dragOffsetX
            listener?.onHaptic(strong = true)
            invalidate()
        }
    }

    fun applyPalette(newPalette: KeyboardPalette) {
        palette = newPalette
        invalidate()
    }

    fun setMode(mode: InputMode, animate: Boolean = false) {
        val changed = currentMode != mode
        currentMode = mode
        if (animate && changed) {
            triggerFlash()
        }
        invalidate()
    }

    fun setLabelOverride(label: String?) {
        labelOverride = label
        invalidate()
    }

    private fun triggerFlash() {
        flashAnimator?.cancel()
        flashAnimator = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                pillFlash = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                isPressedState = true
                isCursorMode = false
                modeSwitchedInGesture = false
                downX = event.x
                lastCursorX = event.x
                dragOffsetX = 0f
                handler.removeCallbacks(longPressRunnable)
                handler.postDelayed(longPressRunnable, longPressMs)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                dragOffsetX = dx

                if (isCursorMode) {
                    val deltaFromLast = event.x - lastCursorX
                    val steps = (deltaFromLast / cursorStepPx).toInt()
                    if (steps != 0) {
                        lastCursorX += steps * cursorStepPx
                        listener?.onCursorMove(steps)
                        listener?.onHaptic(strong = false)
                    }
                    invalidate()
                    return true
                }

                if (!modeSwitchedInGesture && abs(dx) >= swipeThresholdPx) {
                    handler.removeCallbacks(longPressRunnable)
                    modeSwitchedInGesture = true
                    val dir = if (dx > 0) 1 else -1
                    listener?.onModeSwipe(dir)
                    listener?.onHaptic(strong = true)
                    triggerFlash()
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                if (!isCursorMode && !modeSwitchedInGesture) {
                    listener?.onHaptic(strong = false)
                    listener?.onSpaceTap()
                }
                resetGesture()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                resetGesture()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun resetGesture() {
        isPressedState = false
        isCursorMode = false
        modeSwitchedInGesture = false
        dragOffsetX = 0f
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val padH = 3f * density
        val padV = 4f * density
        val corner = 8.5f * density

        val keyColor = when {
            isCursorMode -> palette.pillBg
            isPressedState -> palette.keyPressed
            else -> palette.spaceBg
        }
        shadowPaint.color = palette.shadow
        bgPaint.color = keyColor

        if (palette.shadow != 0) {
            rect.set(padH, padV + 1.1f * density, width - padH, height - padV + 1.1f * density)
            canvas.drawRoundRect(rect, corner, corner, shadowPaint)
        }

        rect.set(padH, padV, width - padH, height - padV)
        canvas.drawRoundRect(rect, corner, corner, bgPaint)

        val centerY = rect.centerY()
        val centerX = rect.centerX()

        val visualShift = if (!isCursorMode && !modeSwitchedInGesture) {
            (dragOffsetX * 0.25f).coerceIn(-18f * density, 18f * density)
        } else 0f

        val label = when {
            isCursorMode -> "⇆  移動游標"
            labelOverride != null -> labelOverride!!
            else -> currentMode.badgeLabel
        }

        textPaint.textSize = sp(if (isCursorMode) 13.5f else 14f)
        val textMetrics = textPaint.fontMetrics
        val baseline = centerY - (textMetrics.ascent + textMetrics.descent) / 2f

        val pillHalfW = (textPaint.measureText(label) / 2f + 16f * density).coerceAtLeast(38f * density)
        val pillHalfH = (rect.height() * 0.34f).coerceAtMost(15f * density)
        pillRect.set(
            centerX + visualShift - pillHalfW,
            centerY - pillHalfH,
            centerX + visualShift + pillHalfW,
            centerY + pillHalfH
        )

        if (!isCursorMode) {
            pillPaint.color = blendColors(palette.pillBg, palette.accentBg, pillFlash * 0.65f)
            canvas.drawRoundRect(pillRect, pillHalfH, pillHalfH, pillPaint)
        }

        textPaint.color = palette.pillText
        canvas.drawText(label, centerX + visualShift, baseline, textPaint)

        if (!isCursorMode) {
            chevronPaint.textSize = sp(16f)
            chevronPaint.color = palette.subText
            chevronPaint.alpha = 155
            val cMetrics = chevronPaint.fontMetrics
            val cBase = centerY - (cMetrics.ascent + cMetrics.descent) / 2f
            canvas.drawText("‹", rect.left + 16f * density, cBase, chevronPaint)
            canvas.drawText("›", rect.right - 16f * density, cBase, chevronPaint)
        }
    }

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val r = ratio.coerceIn(0f, 1f)
        val inv = 1f - r
        val a = ((c1 ushr 24 and 0xff) * inv + (c2 ushr 24 and 0xff) * r).toInt()
        val red = ((c1 ushr 16 and 0xff) * inv + (c2 ushr 16 and 0xff) * r).toInt()
        val green = ((c1 ushr 8 and 0xff) * inv + (c2 ushr 8 and 0xff) * r).toInt()
        val blue = ((c1 and 0xff) * inv + (c2 and 0xff) * r).toInt()
        return (a shl 24) or (red shl 16) or (green shl 8) or blue
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacks(longPressRunnable)
        flashAnimator?.cancel()
    }
}
