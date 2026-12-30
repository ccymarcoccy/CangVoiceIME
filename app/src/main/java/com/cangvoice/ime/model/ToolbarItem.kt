package com.cangvoice.ime.model

/**
 * Defines a reorderable / toggleable shortcut item on the top keyboard toolbar.
 * The Mic button stays pinned on the right edge (matching Gboard).
 */
data class ToolbarItemState(
    val id: String,
    val label: String,
    val visible: Boolean = true
)

object ToolbarConfigLogic {
    const val ID_SETTINGS = "settings"
    const val ID_CLIPBOARD = "clipboard"
    const val ID_RESIZE = "resize"
    const val ID_STICKERS = "stickers"
    const val ID_EMOJI = "emoji"

    private val LABEL_MAP = mapOf(
        ID_SETTINGS to "設定（齒輪）",
        ID_CLIPBOARD to "剪貼簿",
        ID_RESIZE to "調校大細高低",
        ID_STICKERS to "貼圖 / Gboard",
        ID_EMOJI to "Emoji"
    )

    fun defaultItems(): List<ToolbarItemState> = listOf(
        ToolbarItemState(ID_SETTINGS, LABEL_MAP.getValue(ID_SETTINGS), visible = true),
        ToolbarItemState(ID_CLIPBOARD, LABEL_MAP.getValue(ID_CLIPBOARD), visible = true),
        ToolbarItemState(ID_RESIZE, LABEL_MAP.getValue(ID_RESIZE), visible = true),
        ToolbarItemState(ID_STICKERS, LABEL_MAP.getValue(ID_STICKERS), visible = true),
        // Bottom-left already has the dedicated Emoji pill, so hidden by default on top bar
        ToolbarItemState(ID_EMOJI, LABEL_MAP.getValue(ID_EMOJI), visible = false)
    )

    fun serialize(items: List<ToolbarItemState>): String =
        items.joinToString(",") { "${it.id}:${if (it.visible) 1 else 0}" }

    fun parse(raw: String?): List<ToolbarItemState> {
        if (raw.isNullOrBlank()) return defaultItems()
        val parsed = mutableListOf<ToolbarItemState>()
        val seen = mutableSetOf<String>()
        raw.split(",").forEach { token ->
            val parts = token.split(":")
            val id = parts.getOrNull(0)?.trim().orEmpty()
            val label = LABEL_MAP[id] ?: return@forEach
            if (seen.add(id)) {
                val visible = parts.getOrNull(1) != "0"
                parsed.add(ToolbarItemState(id, label, visible))
            }
        }
        // Append any missing known items so upgrades never lose new shortcuts
        defaultItems().forEach { def ->
            if (seen.add(def.id)) parsed.add(def)
        }
        return parsed
    }

    fun moveUp(items: List<ToolbarItemState>, index: Int): List<ToolbarItemState> {
        if (index <= 0 || index >= items.size) return items
        return items.toMutableList().apply {
            val item = removeAt(index)
            add(index - 1, item)
        }
    }

    fun moveDown(items: List<ToolbarItemState>, index: Int): List<ToolbarItemState> {
        if (index < 0 || index >= items.lastIndex) return items
        return items.toMutableList().apply {
            val item = removeAt(index)
            add(index + 1, item)
        }
    }

    fun toggleVisibility(items: List<ToolbarItemState>, index: Int): List<ToolbarItemState> {
        if (index !in items.indices) return items
        return items.toMutableList().apply {
            this[index] = this[index].copy(visible = !this[index].visible)
        }
    }
}
