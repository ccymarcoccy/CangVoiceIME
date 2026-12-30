package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.cangvoice.ime.R
import com.cangvoice.ime.data.ClipboardStoreLogic
import com.cangvoice.ime.data.PrefsManager
import com.cangvoice.ime.data.SystemClipboardWatcher
import com.cangvoice.ime.model.ClipboardItem
import kotlin.math.abs

/**
 * Gboard-style in-keyboard Clipboard panel:
 * - Auto-sync toggle backed by Android ClipboardManager listener
 * - 2-column clip cards (pinned items float to top with pin badge)
 * - Swipe left or right on any unpinned card to delete it immediately (pinned items are protected)
 * - Tap card to paste, tap pin to pin/unpin, tap delete to remove, clear unpinned in one tap
 */
class ClipboardPanelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    interface Listener {
        fun onPasteClip(text: String)
        fun onEditPinnedClip(item: ClipboardItem) {}
        fun onCloseClipboardPanel()
        fun onHaptic(strong: Boolean) {}
    }

    var listener: Listener? = null
    private var watcher: SystemClipboardWatcher? = null
    private var prefs: PrefsManager? = null

    private val density = resources.displayMetrics.density
    private val syncChip: TextView
    private val clearBtn: TextView
    private val emptyView: TextView
    private val recyclerView: RecyclerView
    private val adapter = ClipAdapter()

    init {
        orientation = VERTICAL
        setBackgroundColor(ContextCompat.getColor(context, R.color.kb_bg))

        // Header bar
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(ContextCompat.getColor(context, R.color.kb_toolbar_bg))
            setPadding((10 * density).toInt(), 0, (8 * density).toInt(), 0)
        }

        val title = TextView(context).apply {
            text = "剪貼簿"
            textSize = 14f
            isSingleLine = true
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
            paint.isFakeBoldText = true
        }
        header.addView(title, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        header.addView(View(context), LayoutParams(0, 1, 1f))

        syncChip = TextView(context).apply {
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding((9 * density).toInt(), (4 * density).toInt(), (9 * density).toInt(), (4 * density).toInt())
            background = roundBg(R.color.kb_space_pill, 12f)
            setTextColor(ContextCompat.getColor(context, R.color.kb_space_pill_text))
            setOnClickListener {
                val p = prefs ?: return@setOnClickListener
                p.clipboardAutoSync = !p.clipboardAutoSync
                if (p.clipboardAutoSync) {
                    watcher?.captureCurrentClip(notify = false)
                }
                refresh()
            }
        }
        header.addView(syncChip, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (6 * density).toInt()
        })

        clearBtn = TextView(context).apply {
            text = "清空未釘選"
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_subtext))
            setOnClickListener {
                listener?.onHaptic(false)
                watcher?.clearUnpinned()
                refresh()
            }
        }
        header.addView(clearBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = (4 * density).toInt()
        })

        val closeBtn = TextView(context).apply {
            text = "✕"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_text))
            setPadding((10 * density).toInt(), (6 * density).toInt(), (10 * density).toInt(), (6 * density).toInt())
            setOnClickListener { listener?.onCloseClipboardPanel() }
        }
        header.addView(closeBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, (40 * density).toInt()))

        // Content area
        emptyView = TextView(context).apply {
            text = "剪貼簿暫時未有記錄\n複製文字後會自動同步，未釘選項目可左右滑動刪除"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.kb_key_subtext))
            setLineSpacing(4f * density, 1f)
            visibility = View.GONE
        }
        addView(emptyView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        recyclerView = RecyclerView(context).apply {
            layoutManager = GridLayoutManager(context, 2)
            adapter = this@ClipboardPanelView.adapter
            clipToPadding = false
            val p = (6 * density).toInt()
            setPadding(p, p, p, p)
        }
        attachSwipeToDelete()
        addView(recyclerView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun attachSwipeToDelete() {
        val swipeCallback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun getSwipeDirs(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder
            ): Int {
                val item = adapter.itemAt(viewHolder.bindingAdapterPosition) ?: return 0
                // Strictly allow swipe-to-delete ONLY for unpinned items; pinned items stay locked.
                return if (ClipboardStoreLogic.canSwipeDelete(item)) {
                    ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
                } else {
                    0
                }
            }

            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val pos = viewHolder.bindingAdapterPosition
                val item = adapter.itemAt(pos) ?: return
                if (!ClipboardStoreLogic.canSwipeDelete(item)) {
                    adapter.notifyItemChanged(pos)
                    return
                }
                listener?.onHaptic(false)
                watcher?.deleteUnpinned(item.id)
                refresh()
            }

            override fun onChildDraw(
                c: Canvas,
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                dX: Float,
                dY: Float,
                actionState: Int,
                isCurrentlyActive: Boolean
            ) {
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
                    val width = viewHolder.itemView.width.coerceAtLeast(1).toFloat()
                    val ratio = (abs(dX) / width).coerceIn(0f, 1f)
                    viewHolder.itemView.alpha = (1f - ratio * 0.78f).coerceIn(0.22f, 1f)
                }
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                viewHolder.itemView.alpha = 1f
                viewHolder.itemView.translationX = 0f
            }
        }
        ItemTouchHelper(swipeCallback).attachToRecyclerView(recyclerView)
    }

    fun bind(prefsManager: PrefsManager, clipboardWatcher: SystemClipboardWatcher) {
        prefs = prefsManager
        watcher = clipboardWatcher
        refresh()
    }

    fun refresh() {
        val p = prefs ?: return
        val w = watcher ?: return
        val autoOn = p.clipboardAutoSync
        syncChip.text = if (autoOn) "自動同步：開" else "自動同步：關"
        syncChip.background = roundBg(
            if (autoOn) R.color.kb_space_pill else R.color.kb_key_special_bg,
            12f
        )
        syncChip.setTextColor(
            ContextCompat.getColor(
                context,
                if (autoOn) R.color.kb_space_pill_text else R.color.kb_key_subtext
            )
        )

        val items = w.getItems()
        val hasUnpinned = items.any { !it.pinned }
        clearBtn.alpha = if (hasUnpinned) 1f else 0.4f
        clearBtn.isEnabled = hasUnpinned

        if (items.isEmpty()) {
            emptyView.visibility = View.VISIBLE
            recyclerView.visibility = View.GONE
        } else {
            emptyView.visibility = View.GONE
            recyclerView.visibility = View.VISIBLE
            adapter.submit(items)
        }
    }

    private fun roundBg(colorRes: Int, radiusDp: Float): GradientDrawable = GradientDrawable().apply {
        setColor(ContextCompat.getColor(context, colorRes))
        cornerRadius = radiusDp * density
    }

    private inner class ClipAdapter : RecyclerView.Adapter<ClipAdapter.VH>() {
        private var items: List<ClipboardItem> = emptyList()

        fun submit(newItems: List<ClipboardItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        fun itemAt(position: Int): ClipboardItem? = items.getOrNull(position)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val card = LinearLayout(parent.context).apply {
                orientation = VERTICAL
                background = roundBg(R.color.kb_key_bg, 10f)
                val p = (10 * density).toInt()
                setPadding(p, p, p, (6 * density).toInt())
                elevation = 1f * density
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    val m = (4 * density).toInt()
                    setMargins(m, m, m, m)
                }
            }

            val tvText = TextView(parent.context).apply {
                textSize = 13.5f
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(ContextCompat.getColor(parent.context, R.color.kb_key_text))
                minHeight = (38 * density).toInt()
            }
            card.addView(tvText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            val actionRow = LinearLayout(parent.context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val tvPin = TextView(parent.context).apply {
                textSize = 11.5f
                setPadding(0, (4 * density).toInt(), (6 * density).toInt(), (2 * density).toInt())
            }
            val tvEdit = TextView(parent.context).apply {
                text = "編輯"
                textSize = 11.5f
                paint.isFakeBoldText = true
                setTextColor(ContextCompat.getColor(parent.context, R.color.kb_key_accent_bg))
                setPadding((6 * density).toInt(), (4 * density).toInt(), (6 * density).toInt(), (2 * density).toInt())
            }
            val tvDel = TextView(parent.context).apply {
                text = "刪除"
                textSize = 11.5f
                setTextColor(ContextCompat.getColor(parent.context, R.color.kb_key_subtext))
                setPadding((6 * density).toInt(), (4 * density).toInt(), 0, (2 * density).toInt())
            }
            actionRow.addView(tvPin)
            actionRow.addView(View(parent.context), LayoutParams(0, 1, 1f))
            actionRow.addView(tvEdit)
            actionRow.addView(tvDel)
            card.addView(actionRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

            return VH(card, tvText, tvPin, tvEdit, tvDel)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.itemView.alpha = 1f
            holder.itemView.translationX = 0f
            holder.tvText.text = item.text.replace('\n', ' ')
            holder.tvPin.text = if (item.pinned) "📌 已釘選" else "釘選"
            holder.tvPin.setTextColor(
                ContextCompat.getColor(
                    holder.itemView.context,
                    if (item.pinned) R.color.kb_key_accent_bg else R.color.kb_key_subtext
                )
            )
            holder.tvEdit.visibility = if (item.pinned) View.VISIBLE else View.GONE
            holder.card.background = roundBg(
                if (item.pinned) R.color.kb_space_pill else R.color.kb_key_bg,
                10f
            )
            holder.card.setOnClickListener {
                listener?.onPasteClip(item.text)
            }
            holder.card.setOnLongClickListener {
                if (item.pinned) {
                    listener?.onHaptic(true)
                    listener?.onEditPinnedClip(item)
                    true
                } else {
                    false
                }
            }
            holder.tvPin.setOnClickListener {
                listener?.onHaptic(false)
                watcher?.togglePin(item.id)
                refresh()
            }
            holder.tvEdit.setOnClickListener {
                listener?.onHaptic(false)
                listener?.onEditPinnedClip(item)
            }
            holder.tvDel.setOnClickListener {
                listener?.onHaptic(false)
                watcher?.delete(item.id)
                refresh()
            }
        }

        override fun getItemCount(): Int = items.size

        inner class VH(
            val card: LinearLayout,
            val tvText: TextView,
            val tvPin: TextView,
            val tvEdit: TextView,
            val tvDel: TextView
        ) : RecyclerView.ViewHolder(card)
    }
}
