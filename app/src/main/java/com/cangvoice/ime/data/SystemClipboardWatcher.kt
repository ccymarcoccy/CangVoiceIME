package com.cangvoice.ime.data

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import com.cangvoice.ime.model.ClipboardItem

/**
 * Pure list manager for Gboard-style clipboard history (dedup, pin ordering, max limit, expiry).
 * Separated from Android ClipboardManager so it is directly unit-testable.
 */
object ClipboardStoreLogic {
    const val MAX_UNPINNED = 40
    const val MAX_PINNED = 30
    const val ONE_HOUR_MS = 60L * 60L * 1000L

    fun addClip(
        existing: List<ClipboardItem>,
        rawText: String,
        nowMs: Long = System.currentTimeMillis(),
        maxUnpinned: Int = MAX_UNPINNED
    ): List<ClipboardItem> {
        val text = rawText
        if (text.isBlank()) return existing

        val prevMatch = existing.firstOrNull { it.text == text }
        val wasPinned = prevMatch?.pinned == true
        val newItem = ClipboardItem(
            id = prevMatch?.id ?: "clip_${nowMs}_${text.hashCode()}",
            text = text,
            timestampMs = nowMs,
            pinned = wasPinned
        )

        val filtered = existing.filterNot { it.text == text }
        val pinned = (if (wasPinned) listOf(newItem) else emptyList()) + filtered.filter { it.pinned }
        val unpinned = (if (!wasPinned) listOf(newItem) else emptyList()) + filtered.filterNot { it.pinned }

        return pinned.take(MAX_PINNED) + unpinned.take(maxUnpinned)
    }

    fun togglePin(existing: List<ClipboardItem>, id: String): List<ClipboardItem> {
        val target = existing.firstOrNull { it.id == id } ?: return existing
        val updated = target.copy(pinned = !target.pinned)
        val rest = existing.filterNot { it.id == id }
        val pinned = (if (updated.pinned) listOf(updated) else emptyList()) + rest.filter { it.pinned }
        val unpinned = (if (!updated.pinned) listOf(updated) else emptyList()) + rest.filterNot { it.pinned }
        return pinned.take(MAX_PINNED) + unpinned.take(MAX_UNPINNED)
    }

    fun canSwipeDelete(item: ClipboardItem): Boolean = !item.pinned

    fun deleteUnpinnedClip(existing: List<ClipboardItem>, id: String): List<ClipboardItem> =
        existing.filterNot { it.id == id && !it.pinned }

