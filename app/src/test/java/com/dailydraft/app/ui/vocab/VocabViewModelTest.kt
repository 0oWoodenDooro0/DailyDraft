package com.dailydraft.app.ui.vocab

import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.model.VocabularyFilter
import com.dailydraft.app.domain.quiz.GeneratedDailyQuiz
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.QuizGenerationContext
import com.dailydraft.app.domain.quiz.TranslationEvaluationResult
import com.dailydraft.app.domain.quiz.VocabularyLookupItem
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
class VocabViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val fixedClock = Clock.fixed(Instant.parse("2027-01-02T08:00:00Z"), ZoneId.of("UTC"))
    private lateinit var repository: FakeVocabularyRepository
    private lateinit var aiClient: FakeQuizAiClient
    private lateinit var apiKeyStore: FakeApiKeyStore
    private lateinit var coordinator: VocabularyBankCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeVocabularyRepository()
        aiClient = FakeQuizAiClient()
        apiKeyStore = FakeApiKeyStore("AIzaSyTestKey")
        coordinator =
            VocabularyBankCoordinator(
                vocabularyRepository = repository,
                transactionRunner = TransactionRunner.Direct,
                quizAiClient = aiClient,
                quizSettingsRepository = FakeQuizSettingsRepository(QuizSettings()),
                apiKeyStore = apiKeyStore,
                degradedEventLogger = DegradedEventLogger { _, _ -> },
                clock = fixedClock,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): VocabViewModel = VocabViewModel(coordinator)

    @Test
    fun emitsSummaryAndAppliesSearchAndFilters() =
        runTest {
            repository.setEntries(
                listOf(
                    sampleEntry("mitigate", MasteryState.UNFAMILIAR, LookupStatus.READY, "減輕", "2027-01-01"),
                    sampleEntry("ephemeral", MasteryState.LEARNING, LookupStatus.PENDING, "", "2027-01-02"),
                    sampleEntry("candid", MasteryState.MASTERED, LookupStatus.READY, "坦率的", "2027-01-10"),
                ),
            )
            val vm = createViewModel()
            runCurrent()

            val initial = vm.uiState.value
            assertFalse(initial.isLoading)
            assertEquals("2027-01-02", initial.todayDateKey)
            assertEquals(3, initial.summary.totalCount)
            assertEquals(2, initial.summary.dueCount)
            assertEquals(1, initial.summary.pendingLookupCount)
            assertEquals(1, initial.summary.unfamiliarCount)
            assertEquals(1, initial.summary.learningCount)
            assertEquals(1, initial.summary.masteredCount)
            assertEquals(3, initial.filteredEntries.size)

            vm.onSelectFilter(VocabularyFilter.PENDING_LOOKUP)
            runCurrent()
            assertEquals(
                listOf("ephemeral"),
                vm.uiState.value.filteredEntries
                    .map { it.normalizedWord },
            )

            vm.onSelectFilter(VocabularyFilter.DUE)
            runCurrent()
            assertEquals(
                setOf("mitigate", "ephemeral"),
                vm.uiState.value.filteredEntries
                    .map { it.normalizedWord }
                    .toSet(),
            )

            vm.onSelectFilter(VocabularyFilter.ALL)
            vm.onSearchQueryChanged("減輕")
            runCurrent()
            assertEquals(
                listOf("mitigate"),
                vm.uiState.value.filteredEntries
                    .map { it.normalizedWord },
            )
        }

    @Test
    fun manualAddValidatesInputSavesPendingWhenBlankAndEditsExistingEntry() =
        runTest {
            val vm = createViewModel()
            runCurrent()

            vm.onOpenEditor()
            vm.onUpdateEditor(
                vm.uiState.value.editorDialog!!
                    .copy(word = "!!!"),
            )
            vm.onSaveEditor()
            runCurrent()
            assertNotNull(
                vm.uiState.value.editorDialog
                    ?.errorMessage,
            )
            assertTrue(repository.getAll().isEmpty())

            vm.onUpdateEditor(
                vm.uiState.value.editorDialog!!.copy(
                    word = "  Pragmatic  ",
                    partOfSpeech = "adj.",
                    meaningZh = "",
                ),
            )
            vm.onSaveEditor()
            runCurrent()
            assertNull(vm.uiState.value.editorDialog)
            val saved = repository.getByNormalizedWord("pragmatic")!!
            assertEquals(LookupStatus.PENDING, saved.lookupStatus)
            assertEquals(MasteryState.UNFAMILIAR, saved.masteryState)
            assertEquals("2027-01-02", saved.nextReviewDate)

            // Edit to fill meaning
            vm.onOpenEditor(saved)
            vm.onUpdateEditor(
                vm.uiState.value.editorDialog!!.copy(
                    meaningZh = "務實的",
                    collocationOrExample = "pragmatic solution",
                ),
            )
            vm.onSaveEditor()
            runCurrent()
            val updated = repository.getByNormalizedWord("pragmatic")!!
            assertEquals(LookupStatus.READY, updated.lookupStatus)
            assertEquals("務實的", updated.meaningZh)
            assertEquals("pragmatic solution", updated.collocationOrExample)
        }

    @Test
    fun duplicateRenameShowsInlineErrorWithoutClosingDialog() =
        runTest {
            val first = sampleEntry("mitigate", MasteryState.UNFAMILIAR, LookupStatus.READY, "減輕", "2027-01-02")
            val second = sampleEntry("candid", MasteryState.LEARNING, LookupStatus.READY, "坦率的", "2027-01-03")
            repository.setEntries(listOf(first, second))
            val vm = createViewModel()
            runCurrent()

            vm.onOpenEditor(first)
            vm.onUpdateEditor(
                vm.uiState.value.editorDialog!!
                    .copy(word = "Candid"),
            )
            vm.onSaveEditor()
            runCurrent()

            assertNotNull(
                vm.uiState.value.editorDialog
                    ?.errorMessage,
            )
            assertNotNull(repository.getByNormalizedWord("mitigate"))
            assertEquals("坦率的", repository.getByNormalizedWord("candid")?.meaningZh)
        }

    @Test
    fun deleteFlowRemovesSelectedEntryOnlyAfterConfirmation() =
        runTest {
            val entry = sampleEntry("opaque", MasteryState.UNFAMILIAR, LookupStatus.READY, "晦澀的", "2027-01-02")
            repository.setEntries(listOf(entry))
            val vm = createViewModel()
            runCurrent()

            vm.onRequestDelete(entry)
            assertEquals(entry, vm.uiState.value.pendingDeleteEntry)

            vm.onRequestDelete(null)
            assertNull(vm.uiState.value.pendingDeleteEntry)
            assertEquals(1, repository.getAll().size)

            vm.onRequestDelete(entry)
            vm.onConfirmDelete()
            runCurrent()
            assertNull(vm.uiState.value.pendingDeleteEntry)
            assertTrue(repository.getAll().isEmpty())
        }

    @Test
    fun flashcardReviewAdvancesThroughDueDeckRecordsCountsAndUpdatesRepository() =
        runTest {
            repository.setEntries(
                listOf(
                    sampleEntry("mitigate", MasteryState.UNFAMILIAR, LookupStatus.READY, "減輕", "2027-01-01"),
                    sampleEntry("ephemeral", MasteryState.LEARNING, LookupStatus.READY, "短暫的", "2027-01-02"),
                    sampleEntry("candid", MasteryState.MASTERED, LookupStatus.READY, "坦率的", "2027-01-10"),
                ),
            )
            val vm = createViewModel()
            runCurrent()

            vm.onStartFlashcardReview()
            val startSession = vm.uiState.value.flashcardSession!!
            assertFalse(startSession.isPracticeMode)
            assertEquals(listOf("mitigate", "ephemeral"), startSession.queue.map { it.normalizedWord })
            assertFalse(startSession.isRevealed)

            vm.onRevealFlashcard()
            assertTrue(
                vm.uiState.value.flashcardSession!!
                    .isRevealed,
            )

            vm.onRateFlashcard(FlashcardRating.GOOD)
            runCurrent()
            val afterFirst = vm.uiState.value.flashcardSession!!
            assertEquals(1, afterFirst.currentIndex)
            assertFalse(afterFirst.isRevealed)
            assertEquals(1, afterFirst.goodCount)
            assertEquals(MasteryState.LEARNING, repository.getByNormalizedWord("mitigate")?.masteryState)
            assertEquals("2027-01-05", repository.getByNormalizedWord("mitigate")?.nextReviewDate)

            vm.onRevealFlashcard()
            vm.onRateFlashcard(FlashcardRating.AGAIN)
            runCurrent()
            val finished = vm.uiState.value.flashcardSession!!
            assertTrue(finished.isCompleted)
            assertEquals(2, finished.reviewedCount)
            assertEquals(1, finished.goodCount)
            assertEquals(1, finished.againCount)
            assertEquals(0, finished.hardCount)
            assertEquals(MasteryState.UNFAMILIAR, repository.getByNormalizedWord("ephemeral")?.masteryState)
            assertEquals("2027-01-03", repository.getByNormalizedWord("ephemeral")?.nextReviewDate)

            vm.onExitFlashcardReview()
            assertNull(vm.uiState.value.flashcardSession)
        }

    @Test
    fun flashcardReviewFallsBackToPracticeModeWhenNoWordsDue() =
        runTest {
            repository.setEntries(
                listOf(
                    sampleEntry("mitigate", MasteryState.UNFAMILIAR, LookupStatus.READY, "減輕", "2027-01-05"),
                    sampleEntry("candid", MasteryState.MASTERED, LookupStatus.READY, "坦率的", "2027-01-10"),
                ),
            )
            val vm = createViewModel()
            runCurrent()

            vm.onStartFlashcardReview()
            val session = vm.uiState.value.flashcardSession!!
            assertTrue(session.isPracticeMode)
            assertEquals(listOf("mitigate"), session.queue.map { it.normalizedWord })
        }

    @Test
    fun enrichPendingLookupsUpdatesUiStateAndReportsPartialOrFailureFeedback() =
        runTest {
            repository.setEntries(
                listOf(
                    sampleEntry("mitigate", MasteryState.UNFAMILIAR, LookupStatus.PENDING, "", "2027-01-02"),
                    sampleEntry("alleviate", MasteryState.UNFAMILIAR, LookupStatus.PENDING, "", "2027-01-02"),
                ),
            )
            aiClient.nextLookupResult =
                QuizAiResult.Success(
                    listOf(VocabularyLookupItem("mitigate", "v.", "減輕", "mitigate risks")),
                )
            val vm = createViewModel()
            runCurrent()

            vm.onEnrichPendingLookups()
            runCurrent()
            assertFalse(vm.uiState.value.isEnrichingPending)
            assertEquals(1, vm.uiState.value.summary.pendingLookupCount)
            assertEquals(
                "已補齊 1/2 筆釋義，仍有 1 筆待查。",
                vm.uiState.value.feedbackMessage,
            )

            aiClient.nextLookupResult = QuizAiResult.Failure(QuizAiError.Offline)
            vm.onEnrichPendingLookups()
            runCurrent()
            assertFalse(vm.uiState.value.isEnrichingPending)
            assertTrue(
                vm.uiState.value.feedbackMessage
                    .orEmpty()
                    .contains("補齊釋義失敗"),
            )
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
        private val flow = MutableStateFlow(!initialKey.isNullOrBlank())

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

    private fun sampleEntry(
        word: String,
        masteryState: MasteryState,
        lookupStatus: LookupStatus,
        meaningZh: String,
        nextReviewDate: String,
    ): VocabularyEntry =
        VocabularyEntry(
            normalizedWord = word.lowercase(),
            displayWord = word,
            partOfSpeech = "adj.",
            meaningZh = meaningZh,
            masteryState = masteryState,
            lookupStatus = lookupStatus,
            intervalDays = if (masteryState == MasteryState.MASTERED) 14 else 1,
            nextReviewDate = nextReviewDate,
            unfamiliarMarkCount = 1,
            createdAt = 100L,
            updatedAt = 100L,
        )

    private class FakeVocabularyRepository : VocabularyRepository {
        private val state = MutableStateFlow<List<VocabularyEntry>>(emptyList())

        fun setEntries(entries: List<VocabularyEntry>) {
            state.value = entries
        }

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
}
