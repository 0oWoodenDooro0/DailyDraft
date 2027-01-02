package com.dailydraft.app.ui.today

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DifficultyDelta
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
import com.dailydraft.app.domain.quiz.DailyQuizCoordinator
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val initialInstant = Instant.parse("2027-01-02T09:00:00Z")
    private val testZone = ZoneId.of("Asia/Taipei")

    private lateinit var repository: FakeDailyQuizRepository
    private lateinit var difficultyRepository: FakeCategoryDifficultyRepository
    private lateinit var difficultyCoordinator: CategoryDifficultyCoordinator
    private lateinit var vocabularyRepository: FakeVocabularyRepository
    private lateinit var vocabularyBankCoordinator: VocabularyBankCoordinator
    private lateinit var questionVocabularyCoordinator: QuestionVocabularyCoordinator
    private lateinit var settingsRepository: FakeQuizSettingsRepository
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var aiClient: FakeQuizAiClient
    private lateinit var clock: MutableClock
    private lateinit var coordinator: DailyQuizCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeDailyQuizRepository()
        difficultyRepository = FakeCategoryDifficultyRepository()
        vocabularyRepository = FakeVocabularyRepository()
        settingsRepository = FakeQuizSettingsRepository(QuizSettings(targetBand = TargetBand.BAND_7_5))
        apiKeyStore = FakeApiKeyStore("AIzaSyTestKey")
        aiClient = FakeQuizAiClient()
        clock = MutableClock(initialInstant.toEpochMilli(), testZone)
        difficultyCoordinator =
            CategoryDifficultyCoordinator(
                dailyQuizRepository = repository,
                categoryDifficultyRepository = difficultyRepository,
                quizSettingsRepository = settingsRepository,
                transactionRunner = TransactionRunner.Direct,
                clock = clock,
            )
        vocabularyBankCoordinator =
            VocabularyBankCoordinator(
                vocabularyRepository = vocabularyRepository,
                transactionRunner = TransactionRunner.Direct,
                quizAiClient = aiClient,
                quizSettingsRepository = settingsRepository,
                apiKeyStore = apiKeyStore,
                degradedEventLogger = DegradedEventLogger { _, _ -> },
                clock = clock,
            )
        questionVocabularyCoordinator =
            QuestionVocabularyCoordinator(
                dailyQuizRepository = repository,
                categoryDifficultyCoordinator = difficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                transactionRunner = TransactionRunner.Direct,
                clock = clock,
            )
        coordinator =
            DailyQuizCoordinator(
                dailyQuizRepository = repository,
                categoryDifficultyCoordinator = difficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                quizSettingsRepository = settingsRepository,
                apiKeyStore = apiKeyStore,
                quizAiClient = aiClient,
                transactionRunner = TransactionRunner.Direct,
                clock = clock,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): TodayViewModel =
        TodayViewModel(
            coordinator = coordinator,
            categoryDifficultyCoordinator = difficultyCoordinator,
            questionVocabularyCoordinator = questionVocabularyCoordinator,
            vocabularyBankCoordinator = vocabularyBankCoordinator,
            quizSettingsRepository = settingsRepository,
            clock = clock,
        )

    @Test
    fun missingApiKeyTransitionsToMissingApiKeyThenLoadsOnRefreshAfterKeyAdded() =
        runTest {
            apiKeyStore.clearApiKey()
            val vm = createViewModel()
            runCurrent()

            assertEquals(TodayLoadState.MissingApiKey, vm.uiState.value.loadState)
            assertEquals("2027-01-02", vm.uiState.value.dateKey)
            assertEquals(0, aiClient.generateCalls.get())

            // Returning from Settings without adding a key should not call the API.
            vm.onRefreshApiKeyState()
            runCurrent()
            assertEquals(TodayLoadState.MissingApiKey, vm.uiState.value.loadState)
            assertEquals(0, aiClient.generateCalls.get())

            // Adding a key and refreshing triggers auto-generation.
            apiKeyStore.saveApiKey("AIzaSyAddedKey")
            vm.onRefreshApiKeyState()
            runCurrent()

            val ready = vm.uiState.value.loadState as TodayLoadState.Ready
            assertEquals("2027-01-02", ready.quiz.dateKey)
            assertEquals(10, ready.quiz.questions.size)
            assertEquals(1, aiClient.generateCalls.get())
            assertFalse(vm.uiState.value.isShowingSummary)
        }

    @Test
    fun loadErrorShowsErrorStateAndRetryRecovers() =
        runTest {
            aiClient.nextGenerateResult = QuizAiResult.Failure(QuizAiError.Offline)
            val vm = createViewModel()
            runCurrent()

            val errorState = vm.uiState.value.loadState as TodayLoadState.Error
            assertEquals(QuizAiError.Offline.userMessage, errorState.message)
            assertTrue(errorState.isTransient)

            aiClient.nextGenerateResult = null
            vm.onRetryLoad()
            runCurrent()

            assertTrue(vm.uiState.value.loadState is TodayLoadState.Ready)
            assertEquals(2, aiClient.generateCalls.get())
        }

    @Test
    fun answerMcqLocksSelectionAndStepNavigationBoundsCorrectly() =
        runTest {
            val vm = createViewModel()
            runCurrent()

            val firstQuestion = vm.uiState.value.currentQuestion!!
            assertEquals(0, firstQuestion.index)

            vm.onSelectOption(questionIndex = 0, optionIndex = 2)
            runCurrent()
            assertEquals(
                2,
                vm.uiState.value.currentQuestion!!
                    .selectedOptionIndex,
            )
            assertTrue(
                vm.uiState.value.currentQuestion!!
                    .isAnswered,
            )

            // Re-selecting another option keeps it locked.
            vm.onSelectOption(questionIndex = 0, optionIndex = 1)
            runCurrent()
            assertEquals(
                2,
                vm.uiState.value.currentQuestion!!
                    .selectedOptionIndex,
            )

            // Navigation clamps within 0..10.
            vm.onPreviousStep()
            assertEquals(0, vm.uiState.value.currentStepIndex)

            vm.onNavigateStep(10)
            assertEquals(10, vm.uiState.value.currentStepIndex)
            assertTrue(vm.uiState.value.isOnTranslationStep)

            vm.onNextStep()
            assertEquals(10, vm.uiState.value.currentStepIndex)

            vm.onNavigateStep(-5)
            assertEquals(0, vm.uiState.value.currentStepIndex)
            vm.onNextStep()
            assertEquals(1, vm.uiState.value.currentStepIndex)
        }

    @Test
    fun translationDraftEvaluationResubmissionAndBlankValidation() =
        runTest {
            val vm = createViewModel()
            runCurrent()
            vm.onNavigateStep(10)

            // Blank submission shows validation error without calling AI.
            vm.onSubmitTranslation()
            runCurrent()
            assertNotNull(vm.uiState.value.translationErrorMessage)
            assertEquals(0, aiClient.evalCalls.get())

            // Typing updates draft immediately and persists after debounce.
            vm.onTranslationDraftChanged("Draft sentence.")
            assertEquals("Draft sentence.", vm.uiState.value.translationDraft)
            assertNull(vm.uiState.value.translationErrorMessage)
            advanceTimeBy(400L)
            runCurrent()
            assertEquals("Draft sentence.", repository.getByDate("2027-01-02")!!.translationAnswer)

            // Error from AI shows banner and keeps draft intact.
            aiClient.nextEvalResult = QuizAiResult.Failure(QuizAiError.ServiceUnavailable)
            vm.onSubmitTranslation()
            runCurrent()
            assertFalse(vm.uiState.value.isEvaluatingTranslation)
            assertEquals(QuizAiError.ServiceUnavailable.userMessage, vm.uiState.value.translationErrorMessage)
            assertEquals("Draft sentence.", vm.uiState.value.translationDraft)

            // Successful first evaluation -> NEEDS_WORK.
            aiClient.nextEvalResult =
                QuizAiResult.Success(
                    TranslationEvaluationResult(
                        verdict = TranslationVerdict.NEEDS_WORK,
                        feedbackZh = "還可以再自然一些",
                        tipsZh = listOf("提示一"),
                        referenceTranslations = listOf("Many cities face severe traffic congestion."),
                    ),
                )
            vm.onSubmitTranslation()
            runCurrent()
            assertNull(vm.uiState.value.translationErrorMessage)
            assertEquals(
                TranslationVerdict.NEEDS_WORK,
                vm.uiState.value.quiz!!
                    .translationEvaluation!!
                    .verdict,
            )

            // Edit and resubmit overwrites evaluation.
            vm.onTranslationDraftChanged("Many cities are facing severe traffic congestion.")
            aiClient.nextEvalResult =
                QuizAiResult.Success(
                    TranslationEvaluationResult(
                        verdict = TranslationVerdict.PASS,
                        feedbackZh = "表達自然流暢！",
                        tipsZh = listOf("保持這個水準"),
                        referenceTranslations = listOf("Many cities face severe traffic congestion."),
                    ),
                )
            vm.onSubmitTranslation()
            runCurrent()
            val updatedEval =
                vm.uiState.value.quiz!!
                    .translationEvaluation!!
            assertEquals(TranslationVerdict.PASS, updatedEval.verdict)
            assertEquals("表達自然流暢！", updatedEval.feedbackZh)
            assertEquals(3, aiClient.evalCalls.get())
        }

    @Test
    fun selfCheckWorksOfflineAndCompletingQuizEnablesSummaryWithoutHidingRegenerateGuard() =
        runTest {
            val vm = createViewModel()
            runCurrent()

            // Complete all 10 MCQs.
            (0 until 10).forEach { idx ->
                vm.onSelectOption(idx, idx % 4)
                runCurrent()
            }
            assertFalse(
                vm.uiState.value.quiz!!
                    .isCompleted,
            )
            assertTrue(vm.uiState.value.canRegenerate)

            // Self-check offline with no API key completes the quiz.
            apiKeyStore.clearApiKey()
            vm.onNavigateStep(10)
            vm.onTranslationDraftChanged("Offline attempt.")
            vm.onRevealSelfCheck()
            runCurrent()

            val quiz = vm.uiState.value.quiz!!
            assertTrue(quiz.selfChecked)
            assertTrue(quiz.isCompleted)
            assertFalse(vm.uiState.value.canRegenerate)
            assertEquals("Offline attempt.", quiz.translationAnswer)
            assertEquals(0, aiClient.evalCalls.get())

            // Regenerate must be ignored when quiz is completed.
            vm.onRegenerateQuiz()
            runCurrent()
            assertFalse(vm.uiState.value.showRegenerateConfirmDialog)
            assertEquals(1, aiClient.generateCalls.get())

            // Opening a fresh ViewModel on an already-completed quiz defaults to summary view.
            val reopenedVm = createViewModel()
            runCurrent()
            assertTrue(reopenedVm.uiState.value.isShowingSummary)
            reopenedVm.onToggleSummary(false)
            assertFalse(reopenedVm.uiState.value.isShowingSummary)
        }

    @Test
    fun regeneratePromptsConfirmationWhenHasProgressAndRegeneratesDirectlyWhenEmpty() =
        runTest {
            val vm = createViewModel()
            runCurrent()
            assertFalse(vm.uiState.value.hasProgress)

            // No progress -> regenerates immediately without dialog.
            vm.onRegenerateQuiz()
            runCurrent()
            assertFalse(vm.uiState.value.showRegenerateConfirmDialog)
            assertEquals(2, aiClient.generateCalls.get())

            // Answering 1 MCQ marks progress -> requires confirmation dialog.
            vm.onSelectOption(0, 1)
            runCurrent()
            assertTrue(vm.uiState.value.hasProgress)

            vm.onRegenerateQuiz()
            assertTrue(vm.uiState.value.showRegenerateConfirmDialog)
            assertEquals(2, aiClient.generateCalls.get())

            // Dismissing keeps current quiz.
            vm.onDismissRegenerateDialog()
            assertFalse(vm.uiState.value.showRegenerateConfirmDialog)
            assertEquals(2, aiClient.generateCalls.get())

            // Confirming regenerates and resets step & draft.
            vm.onNavigateStep(10)
            vm.onTranslationDraftChanged("Some draft")
            vm.onRegenerateQuiz()
            assertTrue(vm.uiState.value.showRegenerateConfirmDialog)
            vm.onConfirmRegenerate()
            runCurrent()

            assertFalse(vm.uiState.value.showRegenerateConfirmDialog)
            assertEquals(3, aiClient.generateCalls.get())
            assertEquals(0, vm.uiState.value.currentStepIndex)
            assertEquals("", vm.uiState.value.translationDraft)
            assertNull(
                vm.uiState.value.quiz!!
                    .questions[0]
                    .selectedOptionIndex,
            )
        }

    @Test
    fun regenerateFailurePreservesExistingCachedQuizAndShowsActionError() =
        runTest {
            val vm = createViewModel()
            runCurrent()
            val originalQuiz = vm.uiState.value.quiz!!

            aiClient.nextGenerateResult = QuizAiResult.Failure(QuizAiError.NetworkTimeout)
            vm.onRegenerateQuiz()
            runCurrent()

            assertEquals(originalQuiz, vm.uiState.value.quiz)
            assertEquals(QuizAiError.NetworkTimeout.userMessage, vm.uiState.value.actionErrorMessage)
            assertFalse(vm.uiState.value.isRegenerating)

            vm.onDismissError()
            assertNull(vm.uiState.value.actionErrorMessage)
        }

    @Test
    fun targetBandUpdatesFromSettingsRepository() =
        runTest {
            val vm = createViewModel()
            runCurrent()
            assertEquals(TargetBand.BAND_7_5, vm.uiState.value.targetBand)

            settingsRepository.saveQuizSettings(QuizSettings(targetBand = TargetBand.BAND_8_0))
            runCurrent()
            assertEquals(TargetBand.BAND_8_0, vm.uiState.value.targetBand)
        }

    @Test
    fun regenerateIsIgnoredWhileTranslationEvaluationIsInFlight() =
        runTest {
            val vm = createViewModel()
            runCurrent()
            vm.onNavigateStep(10)
            vm.onTranslationDraftChanged("Draft for eval.")
            val evalGate = CompletableDeferred<Unit>()
            aiClient.evalGate = evalGate

            vm.onSubmitTranslation()
            runCurrent()
            assertTrue(vm.uiState.value.isEvaluatingTranslation)

            // Both direct regenerate and confirm regenerate must be ignored during evaluation.
            vm.onRegenerateQuiz()
            vm.onConfirmRegenerate()
            runCurrent()
            assertFalse(vm.uiState.value.showRegenerateConfirmDialog)
            assertFalse(vm.uiState.value.isRegenerating)
            assertEquals(1, aiClient.generateCalls.get())

            evalGate.complete(Unit)
            runCurrent()
            assertFalse(vm.uiState.value.isEvaluatingTranslation)
            assertNotNull(
                vm.uiState.value.quiz!!
                    .translationEvaluation,
            )
        }

    @Test
    fun staleTranslationEvaluationClearsSpinnerWithoutErrorWhenQuizReplacedExternally() =
        runTest {
            val vm = createViewModel()
            runCurrent()
            vm.onNavigateStep(10)
            vm.onTranslationDraftChanged("Draft for replaced quiz.")
            val evalGate = CompletableDeferred<Unit>()
            aiClient.evalGate = evalGate

            vm.onSubmitTranslation()
            runCurrent()
            assertTrue(vm.uiState.value.isEvaluatingTranslation)

            clock.millisValue += 60_000L
            coordinator.regenerateTodayQuiz()
            runCurrent()
            val replacedQuiz = repository.getByDate("2027-01-02")!!

            evalGate.complete(Unit)
            runCurrent()

            assertFalse(vm.uiState.value.isEvaluatingTranslation)
            assertNull(vm.uiState.value.translationErrorMessage)
            assertEquals(
                replacedQuiz.createdAt,
                vm.uiState.value.quiz!!
                    .createdAt,
            )
            assertNull(
                vm.uiState.value.quiz!!
                    .translationEvaluation,
            )
        }

    @Test
    fun dailyResultSummaryIsNullWhileInProgressAndComputedWithDeltasAndWeaknessesOnCompletion() =
        runTest {
            repository.upsert(completedQuiz(dateKey = "2026-12-31", correctCount = 8))
            repository.upsert(completedQuiz(dateKey = "2027-01-01", correctCount = 6))
            aiClient.includeFocusAreas = true

            val vm = createViewModel()
            runCurrent()
            assertNull(vm.uiState.value.dailyResultSummary)

            // Answer 8/10 correctly, intentionally missing indices 2 and 5.
            (0 until 10).forEach { idx ->
                val expectedCorrect = idx % 4
                val choice = if (idx == 2 || idx == 5) (expectedCorrect + 1) % 4 else expectedCorrect
                vm.onSelectOption(idx, choice)
                runCurrent()
            }
            assertNull(vm.uiState.value.dailyResultSummary)

            vm.onNavigateStep(10)
            vm.onTranslationDraftChanged("Cities face serious traffic jams.")
            aiClient.nextEvalResult =
                QuizAiResult.Success(
                    TranslationEvaluationResult(
                        verdict = TranslationVerdict.NEEDS_WORK,
                        feedbackZh = "可以更精準",
                        tipsZh = listOf("注意用詞"),
                        referenceTranslations = listOf("Many cities face severe traffic congestion."),
                        weakFocusAreas = listOf(FocusArea.NATURAL_ACADEMIC_PHRASING),
                    ),
                )
            vm.onSubmitTranslation()
            runCurrent()

            val summary = vm.uiState.value.dailyResultSummary!!
            assertTrue(summary.isCompleted)
            assertFalse(summary.isPerfectScore)
            assertEquals(8, summary.correctMcqCount)
            assertEquals(10, summary.totalMcqCount)
            assertEquals(80, summary.mcqAccuracyPercent)
            assertEquals(20, summary.deltaVsPreviousPercent)
            assertEquals(10, summary.deltaVsRecentAveragePercent)
            assertEquals(2, summary.firstMissedQuestionIndex)
            assertTrue(summary.weaknesses.any { it.focusArea == FocusArea.NATURAL_ACADEMIC_PHRASING })
            assertTrue(summary.weaknesses.any { it.focusArea == FocusArea.SYNONYM_PRECISION })
            assertTrue(summary.weaknesses.any { it.focusArea == FocusArea.COMPLEX_CLAUSES })
        }

    @Test
    fun dailyResultSummaryReflectsPerfectScoreWhenAllMcqsCorrectAndTranslationPasses() =
        runTest {
            repository.upsert(completedQuiz(dateKey = "2027-01-01", correctCount = 7))
            aiClient.includeFocusAreas = true

            val vm = createViewModel()
            runCurrent()

            (0 until 10).forEach { idx ->
                vm.onSelectOption(idx, idx % 4)
                runCurrent()
            }
            vm.onNavigateStep(10)
            vm.onTranslationDraftChanged("Many cities face severe traffic congestion.")
            vm.onSubmitTranslation()
            runCurrent()

            val summary = vm.uiState.value.dailyResultSummary!!
            assertTrue(summary.isPerfectScore)
            assertFalse(summary.hasWeaknesses)
            assertNull(summary.firstMissedQuestionIndex)
            assertEquals(100, summary.mcqAccuracyPercent)
            assertEquals(30, summary.deltaVsPreviousPercent)
        }

    @Test
    fun dailyResultSummaryFallsBackToPillarLabelsForLegacyQuizzesWithoutFocusArea() =
        runTest {
            repository.upsert(
                completedQuiz(
                    dateKey = "2027-01-02",
                    correctCount = 9,
                    evaluation =
                        TranslationEvaluation(
                            verdict = TranslationVerdict.CLOSE,
                            feedbackZh = "接近但可更道地",
                            tipsZh = listOf("調整語序"),
                            referenceTranslations = listOf("Ref."),
                            evaluatedAt = 300L,
                            modelId = "gemini-3-flash-preview",
                            weakFocusAreas = emptyList(),
                        ),
                ),
            )

            val vm = createViewModel()
            runCurrent()

            val summary = vm.uiState.value.dailyResultSummary!!
            assertTrue(summary.isCompleted)
            assertFalse(summary.isPerfectScore)
            assertNull(summary.deltaVsPreviousPercent)
            assertNull(summary.deltaVsRecentAveragePercent)
            val translationWeakness =
                summary.weaknesses.firstOrNull { it.pillar == SkillPillar.TRANSLATION }
            assertNotNull(translationWeakness)
            assertNull(translationWeakness!!.focusArea)
            assertEquals(SkillPillar.TRANSLATION.displayLabel, translationWeakness.label)
            assertTrue(translationWeakness.reinforcementTipZh.isNotBlank())
            val mcqWeakness =
                summary.weaknesses.firstOrNull { it.pillar != SkillPillar.TRANSLATION }
            assertNotNull(mcqWeakness)
            assertNull(mcqWeakness!!.focusArea)
        }

    @Test
    fun exposesLiveCategoryDifficultySnapshotAndUpdatesOnCompletion() =
        runTest {
            val vm = createViewModel()
            runCurrent()

            val initialSnapshot = vm.uiState.value.categoryDifficultySnapshot
            assertNotNull(initialSnapshot)
            assertEquals(AdaptiveBand.BAND_7_5, initialSnapshot!!.bandFor(QuestionCategory.VOCABULARY))

            // Complete quiz with all wrong answers -> every category drops to Band 7.0.
            vm.onRevealSelfCheck()
            runCurrent()
            val quiz = vm.uiState.value.quiz!!
            quiz.questions.forEach { q ->
                vm.onSelectOption(q.index, (q.correctOptionIndex + 1) % 4)
            }
            runCurrent()

            val updatedSnapshot = vm.uiState.value.categoryDifficultySnapshot!!
            QuestionCategory.entries.forEach { category ->
                assertEquals(AdaptiveBand.BAND_7_0, updatedSnapshot.bandFor(category))
                assertEquals(DifficultyDelta.STEPPED_DOWN, updatedSnapshot.categories[category]?.lastDelta)
            }
            assertEquals(AdaptiveBand.BAND_7_0, updatedSnapshot.translationBand)
        }

    @Test
    fun vocabActionsToggleKeyVocabMultiSelectTokensAndHandleOfflineFallback() =
        runTest {
            val vm = createViewModel()
            runCurrent()

            val firstQuestion =
                vm.uiState.value.quiz!!
                    .questions
                    .first()
            // Answer Q0 correctly first — unfamiliar mark must still work and keep answer intact
            vm.onSelectOption(firstQuestion.index, firstQuestion.correctOptionIndex)
            runCurrent()

            val keyVocab = McqKeyVocabulary("Mitigate", "v.", "減輕", "mitigate risk")
            vm.vocabActions.toggleKeyVocab(firstQuestion.index, keyVocab)
            runCurrent()

            val afterKeyMark =
                vm.uiState.value.quiz!!
                    .questions
                    .first()
            assertEquals(listOf("mitigate"), afterKeyMark.unfamiliarWords)
            assertEquals(firstQuestion.correctOptionIndex, afterKeyMark.selectedOptionIndex)
            assertTrue(
                vm.uiState.value.bankedEntriesByKey
                    .containsKey("mitigate"),
            )
            assertEquals(
                MasteryState.UNFAMILIAR,
                vm.uiState.value.bankedEntriesByKey["mitigate"]!!
                    .masteryState,
            )
            assertTrue(
                vm.uiState.value.vocabFeedbackMessage!!
                    .contains("mitigate"),
            )

            // Unmark removes chip without deleting VocabularyEntry
            vm.vocabActions.toggleKeyVocab(firstQuestion.index, keyVocab)
            runCurrent()
            assertTrue(
                vm.uiState.value.quiz!!
                    .questions
                    .first()
                    .unfamiliarWords
                    .isEmpty(),
            )
            assertTrue(
                vm.uiState.value.bankedEntriesByKey
                    .containsKey("mitigate"),
            )

            // Multi-select capture while offline stores words as PENDING and surfaces feedback
            aiClient.nextLookupResult = QuizAiResult.Failure(QuizAiError.Offline)
            vm.vocabActions.markWordsUnfamiliar(firstQuestion.index, listOf("ubiquitous", "pragmatic"))
            runCurrent()
            assertEquals(
                listOf("ubiquitous", "pragmatic"),
                vm.uiState.value.quiz!!
                    .questions
                    .first()
                    .unfamiliarWords,
            )
            assertEquals(
                LookupStatus.PENDING,
                vm.uiState.value.bankedEntriesByKey["ubiquitous"]!!
                    .lookupStatus,
            )
            assertEquals(
                LookupStatus.PENDING,
                vm.uiState.value.bankedEntriesByKey["pragmatic"]!!
                    .lookupStatus,
            )
            assertTrue(
                vm.uiState.value.vocabFeedbackMessage!!
                    .contains("待補釋義"),
            )

            vm.vocabActions.dismissFeedback()
            assertNull(vm.uiState.value.vocabFeedbackMessage)
        }

    private fun completedQuiz(
        dateKey: String,
        correctCount: Int,
        evaluation: TranslationEvaluation? = null,
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions =
                (0 until 10).map { i ->
                    val correctOption = i % 4
                    val selected = if (i < correctCount) correctOption else (correctOption + 1) % 4
                    McqQuestion(
                        index = i,
                        category = QuestionCategory.entries[i % QuestionCategory.entries.size],
                        passage = if (i % 4 == 3) "Passage $i" else null,
                        stem = "Stem $i",
                        options = listOf("A", "B", "C", "D"),
                        correctOptionIndex = correctOption,
                        explanationZh = "解析 $i",
                        selectedOptionIndex = selected,
                        focusArea = null,
                    )
                },
            translationPrompt =
                TranslationPrompt(
                    chinesePrompt = "題目",
                    referenceTranslations = listOf("Ref."),
                ),
            translationEvaluation = evaluation,
            selfChecked = evaluation == null,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 100L,
            completedAt = 200L,
        )

    private class MutableClock(
        var millisValue: Long,
        private val zoneId: ZoneId,
    ) : Clock() {
        override fun getZone(): ZoneId = zoneId

        override fun withZone(zone: ZoneId): Clock = MutableClock(millisValue, zone)

        override fun instant(): Instant = Instant.ofEpochMilli(millisValue)
    }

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

    private class FakeQuizAiClient : QuizAiClient {
        val generateCalls = AtomicInteger(0)
        val evalCalls = AtomicInteger(0)
        var includeFocusAreas = false
        var evalGate: CompletableDeferred<Unit>? = null
        var nextGenerateResult: QuizAiResult<GeneratedDailyQuiz>? = null
        var nextEvalResult: QuizAiResult<TranslationEvaluationResult>? = null
        var nextLookupResult: QuizAiResult<List<VocabularyLookupItem>> = QuizAiResult.Success(emptyList())

        override suspend fun generateDailyQuiz(
            context: QuizGenerationContext,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> {
            val callIndex = generateCalls.incrementAndGet()
            nextGenerateResult?.let { return it }
            return QuizAiResult.Success(
                GeneratedDailyQuiz(
                    questions =
                        (0 until 10).map { i ->
                            val category = QuestionCategory.entries[i % QuestionCategory.entries.size]
                            McqQuestion(
                                index = i,
                                category = category,
                                passage = if (i % 4 == 3) "Short reading passage $callIndex." else null,
                                stem = "Question $i (set $callIndex)",
                                options = listOf("Option A", "Option B", "Option C", "Option D"),
                                correctOptionIndex = i % 4,
                                explanationZh = "解析 $i",
                                focusArea =
                                    if (includeFocusAreas) {
                                        FocusArea.entriesForCategory(category).first()
                                    } else {
                                        null
                                    },
                            )
                        },
                    translationPrompt =
                        TranslationPrompt(
                            chinesePrompt = "許多城市正面臨嚴重的交通擁堵。",
                            referenceTranslations = listOf("Many cities face severe traffic congestion."),
                            keyHints = listOf("traffic congestion"),
                        ),
                ),
            )
        }

        override suspend fun evaluateTranslation(
            chinesePrompt: String,
            userTranslation: String,
            referenceTranslations: List<String>,
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<TranslationEvaluationResult> {
            evalCalls.incrementAndGet()
            evalGate?.await()
            return nextEvalResult ?: QuizAiResult.Success(
                TranslationEvaluationResult(
                    verdict = TranslationVerdict.PASS,
                    feedbackZh = "意思正確！",
                    tipsZh = listOf("提示"),
                    referenceTranslations = referenceTranslations,
                ),
            )
        }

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
