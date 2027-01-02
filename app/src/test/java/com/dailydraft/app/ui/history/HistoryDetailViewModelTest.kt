package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.repository.DailyQuizRepository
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryDetailViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeDailyQuizRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeDailyQuizRepository()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsQuizByDateKeyAndHandlesNotFound() =
        runTest {
            val quiz = sampleQuiz("2027-01-02")
            repository.upsert(quiz)

            val vm = HistoryDetailViewModel(repository)
            vm.load("2027-01-02")
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            assertEquals("2027-01-02", vm.uiState.value.dateKey)
            assertEquals(quiz, ready.quiz)

            vm.load("2026-12-31")
            runCurrent()
            assertEquals("2026-12-31", vm.uiState.value.dateKey)
            assertTrue(vm.uiState.value.loadState is HistoryDetailLoadState.NotFound)
        }

    @Test
    fun switchingDateKeyObservesUpdatedRecord() =
        runTest {
            val vm = HistoryDetailViewModel(repository)
            vm.load("2027-01-02")
            runCurrent()
            assertTrue(vm.uiState.value.loadState is HistoryDetailLoadState.NotFound)

            val quiz = sampleQuiz("2027-01-02")
            repository.upsert(quiz)
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            assertEquals(quiz, ready.quiz)
        }

    private fun sampleQuiz(dateKey: String): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_8_0,
            questions =
                (0 until 10).map { i ->
                    McqQuestion(
                        index = i,
                        category = QuestionCategory.READING,
                        passage = "Passage $i",
                        stem = "Stem $i",
                        options = listOf("A", "B", "C", "D"),
                        correctOptionIndex = 1,
                        explanationZh = "解析 $i",
                        selectedOptionIndex = 1,
                    )
                },
            translationPrompt =
                TranslationPrompt(
                    chinesePrompt = "題目",
                    referenceTranslations = listOf("Ref."),
                ),
            selfChecked = true,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 100L,
            completedAt = 200L,
        )

    private class FakeDailyQuizRepository : DailyQuizRepository {
        private val state = MutableStateFlow<Map<String, DailyQuiz>>(emptyMap())

        override fun observeAll(): Flow<List<DailyQuiz>> =
            state.map { map -> map.values.sortedByDescending { it.dateKey } }

        override fun observeByDate(dateKey: String): Flow<DailyQuiz?> = state.map { it[dateKey] }

        override suspend fun getByDate(dateKey: String): DailyQuiz? = state.value[dateKey]

        override suspend fun upsert(quiz: DailyQuiz) {
            state.value = state.value + (quiz.dateKey to quiz)
        }

        override suspend fun deleteByDate(dateKey: String) {
            state.value = state.value - dateKey
        }
    }
}
