package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R
import com.cangvoice.ime.data.PrefsManager

/**
 * In-keyboard live sizing & vertical position adjuster so users can tweak
 * height, key font size, width, left/center/right alignment, and bottom lift
 * directly from the toolbar without leaving their current app.
 */
class ResizePanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onSizingChanged()
        fun onCloseResizePanel()
    }

    var listener: Listener? = null
    private var prefs: PrefsManager? = null

    private val density = resources.displayMetrics.density

    private val lblHeight: TextView
    private val sbHeight: SeekBar
    private val lblFont: TextView
    private val sbFont: SeekBar
    private val lblWidth: TextView
    private val sbWidth: SeekBar
    private val lblBottom: TextView
    private val sbBottom: SeekBar
    private val alignButtons = mutableListOf<TextView>()

    init {
        orientation = VERTICAL
        setBackgroundColor(ContextCompat.getColor(context, R.color.kb_voice_bg))
        val pH = (12 * density).toInt()
        val pV = (8 * density).toInt()
        setPadding(pH, pV, pH, pV)

        // Header row
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "調校鍵盤大細 / 高低"
            textSize = 14f
            paint.isFakeBoldText = true
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
        }
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val resetBtn = TextView(context).apply {
            text = "重設"
            textSize = 12.5f
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_accent_bg))
            setPadding((8 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            setOnClickListener {
                val p = prefs ?: return@setOnClickListener
                p.keyboardHeightPercent = 100
                p.keyFontScalePercent = 100
                p.keyboardWidthPercent = 100
                p.keyboardAlign = 1
                p.bottomPaddingDp = 6
                syncFromPrefs()
                listener?.onSizingChanged()
            }
        }
        header.addView(resetBtn)

        val doneBtn = TextView(context).apply {
            text = "完成"
            textSize = 13f
            paint.isFakeBoldText = true
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_accent_text))
            background = roundBg(R.color.kb_key_accent_bg, 8f)
            setPadding((12 * density).toInt(), (5 * density).toInt(), (12 * density).toInt(), (5 * density).toInt())
            setOnClickListener { listener?.onCloseResizePanel() }
        }
        header.addView(doneBtn)
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Sliders
        val hRow = createSliderRow("高度：100%", 65) { progress, fromUser ->
            val pct = 75 + progress
            updateLabel(0, "高度：$pct%")
            if (fromUser) {
                prefs?.keyboardHeightPercent = pct
                listener?.onSizingChanged()
            }
        }
        lblHeight = hRow.first; sbHeight = hRow.second

        val fRow = createSliderRow("字體大細：100%", 55) { progress, fromUser ->
            val pct = 80 + progress
            updateLabel(1, "字體大細：$pct%")
            if (fromUser) {
                prefs?.keyFontScalePercent = pct
                listener?.onSizingChanged()
            }
        }
        lblFont = fRow.first; sbFont = fRow.second

        val wRow = createSliderRow("闊度：100%", 20) { progress, fromUser ->
            val pct = 80 + progress
            updateLabel(2, "闊度：$pct%")
            if (fromUser) {
                prefs?.keyboardWidthPercent = pct
                listener?.onSizingChanged()
            }
        }
        lblWidth = wRow.first; sbWidth = wRow.second

        val bRow = createSliderRow("底部高低：6 dp", 80) { progress, fromUser ->
            updateLabel(3, "底部高低：$progress dp")
            if (fromUser) {
                prefs?.bottomPaddingDp = progress
                listener?.onSizingChanged()
            }
        }
        lblBottom = bRow.first; sbBottom = bRow.second

        // Alignment row (when width < 100%)
        val alignRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * density).toInt(), 0, 0)
        }
        val alignTitle = TextView(context).apply {
            text = "對齊（窄闊度）"
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_subtext))
        }
        alignRow.addView(alignTitle, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        listOf("靠左", "置中", "靠右").forEachIndexed { idx, label ->
            val btn = TextView(context).apply {
                text = label
                textSize = 12f
                gravity = Gravity.CENTER
                setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
                setOnClickListener {
                    prefs?.keyboardAlign = idx
                    refreshAlignButtons()
                    listener?.onSizingChanged()
                }
            }
            alignButtons.add(btn)
            alignRow.addView(btn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = (6 * density).toInt()
            })
        }
        addView(alignRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun updateLabel(index: Int, text: String) {
        when (index) {
            0 -> lblHeight.text = text
            1 -> lblFont.text = text
            2 -> lblWidth.text = text
            3 -> lblBottom.text = text
        }
    }

    private fun createSliderRow(
        initialLabel: String,
        max: Int,
        onChange: (Int, Boolean) -> Unit
    ): Pair<TextView, SeekBar> {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (3 * density).toInt(), 0, (1 * density).toInt())
        }
        val label = TextView(context).apply {
            text = initialLabel
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
        }
        val sb = SeekBar(context).apply {
            this.max = max
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    onChange(progress, fromUser)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        row.addView(label, LayoutParams((108 * density).toInt(), LayoutParams.WRAP_CONTENT))
        row.addView(sb, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        return label to sb
    }

    fun bind(prefsManager: PrefsManager) {
        prefs = prefsManager
        syncFromPrefs()
    }

    fun syncFromPrefs() {
        val p = prefs ?: return
        sbHeight.progress = p.keyboardHeightPercent - 75
        lblHeight.text = "高度：${p.keyboardHeightPercent}%"
        sbFont.progress = p.keyFontScalePercent - 80
        lblFont.text = "字體大細：${p.keyFontScalePercent}%"
        sbWidth.progress = p.keyboardWidthPercent - 80
        lblWidth.text = "闊度：${p.keyboardWidthPercent}%"
        sbBottom.progress = p.bottomPaddingDp
        lblBottom.text = "底部高低：${p.bottomPaddingDp} dp"
        refreshAlignButtons()
    }

    private fun refreshAlignButtons() {
        val align = prefs?.keyboardAlign ?: 1
        alignButtons.forEachIndexed { idx, tv ->
            val selected = idx == align
            tv.background = roundBg(if (selected) R.color.kb_space_pill else R.color.kb_key_special_bg, 8f)
            tv.setTextColor(
                ContextCompat.getColor(
                    context,
                    if (selected) R.color.kb_space_pill_text else R.color.kb_key_subtext
                )
            )
        }
    }

    private fun roundBg(colorRes: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(ContextCompat.getColor(context, colorRes))
        cornerRadius = radiusDp * density
    }
}
