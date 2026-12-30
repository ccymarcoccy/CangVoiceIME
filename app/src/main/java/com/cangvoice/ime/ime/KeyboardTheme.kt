package com.cangvoice.ime.ime

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat
import com.cangvoice.ime.R

/**
 * Keyboard color palettes selectable in Settings (instant live apply).
 */
enum class KeyboardTheme(val id: String, val displayName: String) {
    SYSTEM("system", "跟隨系統（藍）"),
    ROYAL_PURPLE("purple", "深紫皇家"),
    OLED_BLACK("oled", "純黑 OLED"),
    MINT("mint", "清新薄荷"),
    SAKURA("sakura", "溫柔櫻花");

    companion object {
        fun fromId(id: String?): KeyboardTheme =
            values().firstOrNull { it.id == id } ?: SYSTEM
    }
}

data class KeyboardPalette(
    val bg: Int,
    val toolbarBg: Int,
    val keyBg: Int,
    val keyPressed: Int,
    val specialBg: Int,
    val specialPressed: Int,
    val accentBg: Int,
    val accentPressed: Int,
    val accentText: Int,
    val keyText: Int,
    val subText: Int,
    val shadow: Int,
    val spaceBg: Int,
    val pillBg: Int,
    val pillText: Int,
    val divider: Int,
    val popupBg: Int,
    val overlayBg: Int,
    val voiceActive: Int,
    val chipBg: Int,
    val chipText: Int,
    val iconTint: Int
) {
    companion object {
        fun resolve(context: Context, theme: KeyboardTheme): KeyboardPalette = when (theme) {
            KeyboardTheme.SYSTEM -> KeyboardPalette(
                bg = ContextCompat.getColor(context, R.color.kb_bg),
                toolbarBg = ContextCompat.getColor(context, R.color.kb_toolbar_bg),
                keyBg = ContextCompat.getColor(context, R.color.kb_key_bg),
                keyPressed = ContextCompat.getColor(context, R.color.kb_key_pressed),
                specialBg = ContextCompat.getColor(context, R.color.kb_key_special_bg),
                specialPressed = ContextCompat.getColor(context, R.color.kb_key_special_pressed),
                accentBg = ContextCompat.getColor(context, R.color.kb_key_accent_bg),
                accentPressed = ContextCompat.getColor(context, R.color.kb_key_accent_pressed),
                accentText = ContextCompat.getColor(context, R.color.kb_key_accent_text),
                keyText = ContextCompat.getColor(context, R.color.kb_key_text),
                subText = ContextCompat.getColor(context, R.color.kb_key_subtext),
                shadow = ContextCompat.getColor(context, R.color.kb_key_shadow),
                spaceBg = ContextCompat.getColor(context, R.color.kb_space_bg),
                pillBg = ContextCompat.getColor(context, R.color.kb_space_pill),
                pillText = ContextCompat.getColor(context, R.color.kb_space_pill_text),
                divider = ContextCompat.getColor(context, R.color.kb_divider),
                popupBg = ContextCompat.getColor(context, R.color.kb_popup_bg),
                overlayBg = ContextCompat.getColor(context, R.color.kb_voice_bg),
                voiceActive = ContextCompat.getColor(context, R.color.kb_voice_active),
                chipBg = ContextCompat.getColor(context, R.color.kb_chip_bg),
                chipText = ContextCompat.getColor(context, R.color.kb_chip_text),
                iconTint = ContextCompat.getColor(context, R.color.kb_icon_tint)
            )

            KeyboardTheme.ROYAL_PURPLE -> KeyboardPalette(
                bg = c("#1E1338"),
                toolbarBg = c("#160D2B"),
                keyBg = c("#32225C"),
                keyPressed = c("#4B3587"),
                specialBg = c("#261947"),
                specialPressed = c("#392869"),
                accentBg = c("#B388FF"),
                accentPressed = c("#9575CD"),
                accentText = c("#1A0B4E"),
                keyText = c("#F5F3FF"),
                subText = c("#B8A6E8"),
                shadow = c("#66000000"),
                spaceBg = c("#32225C"),
                pillBg = c("#422B78"),
                pillText = c("#EDE7F6"),
                divider = c("#352461"),
                popupBg = c("#4A3485"),
                overlayBg = c("#1B1033"),
                voiceActive = c("#FF8A80"),
                chipBg = c("#32225C"),
                chipText = c("#D1C4E9"),
                iconTint = c("#EDE7F6")
            )

            KeyboardTheme.OLED_BLACK -> KeyboardPalette(
                bg = c("#000000"),
                toolbarBg = c("#08080A"),
                keyBg = c("#1A1A1F"),
                keyPressed = c("#30303A"),
                specialBg = c("#121216"),
                specialPressed = c("#24242C"),
                accentBg = c("#64B5F6"),
                accentPressed = c("#42A5F5"),
                accentText = c("#001020"),
                keyText = c("#FFFFFF"),
                subText = c("#9E9EA8"),
                shadow = c("#00000000"),
                spaceBg = c("#1A1A1F"),
                pillBg = c("#1F2A36"),
                pillText = c("#90CAF9"),
                divider = c("#202026"),
                popupBg = c("#2C2C34"),
                overlayBg = c("#0B0B0E"),
                voiceActive = c("#FF6E6E"),
                chipBg = c("#1A1A1F"),
                chipText = c("#90CAF9"),
                iconTint = c("#E5E5EA")
            )

            KeyboardTheme.MINT -> KeyboardPalette(
                bg = c("#E6F4F1"),
                toolbarBg = c("#D8ECE7"),
                keyBg = c("#FFFFFF"),
                keyPressed = c("#CBE8E2"),
                specialBg = c("#C9E2DC"),
                specialPressed = c("#B2D3CB"),
                accentBg = c("#00897B"),
                accentPressed = c("#00695C"),
                accentText = c("#FFFFFF"),
                keyText = c("#123732"),
                subText = c("#4C7872"),
                shadow = c("#1F004D40"),
                spaceBg = c("#FFFFFF"),
                pillBg = c("#D1EFE9"),
                pillText = c("#00695C"),
                divider = c("#B8DBD3"),
                popupBg = c("#FFFFFF"),
                overlayBg = c("#EDF8F6"),
                voiceActive = c("#D93025"),
                chipBg = c("#FFFFFF"),
                chipText = c("#00796B"),
                iconTint = c("#1D524B")
            )

            KeyboardTheme.SAKURA -> KeyboardPalette(
                bg = c("#FCEEF3"),
                toolbarBg = c("#F7E1E9"),
                keyBg = c("#FFFFFF"),
                keyPressed = c("#F5D3E0"),
                specialBg = c("#F1D4DF"),
                specialPressed = c("#E5BACB"),
                accentBg = c("#D81B60"),
                accentPressed = c("#AD1457"),
                accentText = c("#FFFFFF"),
                keyText = c("#3F1827"),
                subText = c("#8C546A"),
                shadow = c("#1F880E4F"),
                spaceBg = c("#FFFFFF"),
                pillBg = c("#FADCE7"),
                pillText = c("#AD1457"),
                divider = c("#EAC6D4"),
                popupBg = c("#FFFFFF"),
                overlayBg = c("#FDF4F7"),
                voiceActive = c("#C62828"),
                chipBg = c("#FFFFFF"),
                chipText = c("#C2185B"),
                iconTint = c("#6B2D45")
            )
        }

        private fun c(hex: String): Int = Color.parseColor(hex)
    }
}
