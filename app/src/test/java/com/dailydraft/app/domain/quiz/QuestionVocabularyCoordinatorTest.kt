package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DifficultyDelta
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
import com.dailydraft.app.domain.vocab.VocabularyEnrichmentResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

class QuestionVocabularyCoordinatorTest {
    private lateinit var quizRepository: FakeDailyQuizRepository
    private lateinit var difficultyRepository: FakeCategoryDifficultyRepository
    private lateinit var difficultyCoordinator: CategoryDifficultyCoordinator
    private lateinit var vocabularyRepository: FakeVocabularyRepository
    private lateinit var vocabularyBankCoordinator: VocabularyBankCoordinator
    private lateinit var settingsRepository: FakeQuizSettingsRepository
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var aiClient: FakeQuizAiClient
    private lateinit var clock: MutableClock
    private lateinit var dailyQuizCoordinator: DailyQuizCoordinator
    private lateinit var coordinator: QuestionVocabularyCoordinator

    private val initialMillis = Instant.parse("2027-01-02T09:00:00Z").toEpochMilli()
    private val testZone = ZoneId.of("Asia/Taipei")

    @Before
    fun setUp() {
        quizRepository = FakeDailyQuizRepository()
        difficultyRepository = FakeCategoryDifficultyRepository()
        vocabularyRepository = FakeVocabularyRepository()
        settingsRepository = FakeQuizSettingsRepository(QuizSettings(targetBand = TargetBand.BAND_7_5))
        apiKeyStore = FakeApiKeyStore("AIzaSyValidKey")
        aiClient = FakeQuizAiClient()
        clock = MutableClock(initialMillis, testZone)
        difficultyCoordinator =
            CategoryDifficultyCoordinator(
                dailyQuizRepository = quizRepository,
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
        dailyQuizCoordinator =
            DailyQuizCoordinator(
                dailyQuizRepository = quizRepository,
                categoryDifficultyCoordinator = difficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                quizSettingsRepository = settingsRepository,
                apiKeyStore = apiKeyStore,
                quizAiClient = aiClient,
                transactionRunner = TransactionRunner.Direct,
                clock = clock,
            )
        coordinator =
            QuestionVocabularyCoordinator(
                dailyQuizRepository = quizRepository,
                categoryDifficultyCoordinator = difficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                transactionRunner = TransactionRunner.Direct,
                clock = clock,
            )
    }

    @Test
    fun toggleMarksKeyVocabDemotesEntryAndPreservesAnswerAndCompletedAt() =
        runTest {
            val mastered =
                VocabularyEntry(
                    normalizedWord = "mitigate",
                    displayWord = "mitigate",
                    partOfSpeech = "v.",
                    meaningZh = "減輕",
                    masteryState = MasteryState.MASTERED,
                    lookupStatus = LookupStatus.READY,
                    intervalDays = 14,
                    nextReviewDate = "2027-01-16",
                    unfamiliarMarkCount = 1,
                    createdAt = 100L,
                    updatedAt = 200L,
                )
            vocabularyRepository.upsert(mastered)

            val eval =
                TranslationEvaluation(
                    verdict = TranslationVerdict.PASS,
                    feedbackZh = "好",
                    tipsZh = emptyList(),
                    referenceTranslations = listOf("Ref."),
                    evaluatedAt = 900L,
                    modelId = "gemini-3-flash-preview",
                )
            val keyVocab = McqKeyVocabulary("Mitigate", "v.", "減輕；緩和", "mitigate risks")
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    completedAt = 1_000L,
                    evaluation = eval,
                    questions =
                        listOf(
                            sampleQuestion(
                                index = 0,
                                category = QuestionCategory.GRAMMAR,
                                selectedOptionIndex = 1,
                                keyVocabulary = listOf(keyVocab),
                            ),
                        ),
                )
            quizRepository.upsert(quiz)

            val markResult =
                coordinator.toggleQuestionUnfamiliarWord(
                    dateKey = "2027-01-02",
                    questionIndex = 0,
                    rawWord = "Mitigate!",
                    keyVocabHint = keyVocab,
                )

            assertEquals(listOf("mitigate"), markResult.addedKeys)
            assertNull(markResult.removedKey)
            assertNull(markResult.enrichmentResult)
            assertEquals(0, aiClient.lookupCalls.get())

            val updatedQuiz = quizRepository.getByDate("2027-01-02")!!
            val updatedQ = updatedQuiz.questions.first()
            assertEquals(listOf("mitigate"), updatedQ.unfamiliarWords)
            assertEquals(1, updatedQ.selectedOptionIndex)
            assertEquals("My draft", updatedQuiz.translationAnswer)
            assertEquals(eval, updatedQuiz.translationEvaluation)
            assertEquals(true, updatedQuiz.selfChecked)
            assertEquals(1_000L, updatedQuiz.completedAt)

            val entry = vocabularyRepository.getByNormalizedWord("mitigate")!!
            assertEquals(MasteryState.UNFAMILIAR, entry.masteryState)
            assertEquals(1, entry.intervalDays)
            assertEquals("2027-01-02", entry.nextReviewDate)
            assertEquals(2, entry.unfamiliarMarkCount)
            assertEquals("mitigate risks", entry.collocationOrExample)
            assertEquals("2027-01-02", entry.sourceDateKey)
            assertEquals(0, entry.sourceQuestionIndex)
            assertEquals("Stem 0", entry.sourceContextSentence)

            // Unmark removes badge without deleting VocabularyEntry
            val unmarkResult =
                coordinator.toggleQuestionUnfamiliarWord(
                    dateKey = "2027-01-02",
                    questionIndex = 0,
                    rawWord = "mitigate",
                )
            assertTrue(unmarkResult.addedKeys.isEmpty())
            assertEquals("mitigate", unmarkResult.removedKey)
            assertTrue(
                quizRepository
                    .getByDate("2027-01-02")!!
                    .questions
                    .first()
                    .unfamiliarWords
                    .isEmpty(),
            )
            assertEquals(2, vocabularyRepository.getByNormalizedWord("mitigate")!!.unfamiliarMarkCount)
        }

