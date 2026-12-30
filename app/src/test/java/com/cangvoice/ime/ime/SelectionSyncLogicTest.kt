package com.cangvoice.ime.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionSyncLogicTest {

    @Test
    fun keepsComposingWhenCursorAdvancesAtEndOfComposingSpan() {
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = true,
            oldSelStart = 3,
            oldSelEnd = 3,
            newSelStart = 4,
            newSelEnd = 4,
            candidatesStart = 2,
            candidatesEnd = 4,
            msSinceLastComposingEdit = 10L,
            msSinceLastLocalEdit = 10L
        )
        assertEquals(SelectionSyncLogic.Action.KEEP_COMPOSING, action)
    }

    @Test
    fun resetsComposingWhenUserTapsElsewhereInChineseSentence() {
        // User typed English "hi" at [2..4], then tapped index 8 after Chinese text
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = true,
            oldSelStart = 4,
            oldSelEnd = 4,
            newSelStart = 8,
            newSelEnd = 8,
            candidatesStart = 2,
            candidatesEnd = 4,
            msSinceLastComposingEdit = 250L,
            msSinceLastLocalEdit = 250L
        )
        assertEquals(SelectionSyncLogic.Action.RESET_COMPOSING, action)
    }

    @Test
    fun resetsComposingWhenUserTapsInsideComposingSpan() {
        // User typed "hello" at [2..7], then tapped between 'e' and 'l' (index 4)
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = true,
            oldSelStart = 7,
            oldSelEnd = 7,
            newSelStart = 4,
            newSelEnd = 4,
            candidatesStart = 2,
            candidatesEnd = 7,
            msSinceLastComposingEdit = 40L,
            msSinceLastLocalEdit = 40L
        )
        assertEquals(SelectionSyncLogic.Action.RESET_COMPOSING, action)
    }

    @Test
    fun resetsComposingWhenEditorClearsSpanOnTap() {
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = true,
            oldSelStart = 5,
            oldSelEnd = 5,
            newSelStart = 9,
            newSelEnd = 9,
            candidatesStart = -1,
            candidatesEnd = -1,
            msSinceLastComposingEdit = 20L,
            msSinceLastLocalEdit = 20L
        )
        assertEquals(SelectionSyncLogic.Action.RESET_COMPOSING, action)
    }

    @Test
    fun ignoresImmediateStaleCallbackFromJustCommittedSpace() {
        // Right after committing space (old 4 -> new 5) and starting new composing letter within 15ms
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = true,
            oldSelStart = 4,
            oldSelEnd = 4,
            newSelStart = 5,
            newSelEnd = 5,
            candidatesStart = -1,
            candidatesEnd = -1,
            msSinceLastComposingEdit = 15L,
            msSinceLastLocalEdit = 15L
        )
        assertEquals(SelectionSyncLogic.Action.KEEP_COMPOSING, action)
    }

    @Test
    fun resetsContextWhenIdleUserTapsDifferentSpotInSentence() {
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = false,
            oldSelStart = 6,
            oldSelEnd = 6,
            newSelStart = 2,
            newSelEnd = 2,
            candidatesStart = -1,
            candidatesEnd = -1,
            msSinceLastComposingEdit = 5000L,
            msSinceLastLocalEdit = 500L
        )
        assertEquals(SelectionSyncLogic.Action.RESET_CONTEXT_ONLY, action)
    }

    @Test
    fun noOpOnNormalSingleCharCommitWhenIdle() {
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = false,
            oldSelStart = 4,
            oldSelEnd = 4,
            newSelStart = 5,
            newSelEnd = 5,
            candidatesStart = -1,
            candidatesEnd = -1,
            msSinceLastComposingEdit = 5000L,
            msSinceLastLocalEdit = 15L
        )
        assertEquals(SelectionSyncLogic.Action.NO_OP, action)
    }

    @Test
    fun keepsComposingWhenCangjiePreviewCollapsesInContinuousSentence() {
        // Preview shrank from "一月中" (len 3) -> "而" (len 1), delta = -2
        val action = SelectionSyncLogic.evaluate(
            hasLocalComposing = true,
            oldSelStart = 10,
            oldSelEnd = 10,
            newSelStart = 8,
            newSelEnd = 8,
            candidatesStart = -1,
            candidatesEnd = -1,
            msSinceLastComposingEdit = 35L,
            msSinceLastLocalEdit = 35L,
            expectedComposingDelta = -2
        )
        assertEquals(SelectionSyncLogic.Action.KEEP_COMPOSING, action)
    }
}
