package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.review.TransactionRunner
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
        settingsRepository = FakeQuizSettingsRepository(QuizSettings(targetBand = TargetBand.BAND_7_5))
        apiKeyStore = FakeApiKeyStore("AIzaSyValidKey")
        aiClient = FakeQuizAiClient()
        clock = MutableClock(initialMillis, testZone)
        coordinator =
            DailyQuizCoordinator(
                dailyQuizRepository = repository,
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

        override suspend fun getByDate(dateKey: String): DailyQuiz? = state.value[dateKey]

        override suspend fun upsert(quiz: DailyQuiz) {
            state.value = state.value + (quiz.dateKey to quiz)
        }

        override suspend fun deleteByDate(dateKey: String) {
            state.value = state.value - dateKey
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
        val generateCalls = AtomicInteger(0)
        val evalCalls = AtomicInteger(0)
        var generateGate: CompletableDeferred<Unit>? = null
        var evalGate: CompletableDeferred<Unit>? = null
        var nextGenerateResult: QuizAiResult<GeneratedDailyQuiz>? = null
        var nextEvalResult: QuizAiResult<TranslationEvaluationResult>? = null
        var lastEvalBand: TargetBand? = null

        override suspend fun generateDailyQuiz(
            targetBand: TargetBand,
            modelId: String,
            apiKey: String,
        ): QuizAiResult<GeneratedDailyQuiz> {
            val callIndex = generateCalls.incrementAndGet()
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

        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): QuizAiResult<Unit> = QuizAiResult.Success(Unit)
    }
}
