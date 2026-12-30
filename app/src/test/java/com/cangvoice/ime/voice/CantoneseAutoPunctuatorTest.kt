package com.cangvoice.ime.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class CantoneseAutoPunctuatorTest {

    @Test
    fun appendsQuestionMarkForHongKongCantoneseQuestions() {
        assertEquals("你食咗飯未？", CantoneseAutoPunctuator.apply("你食咗飯未", isEnglishMode = false))
        assertEquals("聽日幾點見？", CantoneseAutoPunctuator.apply("聽日幾點見", isEnglishMode = false))
        assertEquals("點解今日落雨？", CantoneseAutoPunctuator.apply("點解今日落雨", isEnglishMode = false))
        assertEquals("咁樣做可唔可以？", CantoneseAutoPunctuator.apply("咁樣做可唔可以", isEnglishMode = false))
    }

    @Test
    fun appendsPeriodForDeclarativeCantoneseSentences() {
        assertEquals("我今日返公司開會。", CantoneseAutoPunctuator.apply("我今日返公司開會", isEnglishMode = false))
    }

    @Test
    fun neverDoublesExistingSpokenPunctuation() {
        assertEquals("你食咗飯未？", CantoneseAutoPunctuator.apply("你食咗飯未？", isEnglishMode = false))
        assertEquals("我今日好開心。", CantoneseAutoPunctuator.apply("我今日好開心。", isEnglishMode = false))
        assertEquals("你好，", CantoneseAutoPunctuator.apply("你好，", isEnglishMode = false))
        assertEquals("第一行\n", CantoneseAutoPunctuator.apply("第一行\n", isEnglishMode = false))
    }

    @Test
    fun handlesEnglishQuestionsAndStatements() {
        assertEquals("Where are we meeting?", CantoneseAutoPunctuator.apply("Where are we meeting", isEnglishMode = true))
        assertEquals("I will arrive soon.", CantoneseAutoPunctuator.apply("I will arrive soon", isEnglishMode = true))
    }
}
