package com.dailydraft.app.domain.quiz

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
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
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

class DailyQuizCoordinatorTest {
    private lateinit var repository: FakeDailyQuizRepository
    private lateinit var difficultyRepository: FakeCategoryDifficultyRepository
    private lateinit var difficultyCoordinator: CategoryDifficultyCoordinator
    private lateinit var vocabularyRepository: FakeVocabularyRepository
    private lateinit var vocabularyBankCoordinator: VocabularyBankCoordinator
    private lateinit var settingsRepository: FakeQuizSettingsRepository
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var aiClient: FakeQuizAiClient
    private lateinit var clock: MutableClock
    private lateinit var coordinator: DailyQuizCoordinator

    private val initialMillis = Instant.parse("2027-01-02T09:00:00Z").toEpochMilli()
    private val testZone = ZoneId.of("Asia/Taipei")

    @Before
    fun setUp() {
        repository = FakeDailyQuizRepository()
        difficultyRepository = FakeCategoryDifficultyRepository()
        vocabularyRepository = FakeVocabularyRepository()
        settingsRepository = FakeQuizSettingsRepository(QuizSettings(targetBand = TargetBand.BAND_7_5))
        apiKeyStore = FakeApiKeyStore("AIzaSyValidKey")
        aiClient = FakeQuizAiClient()
        clock = MutableClock(initialMillis, testZone)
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

    @Test
    fun todayDateKeyUsesClockZoneAndFormatsIsoDate() {
        assertEquals("2027-01-02", coordinator.todayDateKey())
    }

    @Test
    fun ensureTodayQuizLoadedReturnsMissingApiKeyWhenNoCacheAndNoKey() =
        runTest {
            apiKeyStore.clearApiKey()

            val result = coordinator.ensureTodayQuizLoaded()

            assertEquals(DailyQuizLoadResult.MissingApiKey, result)
            assertFalse(coordinator.hasApiKey())
            assertEquals(0, aiClient.generateCalls.get())
        }

    @Test
    fun ensureTodayQuizLoadedGeneratesAndCachesOnceAcrossConcurrentLaunches() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            aiClient.generateGate = gate

            val first = async { coordinator.ensureTodayQuizLoaded() }
            val second = async { coordinator.ensureTodayQuizLoaded() }
            testScheduler.runCurrent()
            gate.complete(Unit)

            val results = awaitAll(first, second)
            assertTrue(results.all { it is DailyQuizLoadResult.Ready })
            assertEquals(1, aiClient.generateCalls.get())

            val cached = coordinator.observeTodayQuiz().first()
            assertNotNull(cached)
            assertEquals("2027-01-02", cached!!.dateKey)
            assertEquals(TargetBand.BAND_7_5, cached.targetBand)
            assertEquals("gemini-3-flash-preview", cached.generationModelId)
            assertEquals(initialMillis, cached.createdAt)
            assertNull(cached.completedAt)
            assertEquals(10, cached.questions.size)

            // Subsequent call serves cached quiz even if API key is later removed.
            apiKeyStore.clearApiKey()
            val third = coordinator.ensureTodayQuizLoaded()
            assertEquals(DailyQuizLoadResult.Ready(cached), third)
            assertEquals(1, aiClient.generateCalls.get())
        }

    @Test
    fun ensureTodayQuizLoadedPropagatesAiError() =
        runTest {
            aiClient.nextGenerateResult = QuizAiResult.Failure(QuizAiError.QuotaExceeded)

            val result = coordinator.ensureTodayQuizLoaded()

            assertEquals(DailyQuizLoadResult.Error(QuizAiError.QuotaExceeded), result)
            assertNull(repository.getByDate("2027-01-02"))
        }

    @Test
    fun regenerateTodayQuizOverwritesIncompleteQuizWithLatestSettings() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val firstQuiz = repository.getByDate("2027-01-02")!!
            coordinator.answerMcq("2027-01-02", questionIndex = 0, selectedOptionIndex = 2)

            settingsRepository.saveQuizSettings(
                QuizSettings(
                    targetBand = TargetBand.BAND_8_0,
                    quizGeneratorModelId = "custom-gen-model",
                ),
            )
            clock.millisValue += 60_000L

            val result = coordinator.regenerateTodayQuiz()

