package com.cangvoice.ime.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Unified resolver for the Enter key's visible label AND tap behavior so the
 * keycap never displays "傳送" / "搜尋" while inserting a newline instead.
 */
object EnterKeyLogic {
    enum class Kind {
        NEWLINE,
        SEARCH,
        SEND,
        GO,
        NEXT,
        DONE,
        CUSTOM_ACTION
    }

    data class Decision(
        val kind: Kind,
        val label: String?,
        val actionIdToPerform: Int?
    )

    fun resolve(
        imeOptions: Int,
        inputType: Int,
        actionId: Int,
        actionLabel: CharSequence? = null,
        preferSendInMultiline: Boolean = true
    ): Decision {
        // Explicit custom action ID from host app always takes precedence
        if (actionId != 0) {
            val customLabel = actionLabel?.toString()?.trim()?.takeIf { it.isNotEmpty() && it.length <= 6 }
            return Decision(
                kind = Kind.CUSTOM_ACTION,
                label = customLabel ?: labelForAction(imeOptions and EditorInfo.IME_MASK_ACTION) ?: "確定",
                actionIdToPerform = actionId
            )
        }

        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        val noEnterAction = (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val isMultiLine = (inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0

        return when (action) {
            EditorInfo.IME_ACTION_SEND -> {
                if (!noEnterAction || preferSendInMultiline) {
                    Decision(Kind.SEND, "傳送", EditorInfo.IME_ACTION_SEND)
                } else {
                    Decision(Kind.NEWLINE, null, null)
                }
            }
            EditorInfo.IME_ACTION_SEARCH -> {
                if (!noEnterAction || !isMultiLine) {
                    Decision(Kind.SEARCH, "搜尋", EditorInfo.IME_ACTION_SEARCH)
                } else {
                    Decision(Kind.NEWLINE, null, null)
                }
            }
            EditorInfo.IME_ACTION_GO -> {
                if (!noEnterAction || !isMultiLine) {
                    Decision(Kind.GO, "前往", EditorInfo.IME_ACTION_GO)
                } else {
                    Decision(Kind.NEWLINE, null, null)
                }
            }
            EditorInfo.IME_ACTION_NEXT -> {
                if (!noEnterAction || !isMultiLine) {
                    Decision(Kind.NEXT, "下個", EditorInfo.IME_ACTION_NEXT)
                } else {
                    Decision(Kind.NEWLINE, null, null)
                }
            }
            EditorInfo.IME_ACTION_DONE -> {
                if (!noEnterAction || !isMultiLine) {
                    Decision(Kind.DONE, "完成", EditorInfo.IME_ACTION_DONE)
                } else {
                    Decision(Kind.NEWLINE, null, null)
                }
            }
            else -> Decision(Kind.NEWLINE, null, null)
        }
    }

    private fun labelForAction(action: Int): String? = when (action) {
        EditorInfo.IME_ACTION_SEARCH -> "搜尋"
        EditorInfo.IME_ACTION_SEND -> "傳送"
        EditorInfo.IME_ACTION_GO -> "前往"
        EditorInfo.IME_ACTION_NEXT -> "下個"
        EditorInfo.IME_ACTION_DONE -> "完成"
        else -> null
    }
}
