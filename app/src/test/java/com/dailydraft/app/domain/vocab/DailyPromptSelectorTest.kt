package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DailyPromptSelectorTest {
    private fun item(
        id: Long,
        stage: MasteryStage = MasteryStage.NEW,
        practiceCount: Int = 0,
        lastPracticedAt: Long? = null,
    ) = VocabularyItem(
        id = id,
        expression = "expression $id",
        normalizedExpression = "expression $id",
        explanation = "Explanation $id",
        exampleSentence = "Example $id.",
        stage = stage,
        practiceCount = practiceCount,
        lastPracticedAt = lastPracticedAt,
        createdAt = id * 1_000L,
    )

    private val day1 = LocalDate.of(2026, 12, 27)
    private val day2 = LocalDate.of(2026, 12, 28)

    @Test
    fun emptyBankReturnsEmptyList() {
        assertTrue(DailyPromptSelector.select(emptyList(), day1).isEmpty())
    }

    @Test
    fun excludesMasteredItemsAndReturnsEmptyWhenOnlyMasteredExist() {
        val items =
            listOf(
                item(1L, stage = MasteryStage.MASTERED, practiceCount = 0),
                item(2L, stage = MasteryStage.MASTERED, practiceCount = 1),
            )
        assertTrue(DailyPromptSelector.select(items, day1).isEmpty())
    }

    @Test
    fun returnsAllEligibleItemsWhenFewerThanLimitExist() {
        val items =
            listOf(
                item(1L, stage = MasteryStage.NEW),
                item(2L, stage = MasteryStage.MASTERED),
                item(3L, stage = MasteryStage.PRACTICING, practiceCount = 2),
            )
        val selected = DailyPromptSelector.select(items, day1, swapIndex = 0)
        assertEquals(listOf(1L, 3L), selected.map { it.id })
    }

    @Test
    fun prioritizesLowestPracticeCountThenOldestLastPracticedAt() {
        val items =
            listOf(
                item(1L, stage = MasteryStage.PRACTICING, practiceCount = 5, lastPracticedAt = 100L),
                item(2L, stage = MasteryStage.PRACTICING, practiceCount = 1, lastPracticedAt = 500L),
                item(3L, stage = MasteryStage.PRACTICING, practiceCount = 1, lastPracticedAt = 200L),
                item(4L, stage = MasteryStage.NEW, practiceCount = 0, lastPracticedAt = null),
                item(5L, stage = MasteryStage.MASTERED, practiceCount = 0, lastPracticedAt = null),
            )
        val selected = DailyPromptSelector.select(items, day1, swapIndex = 0)
        assertEquals(listOf(4L, 3L, 2L), selected.map { it.id })
    }

    @Test
    fun selectionIsStableForSameDateAndSwapIndex() {
        val items = (1L..8L).map { item(it, stage = MasteryStage.NEW, practiceCount = 0) }
        val firstCall = DailyPromptSelector.select(items, day1, swapIndex = 0)
        val secondCall = DailyPromptSelector.select(items.reversed(), day1, swapIndex = 0)
        assertEquals(firstCall.map { it.id }, secondCall.map { it.id })
        assertEquals(3, firstCall.size)
    }

    @Test
    fun swapIndexRotatesToFreshSetWhenMoreThanLimitEligibleItemsExist() {
        val items = (1L..6L).map { item(it, stage = MasteryStage.NEW, practiceCount = 0) }
        val initial = DailyPromptSelector.select(items, day1, swapIndex = 0).map { it.id }
        val swapped = DailyPromptSelector.select(items, day1, swapIndex = 1).map { it.id }
        val wrapped = DailyPromptSelector.select(items, day1, swapIndex = 2).map { it.id }

        assertEquals(3, initial.size)
        assertEquals(3, swapped.size)
        assertNotEquals(initial, swapped)
        assertTrue(initial.intersect(swapped.toSet()).isEmpty())
        assertEquals(initial, wrapped)
    }

    @Test
    fun differentDatesProduceDeterministicButPotentiallyDifferentOrdersOnTies() {
        val items = (1L..12L).map { item(it, stage = MasteryStage.NEW, practiceCount = 0) }
        val onDay1 = DailyPromptSelector.select(items, day1, swapIndex = 0).map { it.id }
        val onDay2 = DailyPromptSelector.select(items, day2, swapIndex = 0).map { it.id }
        assertNotEquals(onDay1, onDay2)
    }
}