            assertTrue(result is DailyQuizLoadResult.Ready)
            val regenerated = (result as DailyQuizLoadResult.Ready).quiz
            assertEquals(2, aiClient.generateCalls.get())
            assertEquals(TargetBand.BAND_8_0, regenerated.targetBand)
            assertEquals("custom-gen-model", regenerated.generationModelId)
            assertEquals(firstQuiz.createdAt + 60_000L, regenerated.createdAt)
            assertNull(regenerated.questions[0].selectedOptionIndex)
        }

    @Test
    fun regenerateTodayQuizRejectsWhenCompletedWithoutCallingApi() =
        runTest {
            val completed = completeTodayQuizViaSelfCheck()

            val result = coordinator.regenerateTodayQuiz()

            assertEquals(DailyQuizLoadResult.AlreadyCompleted(completed), result)
            assertEquals(1, aiClient.generateCalls.get())
        }

    @Test
    fun regenerateTodayQuizReturnsMissingApiKeyWhenIncompleteAndKeyAbsent() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            apiKeyStore.clearApiKey()

            val result = coordinator.regenerateTodayQuiz()

            assertEquals(DailyQuizLoadResult.MissingApiKey, result)
            assertEquals(1, aiClient.generateCalls.get())
        }

    @Test
    fun regenerateTodayQuizDoesNotOverwriteIfQuizCompletedWhileRequestInFlight() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            val gate = CompletableDeferred<Unit>()
            aiClient.generateGate = gate

            val regenDeferred = async { coordinator.regenerateTodayQuiz() }
            testScheduler.runCurrent()

            // Complete the existing quiz before the network response arrives.
            val completed = answerAllMcqsAndSelfCheck(dateKey)
            gate.complete(Unit)

            val result = regenDeferred.await()
            assertEquals(DailyQuizLoadResult.AlreadyCompleted(completed), result)
            assertEquals(completed, repository.getByDate(dateKey))
        }

    @Test
    fun answerMcqLocksSelectedAnswerAndIgnoresInvalidIndices() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()

            val afterValid = coordinator.answerMcq(dateKey, questionIndex = 0, selectedOptionIndex = 1)
            assertEquals(1, afterValid!!.questions[0].selectedOptionIndex)

            // Re-answering the same question stays locked.
            val afterRelockAttempt = coordinator.answerMcq(dateKey, questionIndex = 0, selectedOptionIndex = 3)
            assertEquals(1, afterRelockAttempt!!.questions[0].selectedOptionIndex)

            // Out-of-range indices are ignored.
            val afterBadQuestion = coordinator.answerMcq(dateKey, questionIndex = 10, selectedOptionIndex = 0)
            assertEquals(afterRelockAttempt, afterBadQuestion)
            val afterNegativeQuestion = coordinator.answerMcq(dateKey, questionIndex = -1, selectedOptionIndex = 0)
            assertEquals(afterRelockAttempt, afterNegativeQuestion)
            val afterBadOption = coordinator.answerMcq(dateKey, questionIndex = 1, selectedOptionIndex = 4)
            assertNull(afterBadOption!!.questions[1].selectedOptionIndex)

            // Missing quiz returns null.
            assertNull(coordinator.answerMcq("2099-01-01", questionIndex = 0, selectedOptionIndex = 0))
        }

    @Test
    fun submitTranslationValidatesBlankMissingKeyAndNotFound() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()

            assertEquals(
                TranslationSubmitResult.BlankInput,
                coordinator.submitTranslationForEvaluation(dateKey, "   "),
            )

            apiKeyStore.clearApiKey()
            assertEquals(
                TranslationSubmitResult.MissingApiKey,
                coordinator.submitTranslationForEvaluation(dateKey, "A valid sentence."),
            )

            apiKeyStore.saveApiKey("AIzaSyValidKey")
            assertEquals(
                TranslationSubmitResult.QuizNotFound,
                coordinator.submitTranslationForEvaluation("2099-01-01", "A valid sentence."),
            )
            assertEquals(0, aiClient.evalCalls.get())
        }

    @Test
    fun submitTranslationSavesDraftFirstSupportsResubmissionOverwriteAndAutoCompletes() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()

            // First submission fails: trimmed draft must still be persisted.
            aiClient.nextEvalResult = QuizAiResult.Failure(QuizAiError.ServiceUnavailable)
            val failed = coordinator.submitTranslationForEvaluation(dateKey, "  First attempt.  ")
            assertEquals(TranslationSubmitResult.Error(QuizAiError.ServiceUnavailable), failed)
            assertEquals("First attempt.", repository.getByDate(dateKey)!!.translationAnswer)
            assertNull(repository.getByDate(dateKey)!!.translationEvaluation)

            // Answer 9 MCQs so quiz is not yet complete.
            (0 until 9).forEach { idx -> coordinator.answerMcq(dateKey, idx, 0) }

            // First successful evaluation -> NEEDS_WORK, quiz still incomplete (MCQ #9 unanswered).
            aiClient.nextEvalResult =
                QuizAiResult.Success(
                    TranslationEvaluationResult(
                        verdict = TranslationVerdict.NEEDS_WORK,
                        feedbackZh = "第一次回饋",
                        tipsZh = listOf("建議一"),
                        referenceTranslations = listOf("Reference one."),
                        weakFocusAreas = listOf(FocusArea.CORE_MEANING_ACCURACY),
                    ),
                )
            val firstOk = coordinator.submitTranslationForEvaluation(dateKey, "Second attempt.")
            assertTrue(firstOk is TranslationSubmitResult.Success)
            val quizAfterFirst = (firstOk as TranslationSubmitResult.Success).quiz
            assertEquals(TranslationVerdict.NEEDS_WORK, quizAfterFirst.translationEvaluation!!.verdict)
            assertEquals(
                listOf(FocusArea.CORE_MEANING_ACCURACY),
                quizAfterFirst.translationEvaluation!!.weakFocusAreas,
            )
            assertEquals(initialMillis, quizAfterFirst.translationEvaluation!!.evaluatedAt)
            assertNull(quizAfterFirst.completedAt)

            // Answering the 10th MCQ auto-completes the quiz.
            clock.millisValue = initialMillis + 5_000L
            val completedQuiz = coordinator.answerMcq(dateKey, 9, 0)!!
            assertEquals(initialMillis + 5_000L, completedQuiz.completedAt)

            // Resubmitting translation overwrites evaluation while keeping original completedAt.
            clock.millisValue = initialMillis + 10_000L
            aiClient.nextEvalResult =
                QuizAiResult.Success(
                    TranslationEvaluationResult(
                        verdict = TranslationVerdict.PASS,
                        feedbackZh = "意思完全正確！",
                        tipsZh = listOf("很棒！"),
                        referenceTranslations = listOf("Reference two."),
                    ),
                )
            val resubmitted = coordinator.submitTranslationForEvaluation(dateKey, "Improved attempt.")
            assertTrue(resubmitted is TranslationSubmitResult.Success)
            val updated = (resubmitted as TranslationSubmitResult.Success).quiz
            assertEquals("Improved attempt.", updated.translationAnswer)
            assertEquals(TranslationVerdict.PASS, updated.translationEvaluation!!.verdict)
            assertEquals("意思完全正確！", updated.translationEvaluation!!.feedbackZh)
            assertEquals(initialMillis + 10_000L, updated.translationEvaluation!!.evaluatedAt)
            assertEquals(initialMillis + 5_000L, updated.completedAt)
            assertEquals(TargetBand.BAND_7_5, aiClient.lastEvalBand)
        }

    @Test
    fun revealSelfCheckWorksOfflineAndCompletesWhenAllMcqsAnswered() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            apiKeyStore.clearApiKey()

            (0 until 10).forEach { idx -> coordinator.answerMcq(dateKey, idx, 0) }
            assertNull(repository.getByDate(dateKey)!!.completedAt)

            val afterDraft = coordinator.updateTranslationDraft(dateKey, "Draft in progress")
            assertEquals("Draft in progress", afterDraft!!.translationAnswer)
            assertNull(afterDraft.completedAt)

            val revealed = coordinator.revealSelfCheck(dateKey, "Offline draft")!!
            assertEquals("Offline draft", revealed.translationAnswer)
            assertTrue(revealed.selfChecked)
            assertEquals(initialMillis, revealed.completedAt)
            assertEquals(0, aiClient.evalCalls.get())

            assertEquals(revealed, coordinator.observeQuizByDate(dateKey).first())
            assertEquals(listOf(revealed), coordinator.observeAllQuizzes().first())
            assertNull(coordinator.revealSelfCheck("2099-01-01", "x"))
            assertNull(coordinator.updateTranslationDraft("2099-01-01", "x"))
        }

    @Test
    fun submitTranslationDoesNotCorruptQuizRegeneratedWhileEvaluationInFlight() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            // Answer all 10 MCQs on the original quiz so a stale evaluation would also auto-complete.
            (0 until 10).forEach { idx -> coordinator.answerMcq(dateKey, idx, idx % 4) }

            val evalGate = CompletableDeferred<Unit>()
            aiClient.evalGate = evalGate

            val submitDeferred =
                async { coordinator.submitTranslationForEvaluation(dateKey, "Old quiz translation.") }
            testScheduler.runCurrent()

            // Regenerate the quiz with a new timestamp before the evaluation finishes.
            clock.millisValue = initialMillis + 60_000L
            val regenResult = coordinator.regenerateTodayQuiz()
            assertTrue(regenResult is DailyQuizLoadResult.Ready)
            val regenerated = (regenResult as DailyQuizLoadResult.Ready).quiz

            // Now let the stale evaluation complete.
            evalGate.complete(Unit)
            val submitResult = submitDeferred.await()

            val persistedAfterEval = repository.getByDate(dateKey)!!
            assertEquals(TranslationSubmitResult.QuizReplaced, submitResult)
            assertEquals(regenerated.createdAt, persistedAfterEval.createdAt)
            assertNull(persistedAfterEval.translationEvaluation)
            assertNull(persistedAfterEval.completedAt)
        }

    @Test
    fun submitTranslationReturnsQuizReplacedWhenPromptChangesWithSameCreatedAt() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            val original = repository.getByDate(dateKey)!!
            val evalGate = CompletableDeferred<Unit>()
            aiClient.evalGate = evalGate

            val submitDeferred =
                async { coordinator.submitTranslationForEvaluation(dateKey, "Old prompt translation.") }
            testScheduler.runCurrent()

            val replaced =
                original.copy(
                    translationPrompt =
                        original.translationPrompt.copy(
                            chinesePrompt = "全新的翻譯題目。",
                        ),
                )
            repository.upsert(replaced)

            evalGate.complete(Unit)
            val submitResult = submitDeferred.await()

            assertEquals(TranslationSubmitResult.QuizReplaced, submitResult)
            assertEquals(replaced, repository.getByDate(dateKey))
        }

    @Test
    fun ensureCategoryDifficultiesInitializedReplaysCompletedHistoryOnce() =
        runTest {
            val day1Questions =
                (0 until 10).map { idx ->
                    val category = QuestionCategory.VOCABULARY
                    McqQuestion(
                        index = idx,
                        category = category,
                        stem = "Stem $idx",
                        options = listOf("A", "B", "C", "D"),
                        correctOptionIndex = 0,
                        explanationZh = "解析",
                        selectedOptionIndex = 1,
                    )
                }
            repository.upsert(
                DailyQuiz(
                    dateKey = "2027-01-01",
                    targetBand = TargetBand.BAND_7_5,
                    questions = day1Questions,
                    translationPrompt = TranslationPrompt("題目", listOf("Ref.")),
                    selfChecked = true,
                    generationModelId = "gemini-3-flash-preview",
                    createdAt = 100L,
                    completedAt = 200L,
                ),
            )

            val seeded = difficultyCoordinator.ensureInitialized()
            val vocab = seeded.first { it.category == QuestionCategory.VOCABULARY }
            assertEquals(AdaptiveBand.BAND_7_0, vocab.currentBand)
            assertEquals(DifficultyDelta.STEPPED_DOWN, vocab.lastDelta)

            // Subsequent init does not replay or overwrite existing state.
            val custom =
                seeded.map {
                    if (it.category == QuestionCategory.VOCABULARY) it.copy(currentBand = AdaptiveBand.BAND_5_5) else it
                }
            difficultyRepository.upsertAll(custom)
            val second = difficultyCoordinator.ensureInitialized()
            assertEquals(AdaptiveBand.BAND_5_5, second.first { it.category == QuestionCategory.VOCABULARY }.currentBand)
        }

    @Test
    fun completingQuizViaAnswerMcqOrTranslationUpdatesDifficultyOnceAtomically() =
        runTest {
            // Seed a prior completed day that leaves VOCABULARY at 7.0.
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            // Draft/self-check translation first so the final MCQ completes the quiz.
            coordinator.revealSelfCheck(dateKey, "My draft")
            val quiz = repository.getByDate(dateKey)!!
            quiz.questions.forEach { q ->
                val wrongIndex = (q.correctOptionIndex + 1) % 4
                coordinator.answerMcq(dateKey, q.index, wrongIndex)
            }

            val updatedStates = difficultyRepository.getAll()
            assertEquals(QuestionCategory.entries.size, updatedStates.size)
            updatedStates.forEach { state ->
                assertEquals(AdaptiveBand.BAND_7_0, state.currentBand)
                assertEquals(DifficultyDelta.STEPPED_DOWN, state.lastDelta)
                assertEquals(0, state.lastScorePercent)
            }

            // Re-calling revealSelfCheck on already completed quiz must not step down again.
            coordinator.revealSelfCheck(dateKey, "Updated draft")
            difficultyRepository.getAll().forEach { state ->
                assertEquals(AdaptiveBand.BAND_7_0, state.currentBand)
            }
        }

    @Test
    fun completingEmptyDifficultyTableViaLastQuizAppliesQuizOnlyOnce() =
        runTest {
            // Seed prior completed quiz at 100% (doesn't change 7.5), plus an older one at 0% (drops to 7.0).
            val prior =
                DailyQuiz(
                    dateKey = "2027-01-01",
                    targetBand = TargetBand.BAND_7_5,
                    questions =
                        listOf(
                            McqQuestion(
                                index = 0,
                                category = QuestionCategory.GRAMMAR,
                                stem = "S",
                                options = listOf("A", "B", "C", "D"),
                                correctOptionIndex = 0,
                                explanationZh = "E",
                                selectedOptionIndex = 1,
                            ),
                        ),
                    translationPrompt = TranslationPrompt("題目", listOf("Ref.")),
                    selfChecked = true,
                    generationModelId = "gemini-3-flash-preview",
                    createdAt = 10L,
                    completedAt = 20L,
                )
            repository.upsert(prior)

            val today =
                prior.copy(
                    dateKey = "2027-01-02",
                    selfChecked = false,
                    completedAt = null,
                    createdAt = 30L,
                )
            repository.upsert(today)
            // Difficulty table is intentionally empty before completing today's quiz.
            assertTrue(difficultyRepository.getAll().isEmpty())

            coordinator.revealSelfCheck("2027-01-02", "Draft")

            // If today had been applied twice, grammar would be 6.0 instead of 6.5 (7.5 -> 7.0 -> 6.5).
            val grammar = difficultyRepository.getAll().first { it.category == QuestionCategory.GRAMMAR }
            assertEquals(AdaptiveBand.BAND_6_5, grammar.currentBand)
        }

    @Test
    fun staleQuizReplacedEvaluationDoesNotUpdateCategoryDifficulty() =
        runTest {
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            val quiz = repository.getByDate(dateKey)!!
            quiz.questions.forEach { q -> coordinator.answerMcq(dateKey, q.index, (q.correctOptionIndex + 1) % 4) }

            val evalGate = CompletableDeferred<Unit>()
            aiClient.evalGate = evalGate
            val submitDeferred = async { coordinator.submitTranslationForEvaluation(dateKey, "Stale translation.") }
            testScheduler.runCurrent()

            clock.millisValue = initialMillis + 60_000L
            coordinator.regenerateTodayQuiz()
            evalGate.complete(Unit)

            assertEquals(TranslationSubmitResult.QuizReplaced, submitDeferred.await())
            difficultyRepository.getAll().forEach { state ->
                assertEquals(AdaptiveBand.BAND_7_5, state.currentBand)
                assertNull(state.lastScorePercent)
            }
        }

    @Test
    fun clampAndResetCategoryDifficultiesHonorTargetBandCeiling() =
        runTest {
            difficultyRepository.upsertAll(
                listOf(
                    CategoryDifficulty(
                        QuestionCategory.VOCABULARY,
                        AdaptiveBand.BAND_5_5,
                        consecutiveHighScoreCount = 1,
                    ),
                    CategoryDifficulty(QuestionCategory.GRAMMAR, AdaptiveBand.BAND_8_0, consecutiveHighScoreCount = 1),
                    CategoryDifficulty(QuestionCategory.PARAPHRASING, AdaptiveBand.BAND_7_0),
                    CategoryDifficulty(QuestionCategory.READING, AdaptiveBand.BAND_7_5),
                ),
            )

            val lowered = difficultyCoordinator.clampToTargetBand(TargetBand.BAND_6_5)
            assertEquals(
                AdaptiveBand.BAND_5_5,
                lowered.first { it.category == QuestionCategory.VOCABULARY }.currentBand,
            )
            assertEquals(AdaptiveBand.BAND_6_5, lowered.first { it.category == QuestionCategory.GRAMMAR }.currentBand)
            assertEquals(
                AdaptiveBand.BAND_6_5,
                lowered.first { it.category == QuestionCategory.PARAPHRASING }.currentBand,
            )
            assertEquals(AdaptiveBand.BAND_6_5, lowered.first { it.category == QuestionCategory.READING }.currentBand)

            val raised = difficultyCoordinator.clampToTargetBand(TargetBand.BAND_8_0)
            assertEquals(AdaptiveBand.BAND_5_5, raised.first { it.category == QuestionCategory.VOCABULARY }.currentBand)
            assertEquals(AdaptiveBand.BAND_6_5, raised.first { it.category == QuestionCategory.GRAMMAR }.currentBand)

            val reset = difficultyCoordinator.resetToTargetBand(TargetBand.BAND_8_0)
            assertTrue(reset.all { it.currentBand == AdaptiveBand.BAND_8_0 && it.consecutiveHighScoreCount == 0 })
        }

    @Test
    fun generateAndRegeneratePassAdaptiveBandsWeakFocusAreasAndDueVocabAndPersistOnQuiz() =
        runTest {
            difficultyRepository.upsertAll(
                listOf(
                    CategoryDifficulty(QuestionCategory.VOCABULARY, AdaptiveBand.BAND_5_5, updatedAt = 1L),
                    CategoryDifficulty(QuestionCategory.GRAMMAR, AdaptiveBand.BAND_7_0, updatedAt = 1L),
                    CategoryDifficulty(QuestionCategory.PARAPHRASING, AdaptiveBand.BAND_6_5, updatedAt = 1L),
                    CategoryDifficulty(QuestionCategory.READING, AdaptiveBand.BAND_7_5, updatedAt = 1L),
                ),
            )
            // Seed a completed prior quiz with missed ACADEMIC_COLLOCATIONS and NEEDS_WORK translation
            repository.upsert(
                DailyQuiz(
                    dateKey = "2027-01-01",
                    targetBand = TargetBand.BAND_7_5,
                    questions =
                        listOf(
                            McqQuestion(
                                index = 0,
                                category = QuestionCategory.VOCABULARY,
                                focusArea = FocusArea.ACADEMIC_COLLOCATIONS,
                                stem = "Q0",
                                options = listOf("A", "B", "C", "D"),
                                correctOptionIndex = 0,
                                explanationZh = "解",
                                selectedOptionIndex = 1,
                            ),
                            McqQuestion(
                                index = 1,
                                category = QuestionCategory.VOCABULARY,
                                focusArea = FocusArea.ACADEMIC_COLLOCATIONS,
                                stem = "Q1",
                                options = listOf("A", "B", "C", "D"),
                                correctOptionIndex = 0,
                                explanationZh = "解",
                                selectedOptionIndex = 2,
                            ),
                        ),
                    translationPrompt = TranslationPrompt("題", listOf("Ref")),
                    translationEvaluation =
                        TranslationEvaluation(
                            verdict = TranslationVerdict.NEEDS_WORK,
                            feedbackZh = "加油",
                            tipsZh = listOf("提示"),
                            referenceTranslations = listOf("Ref"),
                            evaluatedAt = 10L,
                            modelId = "m",
                            weakFocusAreas = listOf(FocusArea.CORE_MEANING_ACCURACY),
                        ),
                    generationModelId = "m",
                    createdAt = 10L,
                    completedAt = 20L,
                ),
            )
            // Seed 6 due UNFAMILIAR/LEARNING + 1 MASTERED + 1 not-due
            (1..6).forEach { i ->
                vocabularyRepository.upsert(
                    VocabularyEntry(
                        normalizedWord = "due$i",
                        displayWord = "Due$i",
                        masteryState = if (i <= 4) MasteryState.UNFAMILIAR else MasteryState.LEARNING,
                        lookupStatus = LookupStatus.READY,
                        intervalDays = 1,
                        nextReviewDate = "2027-01-01",
                        unfamiliarMarkCount = i,
                        createdAt = 1L,
                        updatedAt = 1L,
                    ),
                )
            }
            vocabularyRepository.upsert(
                VocabularyEntry(
                    normalizedWord = "masteredword",
                    displayWord = "masteredWord",
                    masteryState = MasteryState.MASTERED,
                    lookupStatus = LookupStatus.READY,
                    intervalDays = 14,
                    nextReviewDate = "2027-01-01",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            vocabularyRepository.upsert(
                VocabularyEntry(
                    normalizedWord = "futureword",
                    displayWord = "futureWord",
                    masteryState = MasteryState.UNFAMILIAR,
                    lookupStatus = LookupStatus.READY,
                    intervalDays = 1,
                    nextReviewDate = "2027-01-10",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )

            val loaded = coordinator.ensureTodayQuizLoaded() as DailyQuizLoadResult.Ready
            val ctx = aiClient.lastGenerateContext!!
            assertEquals(TargetBand.BAND_7_5, ctx.targetBand)
            assertEquals(AdaptiveBand.BAND_5_5, ctx.categoryBands[QuestionCategory.VOCABULARY])
            assertEquals(AdaptiveBand.BAND_7_0, ctx.categoryBands[QuestionCategory.GRAMMAR])
            assertEquals(AdaptiveBand.BAND_6_5, ctx.categoryBands[QuestionCategory.PARAPHRASING])
            assertEquals(AdaptiveBand.BAND_7_5, ctx.categoryBands[QuestionCategory.READING])
            assertEquals(AdaptiveBand.BAND_6_0, ctx.translationBand)
            assertTrue(FocusArea.ACADEMIC_COLLOCATIONS in ctx.weakFocusAreas)
            assertTrue(FocusArea.CORE_MEANING_ACCURACY in ctx.weakFocusAreas)
            assertEquals(5, ctx.targetVocabularyWords.size)
            assertEquals(listOf("Due4", "Due3", "Due2", "Due1", "Due6"), ctx.targetVocabularyWords)

            assertEquals(
                mapOf(
                    QuestionCategory.VOCABULARY to 5.5,
                    QuestionCategory.GRAMMAR to 7.0,
                    QuestionCategory.PARAPHRASING to 6.5,
                    QuestionCategory.READING to 7.5,
                ),
                loaded.quiz.categoryBands,
            )
            assertEquals(listOf("Due4", "Due3", "Due2", "Due1", "Due6"), loaded.quiz.targetVocabularyWords)

            // Regenerate preserves wiring
            val regen = coordinator.regenerateTodayQuiz() as DailyQuizLoadResult.Ready
            assertEquals(loaded.quiz.targetVocabularyWords, regen.quiz.targetVocabularyWords)
            assertEquals(loaded.quiz.categoryBands, regen.quiz.categoryBands)
            assertEquals(2, aiClient.generateCalls.get())
        }

    @Test
    fun completionRecordsBankedWordEncountersWithoutPromotingMasteryOrNextReviewDate() =
        runTest {
            val words =
                listOf(
                    VocabularyEntry(
                        normalizedWord = "mitigate",
                        displayWord = "mitigate",
                        masteryState = MasteryState.UNFAMILIAR,
                        lookupStatus = LookupStatus.READY,
                        intervalDays = 1,
                        nextReviewDate = "2027-01-01",
                        createdAt = 1L,
                        updatedAt = 1L,
                    ),
                    VocabularyEntry(
                        normalizedWord = "pragmatic",
                        displayWord = "pragmatic",
                        masteryState = MasteryState.LEARNING,
                        lookupStatus = LookupStatus.READY,
                        intervalDays = 3,
                        nextReviewDate = "2027-01-02",
                        createdAt = 1L,
                        updatedAt = 1L,
                    ),
                    VocabularyEntry(
                        normalizedWord = "ubiquitous",
                        displayWord = "ubiquitous",
                        masteryState = MasteryState.UNFAMILIAR,
                        lookupStatus = LookupStatus.READY,
                        intervalDays = 1,
                        nextReviewDate = "2027-01-01",
                        createdAt = 1L,
                        updatedAt = 1L,
                    ),
                )
            words.forEach { vocabularyRepository.upsert(it) }

            aiClient.nextGenerateResult =
                QuizAiResult.Success(
                    GeneratedDailyQuiz(
                        questions =
                            (0 until 10).map { i ->
                                McqQuestion(
                                    index = i,
                                    category = QuestionCategory.entries[i % 4],
                                    stem = if (i == 0) "Cities try to mitigate congestion." else "Stem $i",
                                    options = listOf("A", "B", "C", "D"),
                                    correctOptionIndex = 0,
                                    explanationZh = "解",
                                    keyVocabulary =
                                        if (i == 1) {
                                            listOf(McqKeyVocabulary("pragmatic", "adj.", "務實的", ""))
                                        } else {
                                            emptyList()
                                        },
                                )
                            },
                        translationPrompt = TranslationPrompt("題", listOf("Ref")),
                    ),
                )

            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()

            // Answer Q0 correctly (contains token "mitigate") and Q1 wrong (keyVocabulary "pragmatic")
            coordinator.answerMcq(dateKey, 0, 0)
            coordinator.answerMcq(dateKey, 1, 1)
            // Not completed yet -> encounter counts must still be 0
            assertEquals(0, vocabularyRepository.getByNormalizedWord("mitigate")!!.contextEncounterCount)
            assertEquals(0, vocabularyRepository.getByNormalizedWord("pragmatic")!!.contextEncounterCount)

            // Answer remaining questions and complete via self-check
            (2 until 10).forEach { i -> coordinator.answerMcq(dateKey, i, 0) }
            coordinator.revealSelfCheck(dateKey, "My draft")

            val mitigate = vocabularyRepository.getByNormalizedWord("mitigate")!!
            assertEquals(1, mitigate.contextEncounterCount)
            assertEquals(1, mitigate.contextCorrectCount)
            assertEquals(MasteryState.UNFAMILIAR, mitigate.masteryState)
            assertEquals("2027-01-01", mitigate.nextReviewDate)

            val pragmatic = vocabularyRepository.getByNormalizedWord("pragmatic")!!
            assertEquals(1, pragmatic.contextEncounterCount)
            assertEquals(0, pragmatic.contextCorrectCount)
            assertEquals(MasteryState.LEARNING, pragmatic.masteryState)
            assertEquals("2027-01-02", pragmatic.nextReviewDate)

            // Target word not matched verbatim in stem still counts encounter without inflating correct count
            val ubiquitous = vocabularyRepository.getByNormalizedWord("ubiquitous")!!
            assertEquals(1, ubiquitous.contextEncounterCount)
            assertEquals(0, ubiquitous.contextCorrectCount)
            assertEquals(MasteryState.UNFAMILIAR, ubiquitous.masteryState)
            assertEquals("2027-01-01", ubiquitous.nextReviewDate)

            // Subsequent revealSelfCheck must not double-count encounters
            coordinator.revealSelfCheck(dateKey, "Updated draft")
            assertEquals(1, vocabularyRepository.getByNormalizedWord("mitigate")!!.contextEncounterCount)
        }

    @Test
    fun stalePostEvalQuizReplacedDoesNotRecordVocabularyEncounters() =
        runTest {
            vocabularyRepository.upsert(
                VocabularyEntry(
                    normalizedWord = "mitigate",
                    displayWord = "mitigate",
                    masteryState = MasteryState.UNFAMILIAR,
                    lookupStatus = LookupStatus.READY,
                    intervalDays = 1,
                    nextReviewDate = "2027-01-01",
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            coordinator.ensureTodayQuizLoaded()
            val dateKey = coordinator.todayDateKey()
            (0 until 10).forEach { i -> coordinator.answerMcq(dateKey, i, 0) }
            val gate = CompletableDeferred<Unit>()
            aiClient.evalGate = gate
            val evalDeferred = async { coordinator.submitTranslationForEvaluation(dateKey, "draft") }
            testScheduler.runCurrent()
            val oldQuiz = repository.getByDate(dateKey)!!
            repository.upsert(oldQuiz.copy(createdAt = oldQuiz.createdAt + 5000L))
            gate.complete(Unit)

            assertEquals(TranslationSubmitResult.QuizReplaced, evalDeferred.await())
            assertEquals(0, vocabularyRepository.getByNormalizedWord("mitigate")!!.contextEncounterCount)
        }

    private suspend fun completeTodayQuizViaSelfCheck(): DailyQuiz {
        coordinator.ensureTodayQuizLoaded()
        return answerAllMcqsAndSelfCheck(coordinator.todayDateKey())
    }

    private suspend fun answerAllMcqsAndSelfCheck(dateKey: String): DailyQuiz {
        (0 until 10).forEach { idx -> coordinator.answerMcq(dateKey, idx, idx % 4) }
        return coordinator.revealSelfCheck(dateKey, "My translation")!!
    }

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
        var generateGate: CompletableDeferred<Unit>? = null
        var evalGate: CompletableDeferred<Unit>? = null
        var nextGenerateResult: QuizAiResult<GeneratedDailyQuiz>? = null
        var nextEvalResult: QuizAiResult<TranslationEvaluationResult>? = null
        var lastEvalBand: TargetBand? = null
        var lastGenerateContext: QuizGenerationContext? = null

        override suspend fun generateDailyQuiz(
            context: QuizGenerationContext,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> {
            val callIndex = generateCalls.incrementAndGet()
            lastGenerateContext = context
            generateGate?.await()
            nextGenerateResult?.let { return it }
            return QuizAiResult.Success(
                GeneratedDailyQuiz(
                    questions =
                        (0 until 10).map { i ->
                            McqQuestion(
                                index = i,
                                category = QuestionCategory.entries[i % QuestionCategory.entries.size],
                                passage = if (i % 4 == 3) "Sample passage $callIndex." else null,
                                stem = "Question $i (set $callIndex)",
                                options = listOf("A", "B", "C", "D"),
                                correctOptionIndex = i % 4,
                                explanationZh = "解析 $i",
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
            lastEvalBand = targetBand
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
        ): QuizAiResult<List<VocabularyLookupItem>> = QuizAiResult.Success(emptyList())

        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): QuizAiResult<Unit> = QuizAiResult.Success(Unit)
    }
}
