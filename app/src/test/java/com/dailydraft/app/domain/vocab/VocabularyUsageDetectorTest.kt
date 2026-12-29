package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyUsageDetectorTest {
    private fun item(
        id: Long,
        expression: String,
        stage: MasteryStage = MasteryStage.NEW,
    ) = VocabularyItem(
        id = id,
        expression = expression,
        normalizedExpression = ExpressionNormalizer.normalize(expression),
        explanation = "Explanation for $expression",
        exampleSentence = "Example using $expression.",
        stage = stage,
        createdAt = 1_000L,
    )

    @Test
    fun matchesExactWordCaseInsensitively() {
        val items = listOf(item(1L, "Resilient"), item(2L, "prudent"))
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "Staying RESILIENT during stressful exams takes practice.",
                items = items,
            )
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun matchesPluralAndThirdPersonSingularForms() {
        val items =
            listOf(
                item(1L, "habit"),
                item(2L, "approach"),
                item(3L, "strategy"),
                item(4L, "box"),
            )
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "Good habits and clear approaches rely on practical strategies stored in boxes.",
                items = items,
            )
        assertEquals(listOf(1L, 2L, 3L, 4L), matched.map { it.id })
    }

    @Test
    fun matchesPastTenseAndPastParticipleFormsIncludingConsonantDoublingAndYToIed() {
        val items =
            listOf(
                item(1L, "implement"),
                item(2L, "mitigate"),
                item(3L, "study"),
                item(4L, "plan"),
                item(5L, "stop"),
            )
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text =
                    "We implemented new rules, mitigated delays, studied hard, " +
                        "planned ahead, and stopped wasting time.",
                items = items,
            )
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L), matched.map { it.id })
    }

    @Test
    fun matchesProgressiveGerundFormsIncludingSilentEDropAndDoubling() {
        val items =
            listOf(
                item(1L, "implement"),
                item(2L, "mitigate"),
                item(3L, "plan"),
                item(4L, "study"),
            )
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "I am implementing changes, mitigating risks, planning trips, and studying daily.",
                items = items,
            )
        assertEquals(listOf(1L, 2L, 3L, 4L), matched.map { it.id })
    }

    @Test
    fun matchesMultiWordPhrasesWithArbitraryWhitespaceAndInflectedHeadVerb() {
        val items =
            listOf(
                item(1L, "make a decision"),
                item(2L, "take into account"),
                item(3L, "play a pivotal role"),
            )
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "After making   a\ndecision, she took into\taccount how mentors played a pivotal role.",
                items = items,
            )
        assertEquals(listOf(1L, 2L, 3L), matched.map { it.id })
    }

    @Test
    fun matchesMultiWordPhrasesWithPluralTailNoun() {
        val items = listOf(item(1L, "broaden my horizon"))
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "Studying abroad broadened my horizons significantly.",
                items = items,
            )
        assertEquals(listOf(1L), matched.map { it.id })
    }

    @Test
    fun repeatedOccurrencesInSameEntryReturnItemOnlyOnce() {
        val items = listOf(item(7L, "mitigate"))
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "To mitigate harm, we mitigated risks by mitigating early errors.",
                items = items,
            )
        assertEquals(listOf(7L), matched.map { it.id })
    }

    @Test
    fun rejectsSubstringMatchesInsideLargerWords() {
        val items =
            listOf(
                item(1L, "art"),
                item(2L, "use"),
                item(3L, "plan"),
            )
        val matched =
            VocabularyUsageDetector.detectUsedItems(
                text = "At the start of the article, the house was useful on a quiet planet needing explanation.",
                items = items,
            )
        assertTrue(matched.isEmpty())
    }

    @Test
    fun ignoresBlankAndPunctuationOnlyExpressionsAndEmptyText() {
        val items =
            listOf(
                item(1L, "   "),
                item(2L, "...---!"),
                item(3L, "resilient"),
            )
        assertTrue(VocabularyUsageDetector.detectUsedItems("Some resilient text.", items).map { it.id } == listOf(3L))
        assertTrue(VocabularyUsageDetector.detectUsedItems("   ", items).isEmpty())
    }
}