    @Test
    fun toggleCustomWordSavesPendingInTransactionThenLooksUpOnlineOrFallsBackOffline() =
        runTest {
            val quiz = sampleQuiz(dateKey = "2027-01-02", completedAt = null)
            quizRepository.upsert(quiz)

            var sawPendingDuringLookup = false
            aiClient.onLookup = {
                sawPendingDuringLookup =
                    vocabularyRepository.getByNormalizedWord("ubiquitous")?.lookupStatus == LookupStatus.PENDING
                QuizAiResult.Success(
                    listOf(VocabularyLookupItem("ubiquitous", "adj.", "無所不在的", "ubiquitous impact")),
                )
            }

            val onlineResult =
                coordinator.toggleQuestionUnfamiliarWord(
                    dateKey = "2027-01-02",
                    questionIndex = 0,
                    rawWord = "Ubiquitous",
                )
            assertTrue(sawPendingDuringLookup)
            assertEquals(listOf("ubiquitous"), onlineResult.addedKeys)
            assertTrue(onlineResult.enrichmentResult is VocabularyEnrichmentResult.Completed)
            assertEquals(LookupStatus.READY, vocabularyRepository.getByNormalizedWord("ubiquitous")!!.lookupStatus)
            assertEquals("無所不在的", vocabularyRepository.getByNormalizedWord("ubiquitous")!!.meaningZh)

            // Offline / API error keeps saved word as PENDING
            aiClient.onLookup = { QuizAiResult.Failure(QuizAiError.Offline) }
            val offlineResult =
                coordinator.toggleQuestionUnfamiliarWord(
                    dateKey = "2027-01-02",
                    questionIndex = 0,
                    rawWord = "pragmatic",
                )
            assertEquals(
                VocabularyEnrichmentResult.Failed(QuizAiError.Offline),
                offlineResult.enrichmentResult,
            )
            assertEquals(LookupStatus.PENDING, vocabularyRepository.getByNormalizedWord("pragmatic")!!.lookupStatus)

            // Missing API key keeps saved word as PENDING
            apiKeyStore.clearApiKey()
            val noKeyResult =
                coordinator.toggleQuestionUnfamiliarWord(
                    dateKey = "2027-01-02",
                    questionIndex = 0,
                    rawWord = "coherent",
                )
            assertEquals(VocabularyEnrichmentResult.MissingApiKey, noKeyResult.enrichmentResult)
            assertEquals(LookupStatus.PENDING, vocabularyRepository.getByNormalizedWord("coherent")!!.lookupStatus)
        }

