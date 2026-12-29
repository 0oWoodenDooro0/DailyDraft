package com.dailydraft.app.ui.vocab

import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.VocabularySaveResult
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VocabViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeVocabularyRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeVocabularyRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsItemsComputesCountsAndFiltersByMasteryStage() =
        runTest {
            repository.seed(
                item(1L, "resilient", MasteryStage.NEW),
                item(2L, "mitigate", MasteryStage.PRACTICING, practiceCount = 2),
                item(3L, "prudent", MasteryStage.PRACTICING, practiceCount = 1),
                item(4L, "articulate", MasteryStage.MASTERED, practiceCount = 4),
            )

            val vm = VocabViewModel(repository)
            runCurrent()

            val initial = vm.uiState.value
            assertFalse(initial.isLoading)
            assertEquals(4, initial.filteredItems.size)
            assertEquals(4, initial.countFor(VocabFilter.ALL))
            assertEquals(1, initial.countFor(VocabFilter.NEW))
            assertEquals(2, initial.countFor(VocabFilter.PRACTICING))
            assertEquals(1, initial.countFor(VocabFilter.MASTERED))

            vm.selectFilter(VocabFilter.PRACTICING)
            runCurrent()
            assertEquals(
                listOf(2L, 3L),
                vm.uiState.value.filteredItems
                    .map { it.id },
            )

            vm.selectFilter(VocabFilter.MASTERED)
            runCurrent()
            assertEquals(
                listOf(4L),
                vm.uiState.value.filteredItems
                    .map { it.id },
            )

            vm.selectFilter(VocabFilter.NEW)
            runCurrent()
            assertEquals(
                listOf(1L),
                vm.uiState.value.filteredItems
                    .map { it.id },
            )
        }

    @Test
    fun manualStageUpdateAndDeleteUpdateStateAndCounts() =
        runTest {
            repository.seed(
                item(1L, "resilient", MasteryStage.NEW),
                item(2L, "mitigate", MasteryStage.PRACTICING),
            )

            val vm = VocabViewModel(repository)
            runCurrent()

            vm.updateStage(1L, MasteryStage.MASTERED)
            runCurrent()
            assertEquals(0, vm.uiState.value.countFor(VocabFilter.NEW))
            assertEquals(1, vm.uiState.value.countFor(VocabFilter.MASTERED))
            assertEquals(MasteryStage.MASTERED, repository.getItem(1L)?.stage)

            // Manual downgrade from MASTERED back to PRACTICING is allowed
            vm.updateStage(1L, MasteryStage.PRACTICING)
            runCurrent()
            assertEquals(2, vm.uiState.value.countFor(VocabFilter.PRACTICING))
            assertEquals(0, vm.uiState.value.countFor(VocabFilter.MASTERED))

            vm.deleteItem(2L)
            runCurrent()
            assertEquals(1, vm.uiState.value.countFor(VocabFilter.ALL))
            assertTrue(
                vm.uiState.value.filteredItems
                    .map { it.id } == listOf(1L),
            )
        }

    private fun item(
        id: Long,
        expression: String,
        stage: MasteryStage,
        practiceCount: Int = 0,
    ) = VocabularyItem(
        id = id,
        expression = expression,
        normalizedExpression = ExpressionNormalizer.normalize(expression),
        explanation = "Explanation for $expression",
        exampleSentence = "Example using $expression.",
        sourceEntryId = 10L,
        sourceReviewId = 20L,
        stage = stage,
        practiceCount = practiceCount,
        lastPracticedAt = if (practiceCount > 0) 5_000L else null,
        createdAt = id * 1_000L,
    )

    private class FakeVocabularyRepository : VocabularyRepository {
        private val items = MutableStateFlow<List<VocabularyItem>>(emptyList())

        fun seed(vararg seeded: VocabularyItem) {
            items.value = seeded.toList()
        }

        override fun observeItems(stage: MasteryStage?): Flow<List<VocabularyItem>> =
            items.map { list -> if (stage == null) list else list.filter { it.stage == stage } }

        override suspend fun getAllItems(): List<VocabularyItem> = items.value

        override suspend fun getItem(id: Long): VocabularyItem? = items.value.firstOrNull { it.id == id }

        override suspend fun getItemByNormalizedExpression(expression: String): VocabularyItem? =
            items.value.firstOrNull { it.normalizedExpression == ExpressionNormalizer.normalize(expression) }

        override suspend fun saveUpgrade(
            upgrade: VocabularyUpgrade,
            sourceEntryId: Long?,
            sourceReviewId: Long?,
            createdAt: Long,
        ): VocabularySaveResult = VocabularySaveResult.Failed("Not used in vocab VM test.")

        override suspend fun updateStage(
            id: Long,
            stage: MasteryStage,
        ) {
            items.value = items.value.map { if (it.id == id) it.copy(stage = stage) else it }
        }

        override suspend fun deleteItem(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }

        override suspend fun recordUsageIfFirstForEntry(
            vocabItemId: Long,
            entryId: Long,
            detectedAt: Long,
        ): Boolean = false
    }
}
