package com.cangvoice.ime.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolbarConfigLogicTest {
    @Test
    fun serializesReordersAndPreservesVisibility() {
        var items = ToolbarConfigLogic.defaultItems()
        assertEquals(9, items.size)
        assertEquals(7, items.count { it.visible })
        // Move clipboard (idx 3) to first position
        items = ToolbarConfigLogic.moveUp(items, 3)
        items = ToolbarConfigLogic.moveUp(items, 2)
        items = ToolbarConfigLogic.moveUp(items, 1)
        assertEquals(ToolbarConfigLogic.ID_CLIPBOARD, items[0].id)

        // Hide GIF and confirm persistence
        val gifIdx = items.indexOfFirst { it.id == ToolbarConfigLogic.ID_GIF }
        items = ToolbarConfigLogic.toggleVisibility(items, gifIdx)

        val serialized = ToolbarConfigLogic.serialize(items)
        val restored = ToolbarConfigLogic.parse(serialized)
        assertEquals(items.map { it.id }, restored.map { it.id })
        assertFalse(restored.first { it.id == ToolbarConfigLogic.ID_GIF }.visible)
    }

    @Test
    fun migratesLegacyIdsAndAppendsMissingItems() {
        val partial = ToolbarConfigLogic.parse("stickers:1,settings:0")
        assertEquals(ToolbarConfigLogic.ID_GIF, partial[0].id)
        assertEquals(ToolbarConfigLogic.ID_MENU, partial[1].id)
        assertFalse(partial[1].visible)
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_MIC })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_TRANSLATE })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_CLIPBOARD })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_RESIZE })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_EMOJI })
        assertTrue(partial.any { it.id == ToolbarConfigLogic.ID_UNDO })
    }
}
