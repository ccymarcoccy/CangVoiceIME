package com.cangvoice.ime.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarConfigLogicTest {
    @Test
    fun serializesReordersAndPreservesVisibility() {
        var items = ToolbarConfigLogic.defaultItems()
        // Move clipboard (idx 1) to first position
        items = ToolbarConfigLogic.moveUp(items, 1)
        assertEquals(ToolbarConfigLogic.ID_CLIPBOARD, items[0].id)

        // Enable emoji and move it up twice
        val emojiIdx = items.indexOfFirst { it.id == ToolbarConfigLogic.ID_EMOJI }
        items = ToolbarConfigLogic.toggleVisibility(items, emojiIdx)
        items = ToolbarConfigLogic.moveUp(items, emojiIdx)

        val serialized = ToolbarConfigLogic.serialize(items)
        val restored = ToolbarConfigLogic.parse(serialized)
        assertEquals(items.map { it.id }, restored.map { it.id })
        assertTrue(restored.first { it.id == ToolbarConfigLogic.ID_EMOJI }.visible)
    }

    @Test
    fun appendsMissingItemsOnUpgrade() {
        val partial = ToolbarConfigLogic.parse("stickers:1,settings:0")
        assertEquals(ToolbarConfigLogic.ID_STICKERS, partial[0].id)
        assertEquals(ToolbarConfigLogic.ID_SETTINGS, partial[1].id)
        assertFalse(partial[1].visible)
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_CLIPBOARD })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_RESIZE })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_EMOJI })
    }
}
