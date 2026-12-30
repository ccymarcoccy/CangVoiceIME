package com.cangvoice.ime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalPhraseLearnerTest {

    @Test
    fun learnsBigramAndPrioritizesFrequentNextWord() {
        val learner = PersonalPhraseLearner()
        val now = 1_700_000_000_000L
        learner.recordTransition(null, "返", "學", now)
        learner.recordTransition(null, "返", "公司", now)
        learner.recordTransition(null, "返", "公司", now + 1000)

        val preds = learner.predict(null, "返", maxResults = 5, nowMs = now + 2000)
        assertEquals("公司", preds.first())
        assertTrue(preds.contains("學"))
    }

    @Test
    fun trigramContextOutranksGenericBigram() {
        val learner = PersonalPhraseLearner()
        val now = 1_700_000_000_000L
        // Generic habit: 開 -> 燈 (x3)
        repeat(3) { learner.recordTransition("幫我", "開", "燈", now) }
        // Specific habit: 今日 + 開 -> meeting (x2)
        repeat(2) { learner.recordTransition("今日", "開", "meeting", now) }

        val withToday = learner.predict("今日", "開", maxResults = 5, nowMs = now + 5000)
        assertEquals("meeting", withToday.first())

        val withHelp = learner.predict("幫我", "開", maxResults = 5, nowMs = now + 5000)
        assertEquals("燈", withHelp.first())
    }

    @Test
    fun serializesAndRestoresAccurately() {
        val learner = PersonalPhraseLearner()
        val now = 1_700_000_000_000L
        learner.recordTransition("你", "食", "咗飯未", now)
        learner.recordSequence("see you tomorrow", now)

        val json = learner.serialize()
        val restored = PersonalPhraseLearner()
        restored.loadFromJson(json)

        assertEquals("咗飯未", restored.predict("你", "食", nowMs = now).first())
        assertEquals("you", restored.predict(null, "see", nowMs = now).first())
        assertEquals("tomorrow", restored.predict("see", "you", nowMs = now).first())
        assertTrue(restored.totalPairCount() >= 4)
    }

    @Test
    fun clearRemovesAllLearnedTransitions() {
        val learner = PersonalPhraseLearner()
        learner.recordTransition(null, "收", "工")
        assertTrue(learner.totalPairCount() > 0)
        learner.clear()
        assertEquals(0, learner.totalPairCount())
        assertTrue(learner.predict(null, "收").isEmpty())
    }
}
