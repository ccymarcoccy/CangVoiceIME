package com.cangvoice.ime.model

import org.junit.Assert.assertEquals
import org.junit.Test

class InputModeTest {

    @Test
    fun spacebarSwipeTogglesStrictlyBetweenCangjieAndEnglish() {
        assertEquals(InputMode.ENGLISH, InputMode.CANGJIE.next())
        assertEquals(InputMode.CANGJIE, InputMode.ENGLISH.next())
        assertEquals(InputMode.ENGLISH, InputMode.CANGJIE.prev())
        assertEquals(InputMode.CANGJIE, InputMode.ENGLISH.prev())
    }

    @Test
    fun swipeFromNumberPadExitsBackToTextMode() {
        assertEquals(InputMode.CANGJIE, InputMode.NUMBER.next())
        assertEquals(InputMode.ENGLISH, InputMode.NUMBER.prev())
    }
}
