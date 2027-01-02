package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.SkillPillar
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.model.TrendDirection
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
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
    private lateinit var difficultyRepository: FakeCategoryDifficultyRepository
    private lateinit var quizSettingsRepository: FakeQuizSettingsRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeDailyQuizRepository()
        difficultyRepository = FakeCategoryDifficultyRepository()
        quizSettingsRepository = FakeQuizSettingsRepository(QuizSettings(targetBand = TargetBand.BAND_7_5))
    }

    private fun createViewModel(): HistoryViewModel =
        HistoryViewModel(
            dailyQuizRepository = repository,
            categoryDifficultyRepository = difficultyRepository,
            quizSettingsRepository = quizSettingsRepository,
            clock = fixedClock,
        )

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun emptyHistoryReturnsZeroStatsAndEmptyList() =
        runTest {
            val vm = createViewModel()
            runCurrent()

            val state = vm.uiState.value
            assertFalse(state.isLoading)
            assertTrue(state.quizzes.isEmpty())
            assertEquals(0, state.stats.practiceStreak)
            assertEquals(0, state.stats.completedQuizCount)
            assertNull(state.stats.mcqAccuracyPercent)
            assertNull(state.stats.translationPassRatePercent)
            assertEquals(TrendWindow.RECENT_7, state.selectedWindow)
            assertEquals(TrendWindow.RECENT_7, state.weaknessTrend.window)
            assertEquals(0, state.weaknessTrend.totalCompletedCount)
            assertEquals(0, state.weaknessTrend.windowCompletedCount)
            assertTrue(state.weaknessTrend.dailyPoints.isEmpty())
            assertTrue(state.weaknessTrend.priorityWeaknesses.isEmpty())
            assertTrue(state.weaknessTrend.hasInsufficientSamplesForPriority)
            assertTrue(state.quizWeaknessLabels.isEmpty())
        }

    @Test
    fun singleCompletedQuizProducesSinglePointWithInsufficientDeltaData() =
        runTest {
            val vm = createViewModel()
            repository.setQuizzes(
                listOf(
                    sampleQuiz(
                        dateKey = "2027-01-02",
                        correctCount = 8,
                        verdict = TranslationVerdict.PASS,
                        completedAt = 1_000L,
                    ),
                ),
            )
            runCurrent()

            val trend = vm.uiState.value.weaknessTrend
            assertEquals(1, trend.totalCompletedCount)
            assertEquals(1, trend.windowCompletedCount)
            assertEquals(80, trend.averageMcqAccuracyPercent)
            assertEquals(1, trend.dailyPoints.size)
            assertEquals("2027-01-02", trend.dailyPoints.single().dateKey)
            assertEquals(80, trend.dailyPoints.single().mcqAccuracyPercent)
            assertTrue(trend.pillarTrends.all { it.direction == TrendDirection.INSUFFICIENT_DATA })
            assertTrue(trend.pillarTrends.all { it.recentDeltaPercent == null })
        }

    @Test
    fun switchingTrendWindowRecomputesReportAndReactsToQuizUpdates() =
        runTest {
            val vm = createViewModel()
            val tenQuizzes =
                (1..10).map { day ->
                    val dateKey = "2026-12-%02d".format(day)
                    sampleQuiz(
                        dateKey = dateKey,
                        correctCount = if (day <= 5) 5 else 9,
                        verdict = TranslationVerdict.PASS,
                        completedAt = day * 1_000L,
                    )
                }
            repository.setQuizzes(tenQuizzes)
            runCurrent()

            val initial = vm.uiState.value
            assertEquals(TrendWindow.RECENT_7, initial.selectedWindow)
            assertEquals(10, initial.weaknessTrend.totalCompletedCount)
            assertEquals(7, initial.weaknessTrend.windowCompletedCount)
            assertEquals(
                listOf(
                    "2026-12-04",
                    "2026-12-05",
                    "2026-12-06",
                    "2026-12-07",
                    "2026-12-08",
                    "2026-12-09",
                    "2026-12-10",
                ),
                initial.weaknessTrend.dailyPoints.map { it.dateKey },
            )

            vm.onSelectTrendWindow(TrendWindow.RECENT_30)
            runCurrent()
            assertEquals(TrendWindow.RECENT_30, vm.uiState.value.selectedWindow)
            assertEquals(10, vm.uiState.value.weaknessTrend.windowCompletedCount)
            assertEquals(TrendWindow.RECENT_30, vm.uiState.value.weaknessTrend.window)

            vm.onSelectTrendWindow(TrendWindow.ALL)
            runCurrent()
            assertEquals(TrendWindow.ALL, vm.uiState.value.selectedWindow)
            assertEquals(10, vm.uiState.value.weaknessTrend.windowCompletedCount)
            assertEquals(TrendWindow.ALL, vm.uiState.value.weaknessTrend.window)

            vm.onSelectTrendWindow(TrendWindow.RECENT_7)
            runCurrent()
            repository.upsert(
                sampleQuiz(
                    dateKey = "2027-01-01",
                    correctCount = 10,
                    verdict = TranslationVerdict.PASS,
                    completedAt = 20_000L,
                ),
            )
            runCurrent()
            val updated = vm.uiState.value.weaknessTrend
            assertEquals(11, updated.totalCompletedCount)
            assertEquals(7, updated.windowCompletedCount)
            assertEquals("2027-01-01", updated.dailyPoints.last().dateKey)
        }

    @Test
    fun legacyQuizzesFallbackToCategoryAndPillarWeaknesses() =
        runTest {
            val vm = createViewModel()
            val legacyQuiz =
                sampleQuiz(
                    dateKey = "2027-01-01",
                    correctCount = 6,
                    verdict = TranslationVerdict.CLOSE,
                    completedAt = 1_000L,
                )
            repository.setQuizzes(listOf(legacyQuiz))
            runCurrent()

            val state = vm.uiState.value
            val labels = state.quizWeaknessLabels["2027-01-01"]
            assertEquals(listOf("Vocabulary", "Translation"), labels)
            assertFalse(state.weaknessTrend.hasInsufficientSamplesForPriority)
            val priorityTitles = state.weaknessTrend.priorityWeaknesses.map { it.title }
            assertTrue(priorityTitles.contains("Vocabulary"))
            assertTrue(priorityTitles.contains("Translation"))
            assertTrue(
                state.weaknessTrend.priorityWeaknesses
                    .filter { it.title == "Vocabulary" }
                    .all { it.focusArea == null && it.subtitle == "Category overall" },
            )
        }

    @Test
    fun exposesPriorityWeaknessesAndMapsCompletedQuizLabelsOnly() =
        runTest {
            val vm = createViewModel()
            val taggedWithWeaknesses =
                DailyQuiz(
                    dateKey = "2027-01-01",
                    targetBand = TargetBand.BAND_7_5,
                    questions =
                        listOf(
                            mcq(0, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, isCorrect = false),
                            mcq(1, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, isCorrect = false),
                            mcq(2, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, isCorrect = false),
                            mcq(3, QuestionCategory.READING, FocusArea.MAIN_IDEA_AND_PURPOSE, isCorrect = true),
                        ),
                    translationPrompt =
                        TranslationPrompt(
                            chinesePrompt = "中文題目",
                            referenceTranslations = listOf("Reference."),
                        ),
                    translationEvaluation =
                        TranslationEvaluation(
                            verdict = TranslationVerdict.NEEDS_WORK,
                            feedbackZh = "回饋",
                            tipsZh = listOf("提示"),
                            referenceTranslations = listOf("Reference."),
                            evaluatedAt = 1_000L,
                            modelId = "gemini-3.5-flash-lite",
                            weakFocusAreas = listOf(FocusArea.NATURAL_ACADEMIC_PHRASING),
                        ),
                    generationModelId = "gemini-3-flash-preview",
                    createdAt = 500L,
                    completedAt = 1_000L,
                )
            val perfectSelfCheckedQuiz =
                DailyQuiz(
                    dateKey = "2027-01-02",
                    targetBand = TargetBand.BAND_7_5,
                    questions =
                        listOf(
                            mcq(0, QuestionCategory.VOCABULARY, FocusArea.CONTEXT_NUANCE, isCorrect = true),
                            mcq(1, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, isCorrect = true),
                        ),
                    translationPrompt =
                        TranslationPrompt(
                            chinesePrompt = "中文題目 2",
                            referenceTranslations = listOf("Reference 2."),
                        ),
                    translationEvaluation = null,
                    selfChecked = true,
                    generationModelId = "gemini-3-flash-preview",
                    createdAt = 1_500L,
                    completedAt = 2_000L,
                )
            val incompleteQuiz =
                sampleQuiz(
                    dateKey = "2027-01-03",
                    correctCount = 0,
                    answeredCount = 0,
                    verdict = null,
                    completedAt = null,
                )

            repository.setQuizzes(listOf(taggedWithWeaknesses, perfectSelfCheckedQuiz, incompleteQuiz))
            runCurrent()

            val state = vm.uiState.value
            // Incomplete quiz is omitted; completed quizzes are mapped (capped at 2 labels).
            assertFalse(state.quizWeaknessLabels.containsKey("2027-01-03"))
            assertEquals(
                listOf("Academic Collocations", "Complex Clauses"),
                state.quizWeaknessLabels["2027-01-01"],
            )
            assertEquals(emptyList<String>(), state.quizWeaknessLabels["2027-01-02"])

            // Self-checked quiz counts as completed trend point without adding AI translation samples.
            assertEquals(2, state.weaknessTrend.windowCompletedCount)
            val translationTrend = state.weaknessTrend.pillarTrends.first { it.pillar == SkillPillar.TRANSLATION }
            assertEquals(1, translationTrend.sampleCount)

            val priorities = state.weaknessTrend.priorityWeaknesses
            assertTrue(priorities.any { it.focusArea == FocusArea.ACADEMIC_COLLOCATIONS })
            assertTrue(priorities.any { it.focusArea == FocusArea.NATURAL_ACADEMIC_PHRASING })
            assertTrue(priorities.any { it.focusArea == FocusArea.COMPLEX_CLAUSES && it.accuracyPercent == 50 })
        }

    private fun mcq(
        index: Int,
        category: QuestionCategory,
        focusArea: FocusArea?,
        isCorrect: Boolean,
    ): McqQuestion =
        McqQuestion(
            index = index,
            category = category,
            focusArea = focusArea,
            stem = "Stem $index",
            options = listOf("A", "B", "C", "D"),
            correctOptionIndex = 0,
            explanationZh = "解析",
            selectedOptionIndex = if (isCorrect) 0 else 1,
        )

    @Test
    fun emitsReverseChronologicalQuizzesAndAccurateStats() =
        runTest {
            val vm = createViewModel()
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

    @Test
    fun derivesAdaptiveSnapshotFromHistoryWhenDifficultyTableIsEmptyAndUsesPersistedWhenPresent() =
        runTest {
            val vm = createViewModel()
            repository.setQuizzes(
                listOf(
                    sampleQuiz(
                        dateKey = "2027-01-02",
                        correctCount = 2,
                        verdict = TranslationVerdict.NEEDS_WORK,
                        completedAt = 2_000L,
                    ),
                ),
            )
            runCurrent()

            val replayed = vm.uiState.value.categoryDifficultySnapshot!!
            assertEquals(AdaptiveBand.BAND_7_0, replayed.bandFor(QuestionCategory.VOCABULARY))
            assertEquals(DifficultyDelta.STEPPED_DOWN, replayed.categories[QuestionCategory.VOCABULARY]?.lastDelta)
            // Mean = (7.0 + 7.5 + 7.5 + 7.5) / 4 = 7.375; NEEDS_WORK (-0.5) = 6.875 -> rounded to 7.0
            assertEquals(AdaptiveBand.BAND_7_0, replayed.translationBand)

            difficultyRepository.upsertAll(
                listOf(
                    CategoryDifficulty(
                        category = QuestionCategory.VOCABULARY,
                        currentBand = AdaptiveBand.BAND_5_5,
                        lastScorePercent = 20,
                        lastDelta = DifficultyDelta.STEPPED_DOWN,
                        updatedAt = 3_000L,
                    ),
                ),
            )
            runCurrent()

            val persisted = vm.uiState.value.categoryDifficultySnapshot!!
            assertEquals(AdaptiveBand.BAND_5_5, persisted.bandFor(QuestionCategory.VOCABULARY))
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

        override suspend fun getAll(): List<DailyQuiz> = state.value.sortedByDescending { it.dateKey }

        override suspend fun getByDate(dateKey: String): DailyQuiz? = state.value.firstOrNull { it.dateKey == dateKey }

        override suspend fun upsert(quiz: DailyQuiz) {
            state.value = state.value.filterNot { it.dateKey == quiz.dateKey } + quiz
        }

        override suspend fun deleteByDate(dateKey: String) {
            state.value = state.value.filterNot { it.dateKey == dateKey }
        }
    }

    private class FakeCategoryDifficultyRepository : CategoryDifficultyRepository {
        private val state = MutableStateFlow<List<CategoryDifficulty>>(emptyList())

        override fun observeAll(): Flow<List<CategoryDifficulty>> = state

        override suspend fun getAll(): List<CategoryDifficulty> = state.value

        override suspend fun upsertAll(difficulties: List<CategoryDifficulty>) {
            val merged = state.value.associateBy { it.category }.toMutableMap()
            difficulties.forEach { merged[it.category] = it }
            state.value = merged.values.sortedBy { it.category.ordinal }
        }

        override suspend fun deleteAll() {
            state.value = emptyList()
        }
    }

    private class FakeQuizSettingsRepository(
        initial: QuizSettings,
    ) : QuizSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeQuizSettings(): Flow<QuizSettings> = flow

        override fun getQuizSettings(): QuizSettings = flow.value

        override fun saveQuizSettings(settings: QuizSettings) {
            flow.value = settings
        }
    }
}
