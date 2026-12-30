package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.cangvoice.ime.R
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.emoji.EmojiData

/**
 * Gboard-style Emoji Picker rendering Android native Google Noto Color Emoji:
 * - Top quick-filter chip strip (開心 / 笑 / 喊 / 讚 / 心 / 食 / 飲 / 香港...) + GIF/貼圖 jump
 * - Continuous vertically scrollable 8-column grid with sticky-feeling section headers
 * - Long-press skin-tone popup for hand gestures (5 Fitzpatrick skin tones)
 * - Bottom Gboard navigation bar: [倉頡] | [🕘 😀 👋 ❤️ 🐶 🍜 🚗 🎉 🇭🇰] | [⌫]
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

    private var palette: KeyboardPalette = KeyboardPalette.resolve(context, KeyboardTheme.SYSTEM)
    private var selectedCategoryIdx = 0 // 0 = Recent, 1..N = EmojiData.categories[i-1]
    private var activeFilterIndex = -1  // -1 = full continuous catalog

    private val topChipBar: LinearLayout
    private val filterChipViews = mutableListOf<TextView>()
    private val gifPillBtn: TextView
    private val bottomBar: LinearLayout
    private val backKeyBtn: TextView
    private val deleteKeyBtn: ImageButton
    private val tabViews = mutableListOf<TextView>()

    private var recyclerView: RecyclerView? = null
    private val gridLayoutManager: GridLayoutManager
    private val adapter = SectionedEmojiAdapter()

    private sealed class GridItem {
        data class Header(val title: String, val catIndex: Int) : GridItem()
        data class EmojiCell(val emoji: String) : GridItem()
    }

    private val sectionHeaderPositions = mutableMapOf<Int, Int>()
    private var suppressScrollSync = false

    init {
        orientation = VERTICAL

        // 1. Top Gboard-style horizontal quick filter chip strip + Stickers/GIF shortcut
        val topScrollWrap = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pH = (6 * density).toInt()
            setPadding(pH, (5 * density).toInt(), pH, (4 * density).toInt())
        }
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        topChipBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        EmojiData.quickFilterChips.forEachIndexed { idx, (label, _) ->
            val chip = TextView(context).apply {
                text = label
                textSize = 12f
                isSingleLine = true
                gravity = Gravity.CENTER
                val pH = (11 * density).toInt()
                val pV = (5 * density).toInt()
                setPadding(pH, pV, pH, pV)
                setOnClickListener {
                    activeFilterIndex = if (activeFilterIndex == idx) -1 else idx
                    refreshFilterChips()
                    rebuildGrid()
                    recyclerView?.scrollToPosition(0)
                }
            }
            filterChipViews.add(chip)
            topChipBar.addView(chip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = (5 * density).toInt()
            })
        }
        chipScroll.addView(topChipBar)
        topScrollWrap.addView(chipScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        gifPillBtn = TextView(context).apply {
            text = "GIF/貼圖"
            textSize = 11.5f
            paint.isFakeBoldText = true
            isSingleLine = true
            gravity = Gravity.CENTER
            val pH = (10 * density).toInt()
            val pV = (5 * density).toInt()
            setPadding(pH, pV, pH, pV)
            setOnClickListener { listener?.onOpenGboardStickers() }
        }
        topScrollWrap.addView(gifPillBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = (6 * density).toInt()
        })
        addView(topScrollWrap, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // 2. Continuous 8-column Gboard-style Emoji grid with section headers
        gridLayoutManager = GridLayoutManager(context, 8).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int =
                    if (this@EmojiPanelView.adapter.isHeader(position)) 8 else 1
            }
        }
        val rv = RecyclerView(context).apply {
            layoutManager = gridLayoutManager
            adapter = this@EmojiPanelView.adapter
            clipToPadding = false
            val p = (4 * density).toInt()
            setPadding(p, 0, p, p)
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (suppressScrollSync || activeFilterIndex != -1) return
                    val first = gridLayoutManager.findFirstVisibleItemPosition()
                    if (first == RecyclerView.NO_POSITION) return
                    val cat = this@EmojiPanelView.adapter.categoryAtOrBefore(first)
                    if (cat != selectedCategoryIdx) {
                        selectedCategoryIdx = cat
                        refreshTabs()
                    }
                }

                override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        suppressScrollSync = false
                    }
                }
            })
        }
        recyclerView = rv
        addView(rv, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // 3. Bottom Gboard-style navigation strip: [倉頡] | [category icons...] | [⌫]
        bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pH = (4 * density).toInt()
            setPadding(pH, (2 * density).toInt(), pH, (2 * density).toInt())
        }
        val barH = (42 * density).toInt()

        backKeyBtn = TextView(context).apply {
            text = "ABC"
            textSize = 12.5f
            paint.isFakeBoldText = true
            gravity = Gravity.CENTER
            val pH = (10 * density).toInt()
            setPadding(pH, 0, pH, 0)
            setOnClickListener { listener?.onCloseEmojiPanel() }
        }
        bottomBar.addView(backKeyBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (32 * density).toInt()).apply {
            marginStart = (2 * density).toInt()
            marginEnd = (4 * density).toInt()
        })

        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val tabsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tabIcons = listOf("🕘") + EmojiData.categories.map { it.icon }
        tabIcons.forEachIndexed { idx, icon ->
            val tv = TextView(context).apply {
                text = icon
                textSize = 16.5f
                gravity = Gravity.CENTER
                layoutParams = LayoutParams((33 * density).toInt(), (32 * density).toInt()).apply {
                    marginEnd = (1 * density).toInt()
                }
                setOnClickListener {
                    activeFilterIndex = -1
                    refreshFilterChips()
                    selectedCategoryIdx = idx
                    refreshTabs()
                    rebuildGrid()
                    val targetPos = sectionHeaderPositions[idx] ?: 0
                    suppressScrollSync = true
                    gridLayoutManager.scrollToPositionWithOffset(targetPos, 0)
                }
            }
            tabViews.add(tv)
            tabsRow.addView(tv)
        }
        tabScroll.addView(tabsRow)
        bottomBar.addView(tabScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        deleteKeyBtn = ImageButton(context).apply {
            setImageResource(R.drawable.ic_backspace_outline)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "刪除"
            val pad = (8 * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = null
            setOnClickListener { listener?.onBackspace() }
        }
        bottomBar.addView(deleteKeyBtn, LayoutParams((38 * density).toInt(), (36 * density).toInt()))

        addView(bottomBar, LayoutParams(LayoutParams.MATCH_PARENT, barH))

        applyPalette(palette)
        rebuildGrid()
    }

    fun applyPalette(p: KeyboardPalette) {
        palette = p
        setBackgroundColor(p.bg)
        bottomBar.setBackgroundColor(p.toolbarBg)
        backKeyBtn.background = roundedBg(p.specialBg, 16f)
        backKeyBtn.setTextColor(p.keyText)
        gifPillBtn.background = roundedBg(p.pillBg, 14f)
        gifPillBtn.setTextColor(p.pillText)
        deleteKeyBtn.setColorFilter(p.iconTint)
        refreshFilterChips()
        refreshTabs()
        adapter.notifyDataSetChanged()
    }

    fun reloadRecentsIfVisible() {
        if (activeFilterIndex == -1) {
            rebuildGrid()
        }
    }

    private fun refreshFilterChips() {
        filterChipViews.forEachIndexed { idx, chip ->
            val active = idx == activeFilterIndex
            chip.background = roundedBg(if (active) palette.pillBg else palette.chipBg, 14f)
            chip.setTextColor(if (active) palette.pillText else palette.chipText)
            chip.paint.isFakeBoldText = active
        }
    }

    private fun refreshTabs() {
        tabViews.forEachIndexed { idx, tv ->
            val active = activeFilterIndex == -1 && idx == selectedCategoryIdx
            tv.background = if (active) roundedBg(palette.pillBg, 10f) else null
            tv.alpha = if (active) 1f else 0.72f
        }
    }

    private fun rebuildGrid() {
        val items = mutableListOf<GridItem>()
        sectionHeaderPositions.clear()

        if (activeFilterIndex in EmojiData.quickFilterChips.indices) {
            val (title, emojis) = EmojiData.quickFilterChips[activeFilterIndex]
            items.add(GridItem.Header(title, -1))
            emojis.forEach { items.add(GridItem.EmojiCell(it)) }
        } else {
            // Section 0: Recents
            sectionHeaderPositions[0] = items.size
            items.add(GridItem.Header("最近使用", 0))
            prefs.getRecentEmojis().forEach { items.add(GridItem.EmojiCell(it)) }

            // Sections 1..N: Full categories
            EmojiData.categories.forEachIndexed { i, cat ->
                val catIdx = i + 1
                sectionHeaderPositions[catIdx] = items.size
                items.add(GridItem.Header(cat.name, catIdx))
                cat.emojis.forEach { items.add(GridItem.EmojiCell(it)) }
            }
        }
        adapter.submit(items)
    }

    private fun showSkinTonePopup(anchor: View, baseEmoji: String) {
        val variants = EmojiData.skinVariants(baseEmoji)
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.popupBg)
                cornerRadius = 18f * density
                setStroke((1 * density).toInt(), palette.divider)
            }
            elevation = 8f * density
            val p = (6 * density).toInt()
            setPadding(p, p, p, p)
        }
        val popup = PopupWindow(
            row,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        variants.forEach { variant ->
            val tv = TextView(context).apply {
                text = variant
                textSize = 24f
                gravity = Gravity.CENTER
                layoutParams = LayoutParams((40 * density).toInt(), (40 * density).toInt())
                setOnClickListener {
                    popup.dismiss()
                    prefs.addRecentEmoji(variant)
                    listener?.onEmojiSelected(variant)
                }
            }
            row.addView(tv)
        }
        row.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        val xOff = (anchor.width - row.measuredWidth) / 2
        val yOff = -(anchor.height + row.measuredHeight + (6 * density).toInt())
        popup.showAsDropDown(anchor, xOff, yOff)
    }

    private fun roundedBg(colorInt: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(colorInt)
        cornerRadius = radiusDp * density
    }

    private inner class SectionedEmojiAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<GridItem> = emptyList()

        fun submit(newItems: List<GridItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        fun isHeader(position: Int): Boolean = items.getOrNull(position) is GridItem.Header

        fun categoryAtOrBefore(position: Int): Int {
            for (i in position downTo 0) {
                val item = items.getOrNull(i)
                if (item is GridItem.Header && item.catIndex >= 0) return item.catIndex
            }
            return 0
        }

        override fun getItemViewType(position: Int): Int =
            if (items[position] is GridItem.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            return if (viewType == 0) {
                val tv = TextView(parent.context).apply {
                    textSize = 11.5f
                    paint.isFakeBoldText = true
                    val pH = (8 * density).toInt()
                    setPadding(pH, (8 * density).toInt(), pH, (3 * density).toInt())
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                HeaderVH(tv)
            } else {
                val tv = TextView(parent.context).apply {
                    textSize = 24f
                    gravity = Gravity.CENTER
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        (42 * density).toInt()
                    )
                }
                EmojiVH(tv)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is GridItem.Header -> {
                    val tv = (holder as HeaderVH).tv
                    tv.text = item.title
                    tv.setTextColor(palette.subText)
                }
                is GridItem.EmojiCell -> {
                    val tv = (holder as EmojiVH).tv
                    tv.text = item.emoji
                    tv.setBackgroundColor(Color.TRANSPARENT)
                    tv.setOnClickListener {
                        prefs.addRecentEmoji(item.emoji)
                        listener?.onEmojiSelected(item.emoji)
                    }
                    if (item.emoji in EmojiData.skinToneBaseEmojis) {
                        tv.setOnLongClickListener {
                            showSkinTonePopup(it, item.emoji)
                            true
                        }
                    } else {
                        tv.setOnLongClickListener(null)
                    }
                }
            }
        }

        override fun getItemCount(): Int = items.size

        inner class HeaderVH(val tv: TextView) : RecyclerView.ViewHolder(tv)
        inner class EmojiVH(val tv: TextView) : RecyclerView.ViewHolder(tv)
    }
}
