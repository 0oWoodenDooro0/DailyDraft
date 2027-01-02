package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val fixedClock = Clock.fixed(Instant.parse("2027-01-03T08:00:00Z"), ZoneId.of("UTC"))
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
    fun emptyHistoryReturnsZeroStatsAndEmptyList() =
        runTest {
            val vm = HistoryViewModel(repository, fixedClock)
            runCurrent()

            val state = vm.uiState.value
            assertFalse(state.isLoading)
            assertTrue(state.quizzes.isEmpty())
            assertEquals(0, state.stats.practiceStreak)
            assertEquals(0, state.stats.completedQuizCount)
            assertNull(state.stats.mcqAccuracyPercent)
            assertNull(state.stats.translationPassRatePercent)
        }

    @Test
    fun emitsReverseChronologicalQuizzesAndAccurateStats() =
        runTest {
            val vm = HistoryViewModel(repository, fixedClock)
            runCurrent()

            val quizDay1 =
                sampleQuiz(
                    dateKey = "2027-01-01",
                    correctCount = 8,
                    verdict = TranslationVerdict.PASS,
                    completedAt = 1_000L,
                )
            val quizDay2 =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    correctCount = 6,
                    verdict = TranslationVerdict.NEEDS_WORK,
                    completedAt = 2_000L,
                )
            val quizDay3Incomplete =
                sampleQuiz(
                    dateKey = "2027-01-03",
                    correctCount = 0,
                    answeredCount = 0,
                    verdict = null,
                    completedAt = null,
                )

            // Insert out of order to ensure ViewModel keeps reverse-chronological sorting.
            repository.setQuizzes(listOf(quizDay1, quizDay3Incomplete, quizDay2))
            runCurrent()

            val state = vm.uiState.value
            assertFalse(state.isLoading)
            assertEquals(listOf("2027-01-03", "2027-01-02", "2027-01-01"), state.quizzes.map { it.dateKey })
            // Today incomplete preserves streak ending yesterday (Jan 1 + Jan 2 = 2).
            assertEquals(2, state.stats.practiceStreak)
            assertEquals(2, state.stats.completedQuizCount)
            assertEquals(70, state.stats.mcqAccuracyPercent)
            assertEquals(50, state.stats.translationPassRatePercent)
        }

    private fun sampleQuiz(
        dateKey: String,
        correctCount: Int,
        answeredCount: Int = 10,
        verdict: TranslationVerdict?,
        completedAt: Long?,
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions =
                (0 until 10).map { i ->
                    val selected =
                        when {
                            i >= answeredCount -> null
                            i < correctCount -> 0
                            else -> 1
                        }
                    McqQuestion(
                        index = i,
                        category = QuestionCategory.VOCABULARY,
                        stem = "Stem $i",
                        options = listOf("A", "B", "C", "D"),
                        correctOptionIndex = 0,
                        explanationZh = "解析",
                        selectedOptionIndex = selected,
                    )
                },
            translationPrompt =
                TranslationPrompt(
                    chinesePrompt = "中文題目",
                    referenceTranslations = listOf("Reference."),
                ),
            translationEvaluation =
                verdict?.let {
                    TranslationEvaluation(
                        verdict = it,
                        feedbackZh = "回饋",
                        tipsZh = listOf("提示"),
                        referenceTranslations = listOf("Reference."),
                        evaluatedAt = 1_000L,
                        modelId = "gemini-3.5-flash-lite",
                    )
                },
            generationModelId = "gemini-3-flash-preview",
            createdAt = 500L,
            completedAt = completedAt,
        )

    private class FakeDailyQuizRepository : DailyQuizRepository {
        private val state = MutableStateFlow<List<DailyQuiz>>(emptyList())

        fun setQuizzes(list: List<DailyQuiz>) {
            state.value = list
        }

        override fun observeAll(): Flow<List<DailyQuiz>> = state

        override fun observeByDate(dateKey: String): Flow<DailyQuiz?> =
            state.map { list -> list.firstOrNull { it.dateKey == dateKey } }

        override suspend fun getByDate(dateKey: String): DailyQuiz? = state.value.firstOrNull { it.dateKey == dateKey }

        override suspend fun upsert(quiz: DailyQuiz) {
            state.value = state.value.filterNot { it.dateKey == quiz.dateKey } + quiz
        }

        override suspend fun deleteByDate(dateKey: String) {
            state.value = state.value.filterNot { it.dateKey == dateKey }
        }
    }
}
