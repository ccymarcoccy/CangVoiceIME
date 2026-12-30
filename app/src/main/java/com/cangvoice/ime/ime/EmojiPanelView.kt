package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.Color
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cangvoice.ime.R
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.emoji.EmojiData

/**
 * Scrollable categorized Emoji picker rendering system-native Google Noto Color Emoji,
 * with a one-tap shortcut button to jump to Gboard for Stickers / GIFs / Emoji Kitchen.
 */
class EmojiPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onEmojiSelected(emoji: String)
        fun onCloseEmojiPanel()
        fun onBackspace()
        fun onOpenGboardStickers()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val prefs = PrefsManager(context)
    private var selectedTab = 0 // 0 = Recent, 1..N = EmojiData.categories[i-1]
    private val tabViews = mutableListOf<TextView>()
    private val recyclerView: RecyclerView
    private val adapter = EmojiAdapter()

    init {
        orientation = VERTICAL
        setBackgroundColor(ContextCompat.getColor(context, R.color.kb_bg))

        // Top bar: category tabs + Gboard Stickers/GIF shortcut button
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.kb_toolbar_bg))
            val pH = (6 * density).toInt()
            setPadding(pH, 0, pH, 0)
        }
        val tabHeight = (38 * density).toInt()
        val tabsContainer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val icons = listOf("🕘") + EmojiData.categories.map { it.icon }
        icons.forEachIndexed { idx, icon ->
            val tv = TextView(context).apply {
                text = icon
                textSize = 18f
                gravity = Gravity.CENTER
                layoutParams = LayoutParams((36 * density).toInt(), tabHeight)
                setOnClickListener {
                    selectedTab = idx
                    refreshTabs()
                    refreshEmojis()
                }
            }
            tabViews.add(tv)
            tabsContainer.addView(tv)
        }
        topBar.addView(tabsContainer, LayoutParams(0, tabHeight, 1f))

        val stickerBtn = TextView(context).apply {
            text = context.getString(R.string.gboard_stickers_label)
            textSize = 12f
            isSingleLine = true
            setTextColor(ContextCompat.getColor(context, R.color.kb_chip_text))
            setBackgroundColor(ContextCompat.getColor(context, R.color.kb_chip_bg))
            gravity = Gravity.CENTER
            val pH = (10 * density).toInt()
            val pV = (5 * density).toInt()
            setPadding(pH, pV, pH, pV)
            setOnClickListener { listener?.onOpenGboardStickers() }
        }
        topBar.addView(stickerBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (4 * density).toInt()
        })
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, tabHeight))

        // Emoji grid
        recyclerView = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 8)
            adapter = this@EmojiPanelView.adapter
            clipToPadding = false
            val p = (4 * density).toInt()
            setPadding(p, p, p, p)
        }
        addView(recyclerView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Bottom strip: Back to keyboard + Backspace
        val bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.kb_toolbar_bg))
            val pH = (10 * density).toInt()
            setPadding(pH, 0, pH, 0)
        }
        val backBtn = TextView(context).apply {
            text = "返回鍵盤"
            textSize = 13.5f
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_accent_bg))
            gravity = Gravity.CENTER
            setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
            setOnClickListener { listener?.onCloseEmojiPanel() }
        }
        bottomBar.addView(backBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (38 * density).toInt()))
        bottomBar.addView(View(context), LayoutParams(0, 1, 1f))

        val delBtn = TextView(context).apply {
            text = "⌫"
            textSize = 19f
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
            gravity = Gravity.CENTER
            setPadding((14 * density).toInt(), 0, (14 * density).toInt(), 0)
            setOnClickListener { listener?.onBackspace() }
        }
        bottomBar.addView(delBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (38 * density).toInt()))
        addView(bottomBar, LayoutParams(LayoutParams.MATCH_PARENT, (38 * density).toInt()))

        refreshTabs()
        refreshEmojis()
    }

    fun reloadRecentsIfVisible() {
        if (selectedTab == 0) refreshEmojis()
    }

    private fun refreshTabs() {
        val activeColor = ContextCompat.getColor(context, R.color.kb_space_pill)
        tabViews.forEachIndexed { idx, tv ->
            tv.setBackgroundColor(if (idx == selectedTab) activeColor else Color.TRANSPARENT)
        }
    }

    private fun refreshEmojis() {
        val list = if (selectedTab == 0) {
            prefs.getRecentEmojis()
        } else {
            EmojiData.categories[selectedTab - 1].emojis
        }
        adapter.submit(list)
    }

    private inner class EmojiAdapter : RecyclerView.Adapter<EmojiAdapter.VH>() {
        private var items: List<String> = emptyList()

        fun submit(newItems: List<String>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val tv = TextView(parent.context).apply {
                textSize = 24f
                gravity = Gravity.CENTER
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (42 * density).toInt()
                )
            }
            return VH(tv)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val emoji = items[position]
            holder.tv.text = emoji
            holder.tv.setOnClickListener {
                prefs.addRecentEmoji(emoji)
                listener?.onEmojiSelected(emoji)
            }
        }

        override fun getItemCount(): Int = items.size

        inner class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)
    }
}
