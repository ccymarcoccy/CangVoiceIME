package com.cangvoice.ime.model

/**
 * Keyboard input modes:
 * - Spacebar left/right short-swipe toggles strictly between CANGJIE <-> ENGLISH.
 * - NUMBER / Symbol pad is opened on demand via the ?123 button (and auto-selected
 *   for numeric/phone input fields).
 */
enum class InputMode(val badgeLabel: String, val displayName: String) {
    CANGJIE("倉頡", "倉頡"),
    ENGLISH("QWERTY", "英文"),
    NUMBER("123", "數字");

    fun next(): InputMode = when (this) {
        CANGJIE -> ENGLISH
        ENGLISH -> CANGJIE
        NUMBER -> CANGJIE
    }

    fun prev(): InputMode = when (this) {
        CANGJIE -> ENGLISH
        ENGLISH -> CANGJIE
        NUMBER -> ENGLISH
    }

    companion object {
        fun fromName(name: String?): InputMode =
            values().firstOrNull { it.name == name } ?: CANGJIE
    }
}
