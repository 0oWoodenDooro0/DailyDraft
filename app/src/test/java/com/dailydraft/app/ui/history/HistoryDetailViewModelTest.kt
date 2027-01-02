package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.SkillPillar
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

    @Test
    fun completedQuizComputesDailyResultSummaryWithDeltasAndWeaknesses() =
        runTest {
            repository.upsert(sampleQuiz(dateKey = "2026-12-31", correctCount = 6))
            repository.upsert(sampleQuiz(dateKey = "2027-01-01", correctCount = 8))
            val targetQuiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    correctCount = 9,
                    focusArea = FocusArea.ACADEMIC_COLLOCATIONS,
                    category = QuestionCategory.VOCABULARY,
                    evaluation =
                        TranslationEvaluation(
                            verdict = TranslationVerdict.CLOSE,
                            feedbackZh = "接近但可更自然",
                            tipsZh = listOf("檢查搭配"),
                            referenceTranslations = listOf("Ref."),
                            evaluatedAt = 300L,
                            modelId = "gemini-3-flash-preview",
                            weakFocusAreas = listOf(FocusArea.CORE_MEANING_ACCURACY),
                        ),
                )
            repository.upsert(targetQuiz)

            val vm = HistoryDetailViewModel(repository)
            vm.load("2027-01-02")
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            val summary = ready.dailyResultSummary!!
            assertTrue(summary.isCompleted)
            assertFalse(summary.isPerfectScore)
            assertEquals(90, summary.mcqAccuracyPercent)
            assertEquals(10, summary.deltaVsPreviousPercent)
            assertEquals(20, summary.deltaVsRecentAveragePercent)
            assertEquals(9, summary.firstMissedQuestionIndex)
            assertTrue(summary.weaknesses.any { it.focusArea == FocusArea.ACADEMIC_COLLOCATIONS })
            assertTrue(summary.weaknesses.any { it.focusArea == FocusArea.CORE_MEANING_ACCURACY })
        }

    @Test
    fun perfectScoreQuizMarksSummaryPerfectWithNoWeaknesses() =
        runTest {
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    correctCount = 10,
                    focusArea = FocusArea.MAIN_IDEA_AND_PURPOSE,
                    evaluation =
                        TranslationEvaluation(
                            verdict = TranslationVerdict.PASS,
                            feedbackZh = "表現極佳",
                            tipsZh = emptyList(),
                            referenceTranslations = listOf("Ref."),
                            evaluatedAt = 300L,
                            modelId = "gemini-3-flash-preview",
                        ),
                )
            repository.upsert(quiz)

            val vm = HistoryDetailViewModel(repository)
            vm.load("2027-01-02")
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            val summary = ready.dailyResultSummary!!
            assertTrue(summary.isPerfectScore)
            assertFalse(summary.hasWeaknesses)
            assertNull(summary.firstMissedQuestionIndex)
        }

    @Test
    fun inProgressQuizExposesNullDailyResultSummary() =
        runTest {
            val quiz = sampleQuiz(dateKey = "2027-01-02", correctCount = 5, completedAt = null)
            repository.upsert(quiz)

            val vm = HistoryDetailViewModel(repository)
            vm.load("2027-01-02")
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            assertNull(ready.dailyResultSummary)
        }

    @Test
    fun legacyQuizWithoutFocusAreaFallsBackToPillarLabels() =
        runTest {
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    correctCount = 8,
                    focusArea = null,
                    category = QuestionCategory.GRAMMAR,
                    evaluation =
                        TranslationEvaluation(
                            verdict = TranslationVerdict.NEEDS_WORK,
                            feedbackZh = "需要加強",
                            tipsZh = listOf("注意文法"),
                            referenceTranslations = listOf("Ref."),
                            evaluatedAt = 300L,
                            modelId = "gemini-3-flash-preview",
                            weakFocusAreas = emptyList(),
                        ),
                )
            repository.upsert(quiz)

            val vm = HistoryDetailViewModel(repository)
            vm.load("2027-01-02")
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            val summary = ready.dailyResultSummary!!
            val grammarWeakness = summary.weaknesses.firstOrNull { it.pillar == SkillPillar.GRAMMAR }
            assertNotNull(grammarWeakness)
            assertNull(grammarWeakness!!.focusArea)
            assertEquals(SkillPillar.GRAMMAR.displayLabel, grammarWeakness.label)
            assertTrue(grammarWeakness.reinforcementTipZh.isNotBlank())
            val translationWeakness = summary.weaknesses.firstOrNull { it.pillar == SkillPillar.TRANSLATION }
            assertNotNull(translationWeakness)
            assertNull(translationWeakness!!.focusArea)
        }

    private fun sampleQuiz(
        dateKey: String,
        correctCount: Int = 10,
        focusArea: FocusArea? = null,
        category: QuestionCategory = QuestionCategory.READING,
        evaluation: TranslationEvaluation? = null,
        completedAt: Long? = 200L,
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_8_0,
            questions =
                (0 until 10).map { i ->
                    val selected = if (i < correctCount) 1 else 0
                    McqQuestion(
                        index = i,
                        category = category,
                        focusArea = focusArea,
                        passage = if (category == QuestionCategory.READING) "Passage $i" else null,
                        stem = "Stem $i",
                        options = listOf("A", "B", "C", "D"),
                        correctOptionIndex = 1,
                        explanationZh = "解析 $i",
                        selectedOptionIndex = selected,
                    )
                },
            translationPrompt =
                TranslationPrompt(
                    chinesePrompt = "題目",
                    referenceTranslations = listOf("Ref."),
                ),
            translationEvaluation = evaluation,
            selfChecked = evaluation == null && completedAt != null,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 100L,
            completedAt = completedAt,
        )

    private class FakeDailyQuizRepository : DailyQuizRepository {
        private val state = MutableStateFlow<Map<String, DailyQuiz>>(emptyMap())

        override fun observeAll(): Flow<List<DailyQuiz>> =
            state.map { map -> map.values.sortedByDescending { it.dateKey } }

        override fun observeByDate(dateKey: String): Flow<DailyQuiz?> = state.map { it[dateKey] }

        override suspend fun getAll(): List<DailyQuiz> = state.value.values.sortedByDescending { it.dateKey }

        override suspend fun getByDate(dateKey: String): DailyQuiz? = state.value[dateKey]

        override suspend fun upsert(quiz: DailyQuiz) {
            state.value = state.value + (quiz.dateKey to quiz)
        }

        override suspend fun deleteByDate(dateKey: String) {
            state.value = state.value - dateKey
        }
    }
}
