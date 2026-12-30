package com.cangvoice.ime.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnterKeyLogicTest {

    @Test
    fun sendInMultilineWithNoEnterFlagUsesSendWhenPreferred() {
        val decision = EnterKeyLogic.resolve(
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            actionId = 0,
            preferSendInMultiline = true
        )
        assertEquals(EnterKeyLogic.Kind.SEND, decision.kind)
        assertEquals("傳送", decision.label)
        assertEquals(EditorInfo.IME_ACTION_SEND, decision.actionIdToPerform)
    }

    @Test
    fun sendInMultilineWithNoEnterFlagShowsNewlineWhenDisabled() {
        val decision = EnterKeyLogic.resolve(
            imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            actionId = 0,
            preferSendInMultiline = false
        )
        assertEquals(EnterKeyLogic.Kind.NEWLINE, decision.kind)
        assertNull(decision.label)
        assertNull(decision.actionIdToPerform)
    }

    @Test
    fun sendWithoutNoEnterFlagStillDefaultsToNewline() {
        val decision = EnterKeyLogic.resolve(
            imeOptions = EditorInfo.IME_ACTION_SEND,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            actionId = 0
        )
        assertEquals(EnterKeyLogic.Kind.NEWLINE, decision.kind)
        assertNull(decision.label)
        assertNull(decision.actionIdToPerform)
    }

    @Test
    fun multilineNotesWithNoEnterFlagAndDoneShowsNewline() {
        val decision = EnterKeyLogic.resolve(
            imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            actionId = 0,
            preferSendInMultiline = true
        )
        assertEquals(EnterKeyLogic.Kind.NEWLINE, decision.kind)
        assertNull(decision.actionIdToPerform)
    }

    @Test
    fun singleLineSearchAlwaysTriggersSearch() {
        val decision = EnterKeyLogic.resolve(
            imeOptions = EditorInfo.IME_ACTION_SEARCH,
            inputType = InputType.TYPE_CLASS_TEXT,
            actionId = 0
        )
        assertEquals(EnterKeyLogic.Kind.SEARCH, decision.kind)
        assertEquals("搜尋", decision.label)
        assertEquals(EditorInfo.IME_ACTION_SEARCH, decision.actionIdToPerform)
    }

    @Test
    fun customActionIdTakesPrecedence() {
        val decision = EnterKeyLogic.resolve(
            imeOptions = EditorInfo.IME_ACTION_UNSPECIFIED,
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE,
            actionId = 42,
            actionLabel = "送出"
        )
        assertEquals(EnterKeyLogic.Kind.CUSTOM_ACTION, decision.kind)
        assertEquals("送出", decision.label)
        assertEquals(42, decision.actionIdToPerform)
    }
}
