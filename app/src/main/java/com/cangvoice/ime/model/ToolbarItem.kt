package com.cangvoice.ime.model

/**
 * Defines a reorderable / toggleable shortcut item on the top keyboard toolbar.
 * Matches the 7-slot Gboard reference layout by default; every item can be reordered
 * or toggled on/off in Settings -> 自訂上方工具列次序.
 */
data class ToolbarItemState(
    val id: String,
    val label: String,
    val visible: Boolean = true
)

object ToolbarConfigLogic {
    const val ID_MENU = "menu"
    const val ID_RESIZE = "resize"
    const val ID_MIC = "mic"
    const val ID_TRANSLATE = "translate"
    const val ID_CLIPBOARD = "clipboard"
    const val ID_EMOJI = "emoji"
    const val ID_GIF = "gif"
    const val ID_UNDO = "undo"
    const val ID_TEXT_EDIT = "text_edit"

    // Legacy IDs migrated seamlessly
    private const val LEGACY_SETTINGS = "settings"
    private const val LEGACY_STICKERS = "stickers"

    private val LABEL_MAP = mapOf(
        ID_MENU to "設定（齒輪）",
        ID_RESIZE to "調校大細高低",
        ID_MIC to "語音聽寫",
        ID_TRANSLATE to "翻譯",
        ID_CLIPBOARD to "剪貼簿",
        ID_EMOJI to "Emoji",
        ID_GIF to "GIF / 貼圖",
        ID_UNDO to "還原原字（圓鈕）",
        ID_TEXT_EDIT to "文字編輯面板"
    )

    fun defaultItems(): List<ToolbarItemState> = listOf(
        ToolbarItemState(ID_MENU, LABEL_MAP.getValue(ID_MENU), visible = true),
        ToolbarItemState(ID_TRANSLATE, LABEL_MAP.getValue(ID_TRANSLATE), visible = true),
        ToolbarItemState(ID_MIC, LABEL_MAP.getValue(ID_MIC), visible = true),
        ToolbarItemState(ID_CLIPBOARD, LABEL_MAP.getValue(ID_CLIPBOARD), visible = true),
        ToolbarItemState(ID_EMOJI, LABEL_MAP.getValue(ID_EMOJI), visible = true),
        ToolbarItemState(ID_GIF, LABEL_MAP.getValue(ID_GIF), visible = true),
        ToolbarItemState(ID_UNDO, LABEL_MAP.getValue(ID_UNDO), visible = true),
        ToolbarItemState(ID_RESIZE, LABEL_MAP.getValue(ID_RESIZE), visible = false),
        ToolbarItemState(ID_TEXT_EDIT, LABEL_MAP.getValue(ID_TEXT_EDIT), visible = false)
    )

    fun serialize(items: List<ToolbarItemState>): String =
        items.joinToString(",") { "${it.id}:${if (it.visible) 1 else 0}" }

    fun parse(raw: String?): List<ToolbarItemState> {
        if (raw.isNullOrBlank()) return defaultItems()
        val parsed = mutableListOf<ToolbarItemState>()
        val seen = mutableSetOf<String>()
        raw.split(",").forEach { token ->
            val parts = token.split(":")
            val rawId = parts.getOrNull(0)?.trim().orEmpty()
            val id = when (rawId) {
                LEGACY_SETTINGS -> ID_MENU
                LEGACY_STICKERS -> ID_GIF
                else -> rawId
            }
            val label = LABEL_MAP[id] ?: return@forEach
            if (seen.add(id)) {
                val visible = parts.getOrNull(1) != "0"
                parsed.add(ToolbarItemState(id, label, visible))
            }
        }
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