    fun updateClipText(
        existing: List<ClipboardItem>,
        id: String,
        newText: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<ClipboardItem> {
        val cleaned = newText.trim()
        if (cleaned.isEmpty()) return existing
        if (existing.none { it.id == id }) return existing
        return existing.mapNotNull { item ->
            when {
                item.id == id -> item.copy(text = cleaned, timestampMs = nowMs)
                !item.pinned && item.text == cleaned -> null
                else -> item
            }
        }
    }

    fun addPinnedClip(
        existing: List<ClipboardItem>,
        rawText: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<ClipboardItem> {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return existing
        val prev = existing.firstOrNull { it.text == cleaned }
        val newItem = ClipboardItem(
            id = prev?.id ?: "clip_${nowMs}_${cleaned.hashCode()}",
            text = cleaned,
            timestampMs = nowMs,
            pinned = true
        )
        val filtered = existing.filterNot { it.text == cleaned }
        val pinned = listOf(newItem) + filtered.filter { it.pinned }
        val unpinned = filtered.filterNot { it.pinned }
        return pinned.take(MAX_PINNED) + unpinned.take(MAX_UNPINNED)
    }

    fun deleteClip(existing: List<ClipboardItem>, id: String): List<ClipboardItem> =
        existing.filterNot { it.id == id }

    fun clearUnpinned(existing: List<ClipboardItem>): List<ClipboardItem> =
        existing.filter { it.pinned }

    fun pruneExpired(
        existing: List<ClipboardItem>,
        nowMs: Long = System.currentTimeMillis(),
        expiryMs: Long
    ): List<ClipboardItem> {
        if (expiryMs <= 0L) return existing
        return existing.filter { it.pinned || (nowMs - it.timestampMs) < expiryMs }
    }
}

/**
 * Watches Android's system ClipboardManager and automatically syncs copied text
 * into PrefsManager (respecting Android 13+ EXTRA_IS_SENSITIVE privacy flag).
 */
class SystemClipboardWatcher(
    private val context: Context,
    private val prefs: PrefsManager,
    private val onNewClip: (ClipboardItem) -> Unit
) {
    private val clipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private var registered = false
    // Remembers deleted clip text so reopening the panel doesn't immediately re-import
    // the exact same clip from Android's unchanged primaryClip until user copies again.
    private val suppressedClipTexts = mutableSetOf<String>()

    private val primaryClipListener = ClipboardManager.OnPrimaryClipChangedListener {
        suppressedClipTexts.clear()
        if (prefs.clipboardAutoSync) {
            captureCurrentClip(notify = true)
        }
    }

    fun start() {
        if (registered) return
        try {
            clipboardManager.addPrimaryClipChangedListener(primaryClipListener)
            registered = true
        } catch (_: Exception) {
        }
        if (prefs.clipboardAutoSync) {
            captureCurrentClip(notify = false)
        }
    }

    fun stop() {
        if (!registered) return
        try {
            clipboardManager.removePrimaryClipChangedListener(primaryClipListener)
        } catch (_: Exception) {
        }
        registered = false
    }

    fun captureCurrentClip(notify: Boolean): ClipboardItem? {
        return try {
            val clip = clipboardManager.primaryClip ?: return null
            if (clip.itemCount <= 0) return null

            // Respect Android 13+ sensitive flag (passwords, OTPs, etc.)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val extras: PersistableBundle? = clip.description?.extras
                if (extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false) == true) {
                    return null
                }
            }

            val raw = clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
            if (raw.isBlank() || raw.length > 4000) return null
            if (raw in suppressedClipTexts) return null

            val existing = prefs.getClipboardItems()
            val alreadyLatest = existing.firstOrNull { !it.pinned }?.text == raw ||
                existing.firstOrNull { it.pinned }?.text == raw
            val updated = ClipboardStoreLogic.addClip(existing, raw)
            prefs.saveClipboardItems(updated)

            val saved = updated.firstOrNull { it.text == raw }
            if (notify && !alreadyLatest && saved != null) {
                onNewClip(saved)
            }
            saved
        } catch (_: Exception) {
            null
        }
    }

    fun getItems(): List<ClipboardItem> {
        val expiryMs = if (prefs.clipboardAutoExpire) ClipboardStoreLogic.ONE_HOUR_MS else 0L
        val raw = prefs.getClipboardItems()
        val pruned = ClipboardStoreLogic.pruneExpired(raw, expiryMs = expiryMs)
        if (pruned.size != raw.size) prefs.saveClipboardItems(pruned)
        return pruned
    }

    fun togglePin(id: String): List<ClipboardItem> {
        val updated = ClipboardStoreLogic.togglePin(getItems(), id)
        prefs.saveClipboardItems(updated)
        return updated
    }

    fun delete(id: String): List<ClipboardItem> {
        val current = getItems()
        current.firstOrNull { it.id == id }?.let { suppressedClipTexts.add(it.text) }
        val updated = ClipboardStoreLogic.deleteClip(current, id)
        prefs.saveClipboardItems(updated)
        return updated
    }

    fun deleteUnpinned(id: String): List<ClipboardItem> {
        val current = getItems()
        val target = current.firstOrNull { it.id == id && !it.pinned } ?: return current
        suppressedClipTexts.add(target.text)
        val updated = ClipboardStoreLogic.deleteUnpinnedClip(current, id)
        prefs.saveClipboardItems(updated)
        return updated
    }

    fun clearUnpinned(): List<ClipboardItem> {
        val current = getItems()
        current.filter { !it.pinned }.forEach { suppressedClipTexts.add(it.text) }
        val updated = ClipboardStoreLogic.clearUnpinned(current)
        prefs.saveClipboardItems(updated)
        return updated
    }
}