    @Test
    fun markQuestionWordsUnfamiliarMultiSelectSkipsExistingAndBatchesLookup() =
        runTest {
            val keyVocab = McqKeyVocabulary("resilient", "adj.", "有韌性的", "resilient cities")
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    completedAt = null,
                    questions =
                        listOf(
                            sampleQuestion(
                                index = 0,
                                category = QuestionCategory.READING,
                                selectedOptionIndex = 0,
                                keyVocabulary = listOf(keyVocab),
                                unfamiliarWords = listOf("existing"),
                            ),
                        ),
                )
            quizRepository.upsert(quiz)
            vocabularyRepository.upsert(
                VocabularyEntry(
                    normalizedWord = "existing",
                    displayWord = "existing",
                    masteryState = MasteryState.UNFAMILIAR,
                    lookupStatus = LookupStatus.PENDING,
                    intervalDays = 1,
                    nextReviewDate = "2027-01-02",
                    unfamiliarMarkCount = 3,
                    createdAt = 1L,
                    updatedAt = 1L,
                ),
            )
            aiClient.onLookup = { words ->
                QuizAiResult.Success(
                    words.map { VocabularyLookupItem(it, "v.", "釋義-$it", "") },
                )
            }

            val result =
                coordinator.markQuestionWordsUnfamiliar(
                    dateKey = "2027-01-02",
                    questionIndex = 0,
                    words = listOf("Existing", "resilient", "mitigate", "MITIGATE", "alleviate"),
                )

