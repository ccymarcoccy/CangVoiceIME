package com.cangvoice.ime.data

import com.cangvoice.ime.model.ClipboardItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardStoreLogicTest {
    @Test
    fun addsDeduplicatesAndOrdersPinnedFirst() {
        var items = emptyList<ClipboardItem>()
        items = ClipboardStoreLogic.addClip(items, "第一句", nowMs = 1000L)
        items = ClipboardStoreLogic.addClip(items, "第二句", nowMs = 2000L)
        assertEquals(listOf("第二句", "第一句"), items.map { it.text })

        // Pin 第一句
        val firstId = items.first { it.text == "第一句" }.id
        items = ClipboardStoreLogic.togglePin(items, firstId)
        assertEquals(listOf("第一句", "第二句"), items.map { it.text })
        assertTrue(items.first().pinned)

        // Adding 第三句 keeps pinned 第一句 at top
        items = ClipboardStoreLogic.addClip(items, "第三句", nowMs = 3000L)
        assertEquals(listOf("第一句", "第三句", "第二句"), items.map { it.text })

        // Re-copying 第二句 deduplicates and promotes within unpinned
        items = ClipboardStoreLogic.addClip(items, "第二句", nowMs = 4000L)
        assertEquals(listOf("第一句", "第二句", "第三句"), items.map { it.text })
    }

    @Test
    fun clearUnpinnedPreservesPinnedItems() {
        var items = emptyList<ClipboardItem>()
        items = ClipboardStoreLogic.addClip(items, "常用地址", nowMs = 1000L)
        items = ClipboardStoreLogic.togglePin(items, items.first().id)
        items = ClipboardStoreLogic.addClip(items, "暫時複製", nowMs = 2000L)

        val cleared = ClipboardStoreLogic.clearUnpinned(items)
        assertEquals(listOf("常用地址"), cleared.map { it.text })
    }

    @Test
    fun prunesExpiredUnpinnedOnly() {
        var items = emptyList<ClipboardItem>()
        items = ClipboardStoreLogic.addClip(items, "舊釘選", nowMs = 0L)
        items = ClipboardStoreLogic.togglePin(items, items.first().id)
        items = ClipboardStoreLogic.addClip(items, "過期普通", nowMs = 100L)
        items = ClipboardStoreLogic.addClip(items, "新鮮普通", nowMs = ClipboardStoreLogic.ONE_HOUR_MS - 1000L)

        val kept = ClipboardStoreLogic.pruneExpired(
            items,
            nowMs = ClipboardStoreLogic.ONE_HOUR_MS + 5000L,
            expiryMs = ClipboardStoreLogic.ONE_HOUR_MS
        )
        assertEquals(listOf("舊釘選", "新鮮普通"), kept.map { it.text })
        assertFalse(kept.last().pinned)
    }

    @Test
    fun swipeDeleteOnlyRemovesUnpinnedItems() {
        var items = emptyList<ClipboardItem>()
        items = ClipboardStoreLogic.addClip(items, "重要地址", nowMs = 1000L)
        items = ClipboardStoreLogic.togglePin(items, items.first().id)
        items = ClipboardStoreLogic.addClip(items, "臨時連結", nowMs = 2000L)

        val pinnedItem = items.first { it.pinned }
        val unpinnedItem = items.first { !it.pinned }

        assertFalse(ClipboardStoreLogic.canSwipeDelete(pinnedItem))
        assertTrue(ClipboardStoreLogic.canSwipeDelete(unpinnedItem))

        // Attempting swipe-delete on pinned item must keep it untouched
        val afterPinnedAttempt = ClipboardStoreLogic.deleteUnpinnedClip(items, pinnedItem.id)
        assertEquals(2, afterPinnedAttempt.size)

        // Swipe-delete on unpinned item removes only that item
        val afterUnpinnedSwipe = ClipboardStoreLogic.deleteUnpinnedClip(items, unpinnedItem.id)
        assertEquals(listOf("重要地址"), afterUnpinnedSwipe.map { it.text })
    }

    @Test
    fun updateClipTextPreservesPinAndPosition() {
        var items = emptyList<ClipboardItem>()
        items = ClipboardStoreLogic.addPinnedClip(items, "舊公司地址", nowMs = 1000L)
        items = ClipboardStoreLogic.addPinnedClip(items, "常用電話", nowMs = 2000L)
        items = ClipboardStoreLogic.addClip(items, "新公司地址", nowMs = 3000L)

        val targetId = items.first { it.text == "舊公司地址" }.id
        // Blank update is ignored
        val unchanged = ClipboardStoreLogic.updateClipText(items, targetId, "   ")
        assertEquals("舊公司地址", unchanged.first { it.id == targetId }.text)

        // Valid edit updates text, keeps pinned=true, and deduplicates matching unpinned item
        val edited = ClipboardStoreLogic.updateClipText(items, targetId, "新公司地址", nowMs = 4000L)
        assertEquals(2, edited.size)
        assertEquals(listOf("常用電話", "新公司地址"), edited.map { it.text })
        assertTrue(edited.all { it.pinned })
    }
}
