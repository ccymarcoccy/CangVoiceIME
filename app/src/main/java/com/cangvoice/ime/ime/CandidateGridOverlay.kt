package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Expandable 5-column scrollable candidate drawer toggled by the ⌄ button
 * on the candidate bar when many Cangjie / homophone candidates are available.
 */
class CandidateGridOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onPickCandidateIndex(index: Int)
        fun onCloseGrid()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var palette: KeyboardPalette = KeyboardPalette.resolve(context, KeyboardTheme.SYSTEM)
    private val adapter = GridAdapter()
    private val recyclerView: RecyclerView
    private val closeBar: TextView

    init {
        orientation = VERTICAL
        recyclerView = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 5)
            adapter = this@CandidateGridOverlay.adapter
            clipToPadding = false
            val p = (6 * density).toInt()
            setPadding(p, p, p, p)
        }
        addView(recyclerView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        closeBar = TextView(context).apply {
            text = "⌃  收合候選字"
            textSize = 13f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            setOnClickListener { listener?.onCloseGrid() }
        }
        addView(closeBar, LayoutParams(LayoutParams.MATCH_PARENT, (38 * density).toInt()))
        applyPalette(palette)
    }

    fun applyPalette(p: KeyboardPalette) {
        palette = p
        setBackgroundColor(p.bg)
        closeBar.setBackgroundColor(p.toolbarBg)
        closeBar.setTextColor(p.pillText)
        adapter.notifyDataSetChanged()
    }

    fun submitCandidates(labels: List<String>) {
        adapter.submit(labels)
        recyclerView.scrollToPosition(0)
    }

    private inner class GridAdapter : RecyclerView.Adapter<GridAdapter.VH>() {
        private var items: List<String> = emptyList()

        fun submit(list: List<String>) {
            items = list
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                textSize = 18.5f
                gravity = Gravity.CENTER
                isSingleLine = true
                val m = (3 * density).toInt()
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (46 * density).toInt()
                ).apply { setMargins(m, m, m, m) }
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val text = items[position]
            holder.tv.text = text
            holder.tv.setTextColor(if (position == 0) palette.pillText else palette.keyText)
            holder.tv.paint.isFakeBoldText = position == 0
            holder.tv.background = GradientDrawable().apply {
                setColor(if (position == 0) palette.pillBg else palette.keyBg)
                cornerRadius = 8f * density
            }
            holder.tv.setOnClickListener {
                listener?.onPickCandidateIndex(position)
            }
        }

        override fun getItemCount(): Int = items.size

        inner class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)
    }
}
