package com.cangvoice.ime.ime

import kotlin.math.abs

/**
 * Pure decision logic for InputMethodService.onUpdateSelection().
 * Fixes the classic Android IME cursor-teleport bug where tapping or moving the cursor
 * mid-sentence leaves a stale composing buffer/span at the old position, causing
 * subsequent English/Chinese input to jump back to an earlier spot in the sentence.
 */
object SelectionSyncLogic {
    enum class Action {
        /** Cursor moved naturally with our own composing edit; keep composing alive. */
        KEEP_COMPOSING,
        /** Cursor moved/selected outside composing span; finish composing & clear buffers. */
        RESET_COMPOSING,
        /** Idle cursor jump or selection change; clear stale associations & N-gram context. */
        RESET_CONTEXT_ONLY,
        /** No state change needed. */
        NO_OP
    }

    const val ASYNC_CALLBACK_GRACE_MS = 120L

    fun evaluate(
        hasLocalComposing: Boolean,
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
        msSinceLastComposingEdit: Long,
        msSinceLastLocalEdit: Long
    ): Action {
        val hasSelectionRange = newSelStart != newSelEnd
        val cursorMoved = oldSelStart != newSelStart || oldSelEnd != newSelEnd

        if (hasLocalComposing) {
            if (hasSelectionRange) return Action.RESET_COMPOSING

            // Editor reports an active composing span: cursor must sit at its trailing edge
            if (candidatesStart >= 0 && candidatesEnd >= 0) {
                return if (newSelStart != candidatesEnd || newSelEnd != candidatesEnd) {
                    Action.RESET_COMPOSING
                } else {
                    Action.KEEP_COMPOSING
                }
            }

            // Editor reports no composing span (-1, -1) while we think we are composing:
            // Only ignore if it looks like an immediate in-flight async callback from a 1-char edit.
            val jumpedFar = abs(newSelStart - oldSelStart) > 1
            return if (jumpedFar || msSinceLastComposingEdit > ASYNC_CALLBACK_GRACE_MS) {
                Action.RESET_COMPOSING
            } else {
                Action.KEEP_COMPOSING
            }
        }

        if (hasSelectionRange) return Action.RESET_CONTEXT_ONLY
        if (cursorMoved && (abs(newSelStart - oldSelStart) > 1 || msSinceLastLocalEdit > ASYNC_CALLBACK_GRACE_MS)) {
            return Action.RESET_CONTEXT_ONLY
        }
        return Action.NO_OP
    }
}