            assertEquals(listOf("resilient", "mitigate", "alleviate"), result.addedKeys)
            assertEquals(
                listOf("existing", "resilient", "mitigate", "alleviate"),
                quizRepository
                    .getByDate("2027-01-02")!!
                    .questions
                    .first()
                    .unfamiliarWords,
            )
            // Already-marked word was not double-incremented
            assertEquals(3, vocabularyRepository.getByNormalizedWord("existing")!!.unfamiliarMarkCount)
            // Key vocab hint attached and not sent to AI lookup
            assertEquals("有韌性的", vocabularyRepository.getByNormalizedWord("resilient")!!.meaningZh)
            assertEquals(listOf("mitigate", "alleviate"), aiClient.lastLookupWords)
            assertEquals(LookupStatus.READY, vocabularyRepository.getByNormalizedWord("mitigate")!!.lookupStatus)
            assertEquals(LookupStatus.PENDING, vocabularyRepository.getByNormalizedWord("existing")!!.lookupStatus)
        }

    @Test
    fun unfamiliarMarkPreCompletionLocksVocabularyStepUpEvenAt100Percent() =
        runTest {
            difficultyRepository.upsertAll(
                QuestionCategory.entries.map { category ->
                    CategoryDifficulty(
                        category = category,
                        currentBand = AdaptiveBand.BAND_6_5,
                        consecutiveHighScoreCount = 1,
                        lastScorePercent = 100,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = initialMillis - 10_000L,
                    )
                },
            )
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    completedAt = null,
                    selfChecked = false,
                    questions =
                        listOf(
                            sampleQuestion(index = 0, category = QuestionCategory.VOCABULARY, selectedOptionIndex = 0),
                            sampleQuestion(index = 1, category = QuestionCategory.GRAMMAR, selectedOptionIndex = 0),
                        ),
                )
            quizRepository.upsert(quiz)

            coordinator.toggleQuestionUnfamiliarWord(
                dateKey = "2027-01-02",
                questionIndex = 0,
                rawWord = "obscure",
            )
            dailyQuizCoordinator.revealSelfCheck(dateKey = "2027-01-02", currentDraft = "Done")

            val diffs = difficultyRepository.getAll().associateBy { it.category }
            val vocab = diffs[QuestionCategory.VOCABULARY]!!
            assertEquals(AdaptiveBand.BAND_6_5, vocab.currentBand)
            assertEquals(DifficultyDelta.HELD, vocab.lastDelta)
            assertEquals(0, vocab.consecutiveHighScoreCount)

            val grammar = diffs[QuestionCategory.GRAMMAR]!!
            assertEquals(AdaptiveBand.BAND_7_0, grammar.currentBand)
            assertEquals(DifficultyDelta.STEPPED_UP, grammar.lastDelta)
        }

    @Test
    fun unfamiliarMarkPostCompletionSameDayRevertsVocabularyStepUpIdempotently() =
        runTest {
            difficultyRepository.upsertAll(
                QuestionCategory.entries.map { category ->
                    CategoryDifficulty(
                        category = category,
                        currentBand = AdaptiveBand.BAND_6_5,
                        consecutiveHighScoreCount = 1,
                        lastScorePercent = 100,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = initialMillis - 10_000L,
                    )
                },
            )
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    completedAt = null,
                    selfChecked = false,
                    questions =
                        listOf(
                            sampleQuestion(index = 0, category = QuestionCategory.VOCABULARY, selectedOptionIndex = 0),
                        ),
                )
            quizRepository.upsert(quiz)

            dailyQuizCoordinator.revealSelfCheck(dateKey = "2027-01-02", currentDraft = "Done")
            val steppedUp = difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }
            assertEquals(AdaptiveBand.BAND_7_0, steppedUp.currentBand)
            assertEquals(DifficultyDelta.STEPPED_UP, steppedUp.lastDelta)

            clock.millisValue += 5_000L
            coordinator.toggleQuestionUnfamiliarWord(
                dateKey = "2027-01-02",
                questionIndex = 0,
                rawWord = "obscure",
            )
            val reverted = difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }
            assertEquals(AdaptiveBand.BAND_6_5, reverted.currentBand)
            assertEquals(DifficultyDelta.HELD, reverted.lastDelta)
            assertEquals(0, reverted.consecutiveHighScoreCount)

            // Marking another unfamiliar word must NOT revert a second time
            clock.millisValue += 5_000L
            coordinator.toggleQuestionUnfamiliarWord(
                dateKey = "2027-01-02",
                questionIndex = 0,
                rawWord = "esoteric",
            )
            val afterSecondMark = difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }
            assertEquals(AdaptiveBand.BAND_6_5, afterSecondMark.currentBand)
            assertEquals(DifficultyDelta.HELD, afterSecondMark.lastDelta)
        }

    @Test
    fun unfamiliarMarkPostCompletionSameDayClearsFirstHighScoreStreak() =
        runTest {
            difficultyRepository.upsertAll(
                QuestionCategory.entries.map { category ->
                    CategoryDifficulty(
                        category = category,
                        currentBand = AdaptiveBand.BAND_6_5,
                        consecutiveHighScoreCount = 0,
                        lastScorePercent = 70,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = initialMillis - 10_000L,
                    )
                },
            )
            val quiz =
                sampleQuiz(
                    dateKey = "2027-01-02",
                    completedAt = null,
                    selfChecked = false,
                    questions =
                        listOf(
                            sampleQuestion(index = 0, category = QuestionCategory.VOCABULARY, selectedOptionIndex = 0),
                        ),
                )
            quizRepository.upsert(quiz)

            dailyQuizCoordinator.revealSelfCheck(dateKey = "2027-01-02", currentDraft = "Done")
            val afterFirstHigh = difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }
            assertEquals(AdaptiveBand.BAND_6_5, afterFirstHigh.currentBand)
            assertEquals(DifficultyDelta.HELD, afterFirstHigh.lastDelta)
            assertEquals(1, afterFirstHigh.consecutiveHighScoreCount)

            clock.millisValue += 5_000L
            coordinator.toggleQuestionUnfamiliarWord(
                dateKey = "2027-01-02",
                questionIndex = 0,
                rawWord = "esoteric",
            )

            val cleared = difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }
            assertEquals(AdaptiveBand.BAND_6_5, cleared.currentBand)
            assertEquals(DifficultyDelta.HELD, cleared.lastDelta)
            assertEquals(0, cleared.consecutiveHighScoreCount)
        }

    @Test
    fun postCompletionMarkIgnoresManualResetHistoricalDatesAndNonVocabCategories() =
        runTest {
            val completedAt = initialMillis
            difficultyRepository.upsertAll(
                listOf(
                    CategoryDifficulty(
                        category = QuestionCategory.VOCABULARY,
                        currentBand = AdaptiveBand.BAND_7_5,
                        consecutiveHighScoreCount = 0,
                        lastScorePercent = 100,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = completedAt + 1_000L,
                    ),
                ),
            )
            quizRepository.upsert(
                sampleQuiz(
                    dateKey = "2027-01-02",
                    completedAt = completedAt,
                    questions =
                        listOf(
                            sampleQuestion(index = 0, category = QuestionCategory.VOCABULARY, selectedOptionIndex = 0),
                            sampleQuestion(index = 1, category = QuestionCategory.GRAMMAR, selectedOptionIndex = 0),
                        ),
                ),
            )
            quizRepository.upsert(
                sampleQuiz(
                    dateKey = "2027-01-01",
                    completedAt = completedAt - 86_400_000L,
                    questions =
                        listOf(
                            sampleQuestion(index = 0, category = QuestionCategory.VOCABULARY, selectedOptionIndex = 0),
                        ),
                ),
            )

            // Manual reset (HELD) must not be reverted
            coordinator.toggleQuestionUnfamiliarWord("2027-01-02", 0, "wordone")
            assertEquals(
                AdaptiveBand.BAND_7_5,
                difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }.currentBand,
            )

            // Historical date must not revert even if VOCABULARY is STEPPED_UP today
            difficultyRepository.upsertAll(
                listOf(
                    CategoryDifficulty(
                        category = QuestionCategory.VOCABULARY,
                        currentBand = AdaptiveBand.BAND_7_0,
                        lastDelta = DifficultyDelta.STEPPED_UP,
                        updatedAt = completedAt,
                    ),
                ),
            )
            coordinator.toggleQuestionUnfamiliarWord("2027-01-01", 0, "wordtwo")
            assertEquals(
                AdaptiveBand.BAND_7_0,
                difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }.currentBand,
            )

            // Non-VOCABULARY category on today's quiz must not revert VOCABULARY
            coordinator.toggleQuestionUnfamiliarWord("2027-01-02", 1, "wordthree")
            assertEquals(
                AdaptiveBand.BAND_7_0,
                difficultyRepository.getAll().first { it.category == QuestionCategory.VOCABULARY }.currentBand,
            )
        }

    @Test
    fun invalidWordsMissingQuizAndMissingQuestionIndexAreHandledSafely() =
        runTest {
            val missing = coordinator.toggleQuestionUnfamiliarWord("2027-01-09", 0, "mitigate")
            assertNull(missing.quiz)
            assertTrue(missing.addedKeys.isEmpty())

            quizRepository.upsert(sampleQuiz(dateKey = "2027-01-02", completedAt = null))
            val blank = coordinator.toggleQuestionUnfamiliarWord("2027-01-02", 0, "  !!!  ")
            assertTrue(blank.addedKeys.isEmpty())
            assertTrue(vocabularyRepository.getAll().isEmpty())

            val badIndex = coordinator.markQuestionWordsUnfamiliar("2027-01-02", 99, listOf("mitigate"))
            assertTrue(badIndex.addedKeys.isEmpty())
            assertTrue(vocabularyRepository.getAll().isEmpty())
        }

    private fun sampleQuiz(
        dateKey: String,
        completedAt: Long?,
        selfChecked: Boolean = completedAt != null,
        evaluation: TranslationEvaluation? = null,
        questions: List<McqQuestion> =
            listOf(sampleQuestion(index = 0, category = QuestionCategory.VOCABULARY, selectedOptionIndex = 0)),
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions = questions,
            translationPrompt = TranslationPrompt("題目", listOf("Ref.")),
            translationAnswer = "My draft",
            translationEvaluation = evaluation,
            selfChecked = selfChecked,
            generationModelId = "gemini-3-flash-preview",
            createdAt = initialMillis - 2_000L,
            completedAt = completedAt,
        )

    private fun sampleQuestion(
        index: Int,
        category: QuestionCategory,
        selectedOptionIndex: Int?,
        keyVocabulary: List<McqKeyVocabulary> = emptyList(),
        unfamiliarWords: List<String> = emptyList(),
    ): McqQuestion =
        McqQuestion(
            index = index,
            category = category,
            stem = "Stem $index",
            options = listOf("Option A", "Option B", "Option C", "Option D"),
            correctOptionIndex = 0,
            explanationZh = "解釋 $index",
            selectedOptionIndex = selectedOptionIndex,
            keyVocabulary = keyVocabulary,
            unfamiliarWords = unfamiliarWords,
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
        val lookupCalls = AtomicInteger(0)
        var lastLookupWords: List<String> = emptyList()
        var onLookup: (suspend (List<String>) -> QuizAiResult<List<VocabularyLookupItem>>)? = null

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
        ): QuizAiResult<List<VocabularyLookupItem>> {
            lookupCalls.incrementAndGet()
            lastLookupWords = words
            return onLookup?.invoke(words) ?: QuizAiResult.Success(emptyList())
        }

        override suspend fun testConnection(
            modelId: String,
            apiKey: String,
        ): QuizAiResult<Unit> = QuizAiResult.Success(Unit)
    }
}
