package com.cangvoice.ime.model

/**
 * Display style for Cangjie keycaps.
 */
enum class KeycapLayout(val id: String, val displayName: String) {
    RADICAL_PRIMARY("radical_primary", "字根主＋英文副"),
    ENGLISH_PRIMARY("english_primary", "英文主＋字根副"),
    RADICAL_ONLY("radical_only", "純倉頡字根");

    companion object {
        fun fromId(id: String?): KeycapLayout =
            values().firstOrNull { it.id == id } ?: RADICAL_PRIMARY
    }
}
