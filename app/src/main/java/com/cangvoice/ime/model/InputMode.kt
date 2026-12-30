package com.cangvoice.ime.model

/**
 * The three primary keyboard modes cycled by short-swiping the spacebar.
 * Order: CANGJIE <-> ENGLISH <-> NUMBER (wrap-around).
 */
enum class InputMode(val badgeLabel: String, val displayName: String) {
    CANGJIE("倉頡", "倉頡"),
    ENGLISH("EN", "英文"),
    NUMBER("123", "數字");

    fun next(): InputMode = when (this) {
        CANGJIE -> ENGLISH
        ENGLISH -> NUMBER
        NUMBER -> CANGJIE
    }

    fun prev(): InputMode = when (this) {
        CANGJIE -> NUMBER
        ENGLISH -> CANGJIE
        NUMBER -> ENGLISH
    }

    companion object {
        fun fromName(name: String?): InputMode =
            values().firstOrNull { it.name == name } ?: CANGJIE
    }
}
