package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.SkillPillar
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.quiz.CategoryDifficultyCoordinator
import com.dailydraft.app.domain.quiz.GeneratedDailyQuiz
import com.dailydraft.app.domain.quiz.QuestionVocabularyCoordinator
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.QuizGenerationContext
import com.dailydraft.app.domain.quiz.TranslationEvaluationResult
import com.dailydraft.app.domain.quiz.VocabularyLookupItem
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class HistoryDetailViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val fixedClock: Clock = Clock.fixed(Instant.parse("2027-01-02T09:00:00Z"), ZoneId.of("Asia/Taipei"))

    private lateinit var repository: FakeDailyQuizRepository
    private lateinit var vocabularyRepository: FakeVocabularyRepository
    private lateinit var aiClient: FakeQuizAiClient
    private lateinit var vocabularyBankCoordinator: VocabularyBankCoordinator
    private lateinit var questionVocabularyCoordinator: QuestionVocabularyCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeDailyQuizRepository()
        vocabularyRepository = FakeVocabularyRepository()
        aiClient = FakeQuizAiClient()
        val settingsRepository = FakeQuizSettingsRepository(QuizSettings(targetBand = TargetBand.BAND_8_0))
        val apiKeyStore = FakeApiKeyStore("AIzaSyTestKey")
        val difficultyCoordinator =
            CategoryDifficultyCoordinator(
                dailyQuizRepository = repository,
                categoryDifficultyRepository = FakeCategoryDifficultyRepository(),
                quizSettingsRepository = settingsRepository,
                transactionRunner = TransactionRunner.Direct,
                clock = fixedClock,
            )
        vocabularyBankCoordinator =
            VocabularyBankCoordinator(
                vocabularyRepository = vocabularyRepository,
                transactionRunner = TransactionRunner.Direct,
                quizAiClient = aiClient,
                quizSettingsRepository = settingsRepository,
                apiKeyStore = apiKeyStore,
                degradedEventLogger = DegradedEventLogger { _, _ -> },
                clock = fixedClock,
            )
        questionVocabularyCoordinator =
            QuestionVocabularyCoordinator(
                dailyQuizRepository = repository,
                categoryDifficultyCoordinator = difficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                transactionRunner = TransactionRunner.Direct,
                clock = fixedClock,
            )
    }

    private fun createViewModel(): HistoryDetailViewModel =
        HistoryDetailViewModel(
            dailyQuizRepository = repository,
            questionVocabularyCoordinator = questionVocabularyCoordinator,
            vocabularyBankCoordinator = vocabularyBankCoordinator,
        )

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun loadsQuizByDateKeyAndHandlesNotFound() =
        runTest {
            val quiz = sampleQuiz("2027-01-02")
            repository.upsert(quiz)

            val vm = createViewModel()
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
            val vm = createViewModel()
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

            val vm = createViewModel()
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

            val vm = createViewModel()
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

            val vm = createViewModel()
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

            val vm = createViewModel()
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

    @Test
    fun vocabActionsCaptureFromHistoryDetailWithoutMutatingCompletedQuizAndSupportOfflineFallback() =
        runTest {
            val quiz = sampleQuiz(dateKey = "2027-01-01", correctCount = 10, completedAt = 200L)
            repository.upsert(quiz)

            val vm = createViewModel()
            vm.load("2027-01-01")
            runCurrent()

            val vocab = McqKeyVocabulary("Resilient", "adj.", "有韌性的", "resilient economy")
            vm.vocabActions.toggleKeyVocab(0, vocab)
            runCurrent()

            val ready = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            assertEquals(listOf("resilient"), ready.quiz.questions[0].unfamiliarWords)
            assertEquals(quiz.questions[0].selectedOptionIndex, ready.quiz.questions[0].selectedOptionIndex)
            assertEquals(200L, ready.quiz.completedAt)
            assertEquals(
                MasteryState.UNFAMILIAR,
                vm.uiState.value.bankedEntriesByKey["resilient"]!!
                    .masteryState,
            )

            // Offline multi-select token capture
            aiClient.nextLookupResult = QuizAiResult.Failure(QuizAiError.Offline)
            vm.vocabActions.markWordsUnfamiliar(1, listOf("coherent", "empirical"))
            runCurrent()

            val updated = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            assertEquals(listOf("coherent", "empirical"), updated.quiz.questions[1].unfamiliarWords)
            assertEquals(
                LookupStatus.PENDING,
                vm.uiState.value.bankedEntriesByKey["coherent"]!!
                    .lookupStatus,
            )
            assertTrue(
                vm.uiState.value.vocabFeedbackMessage!!
                    .contains("待補釋義"),
            )

            // Unmark removes question chip without deleting VocabularyEntry
            vm.vocabActions.toggleCustomWord(1, "coherent")
            runCurrent()
            val unmarked = vm.uiState.value.loadState as HistoryDetailLoadState.Ready
            assertEquals(listOf("empirical"), unmarked.quiz.questions[1].unfamiliarWords)
            assertTrue(
                vm.uiState.value.bankedEntriesByKey
                    .containsKey("coherent"),
            )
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

    private class FakeCategoryDifficultyRepository : CategoryDifficultyRepository {
        private val state = MutableStateFlow<Map<QuestionCategory, CategoryDifficulty>>(emptyMap())

        override fun observeAll(): Flow<List<CategoryDifficulty>> =
            state.map { map -> map.values.sortedBy { it.category.ordinal } }

        override suspend fun getAll(): List<CategoryDifficulty> = state.value.values.sortedBy { it.category.ordinal }

        override suspend fun upsertAll(difficulties: List<CategoryDifficulty>) {
            state.value = state.value + difficulties.associateBy { it.category }
        }

        override suspend fun deleteAll() {
            state.value = emptyMap()
        }
    }

    private class FakeVocabularyRepository : VocabularyRepository {
        private val state = MutableStateFlow<List<VocabularyEntry>>(emptyList())

        override fun observeAll(): Flow<List<VocabularyEntry>> = state

        override suspend fun getAll(): List<VocabularyEntry> = state.value

        override suspend fun getByNormalizedWord(normalizedWord: String): VocabularyEntry? =
            state.value.firstOrNull { it.normalizedWord == normalizedWord }

        override suspend fun upsert(entry: VocabularyEntry) {
            state.value = state.value.filterNot { it.normalizedWord == entry.normalizedWord } + entry
        }

        override suspend fun upsertAll(entries: List<VocabularyEntry>) {
            val map = state.value.associateBy { it.normalizedWord }.toMutableMap()
            entries.forEach { map[it.normalizedWord] = it }
            state.value = map.values.toList()
        }

        override suspend fun deleteByNormalizedWord(normalizedWord: String) {
            state.value = state.value.filterNot { it.normalizedWord == normalizedWord }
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

    private class FakeApiKeyStore(
        initialKey: String?,
    ) : ApiKeyStore {
        private var key: String? = initialKey
        private val flow = MutableStateFlow(initialKey != null)

        override fun observeHasApiKey(): Flow<Boolean> = flow

        override fun hasApiKey(): Boolean = !key.isNullOrBlank()

        override fun getApiKey(): String? = key

        override fun saveApiKey(rawKey: String): Result<Unit> {
            key = rawKey.trim()
            flow.value = hasApiKey()
            return Result.success(Unit)
        }

        override fun clearApiKey() {
            key = null
            flow.value = false
        }
    }

    private class FakeQuizAiClient : QuizAiClient {
        var nextLookupResult: QuizAiResult<List<VocabularyLookupItem>> = QuizAiResult.Success(emptyList())

        override suspend fun generateDailyQuiz(
            context: QuizGenerationContext,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> = throw NotImplementedError()

        override suspend fun evaluateTranslation(
            chinesePrompt: String,
            userTranslation: String,
            referenceTranslations: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<TranslationEvaluationResult> = throw NotImplementedError()

        override suspend fun lookupVocabularyWords(
            words: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<List<VocabularyLookupItem>> = nextLookupResult

        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): QuizAiResult<Unit> = QuizAiResult.Success(Unit)
    }
}
