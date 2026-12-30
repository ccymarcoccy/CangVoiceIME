package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView

/**
 * Gboard-style floating quick punctuation bar shown when long-pressing the period key (。 / .).
 */
class QuickPunctuationPopup(private val context: Context) {

    private var popup: PopupWindow? = null

    fun show(
        anchor: View,
        palette: KeyboardPalette,
        isEnglish: Boolean,
        onPick: (String) -> Unit
    ) {
        dismiss()
        val d = context.resources.displayMetrics.density
        val symbols = if (isEnglish) EN_SYMBOLS else CN_SYMBOLS

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.popupBg)
                cornerRadius = 18f * d
                setStroke((1f * d).toInt().coerceAtLeast(1), palette.divider)
            }
            elevation = 8f * d
            val pH = (6 * d).toInt()
            val pV = (4 * d).toInt()
            setPadding(pH, pV, pH, pV)
        }

        symbols.forEach { sym ->
            val tv = TextView(context).apply {
                text = sym
                textSize = 18f
                gravity = Gravity.CENTER
                setTextColor(palette.keyText)
                layoutParams = LinearLayout.LayoutParams((36 * d).toInt(), (38 * d).toInt())
                setOnClickListener {
                    dismiss()
                    onPick(sym)
                }
            }
            row.addView(tv)
        }

        row.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        val pw = PopupWindow(
            row,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
        }
        val xOff = anchor.width - row.measuredWidth
        val yOff = -(anchor.height + row.measuredHeight + (8 * d).toInt())
        pw.showAsDropDown(anchor, xOff, yOff)
        popup = pw
    }

    fun dismiss() {
        try {
            popup?.dismiss()
        } catch (_: Exception) {
        }
        popup = null
    }

    companion object {
        private val CN_SYMBOLS = listOf("？", "！", "，", "、", "：", "；", "「", "」", "…")
        private val EN_SYMBOLS = listOf("?", "!", ",", "'", "\"", "-", "@", "#", "/")
    }
}
