package com.dailydraft.app.ui.review

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiPayload
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.AnchorResolution
import com.dailydraft.app.domain.review.CorrectionAnchorResolver
import com.dailydraft.app.domain.review.DegradedAnchorCause
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.PendingReviewScheduler
import com.dailydraft.app.domain.review.ReviewAiClient
import com.dailydraft.app.domain.review.ReviewCoordinator
import com.dailydraft.app.domain.review.ReviewSubmittedHook
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.review.VocabularySaveResult
import com.dailydraft.app.domain.review.VocabularyUpgradeSaver
import com.dailydraft.app.domain.text.WordCounter
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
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
class ReviewViewModelTest {
    private val testDispatcher = StandardTestDispatcher()
    private val fixedInstant = Instant.parse("2026-12-27T12:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneId.of("UTC"))

    private lateinit var journalRepo: FakeJournalRepository
    private lateinit var reviewRepo: FakeReviewRepository
    private lateinit var vocabRepo: FakeVocabularyRepository
    private lateinit var aiClient: FakeReviewAiClient
    private lateinit var scheduler: RecordingScheduler
    private lateinit var degradedLogs: MutableList<String>
    private lateinit var anchorResolver: CorrectionAnchorResolver
    private lateinit var vocabSaver: FakeVocabularyUpgradeSaver
    private lateinit var coordinator: ReviewCoordinator

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        journalRepo = FakeJournalRepository()
        reviewRepo = FakeReviewRepository()
        vocabRepo = FakeVocabularyRepository()
        aiClient = FakeReviewAiClient()
        scheduler = RecordingScheduler()
        degradedLogs = mutableListOf()
        anchorResolver =
            CorrectionAnchorResolver(
                DegradedEventLogger { _, message -> degradedLogs.add(message) },
            )
        vocabSaver = FakeVocabularyUpgradeSaver()
        coordinator =
            ReviewCoordinator(
                journalRepository = journalRepo,
                reviewRepository = reviewRepo,
                reviewAiClient = aiClient,
                pendingReviewScheduler = scheduler,
                reviewSubmittedHook = ReviewSubmittedHook { _, _, _ -> },
                transactionRunner = TransactionRunner.Direct,
                degradedEventLogger = DegradedEventLogger { _, message -> degradedLogs.add(message) },
                clock = fixedClock,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() =
        ReviewViewModel(
            journalRepository = journalRepo,
            reviewRepository = reviewRepo,
            vocabularyRepository = vocabRepo,
            reviewCoordinator = coordinator,
            correctionAnchorResolver = anchorResolver,
            vocabularyUpgradeSaver = vocabSaver,
        )

    @Test
    fun loadsReviewsDetectsEarlierDraftAndSwitchesSnapshots() =
        runTest {
            val oldBody = "Yesterday I go to work."
            val currentBody = "Yesterday I went to work early."
            val entry = journalRepo.createEntry(currentBody, 1_000L)!!
            journalRepo.updateReviewStatus(entry.id, ReviewStatus.REVIEWED, null, 2_000L)

            val older =
                reviewRepo.saveReview(
                    Review(
                        entryId = entry.id,
                        reviewedTextSnapshot = oldBody,
                        depth = ReviewDepth.STANDARD,
                        modelId = "gemini-3.5-flash-lite",
                        grammarBand = 6.0,
                        lexicalBand = 6.0,
                        corrections =
                            listOf(
                                GrammarCorrection(12, 14, "go", "went", "verb tense", "Use past tense."),
                            ),
                        vocabularyUpgrades = emptyList(),
                        naturalRewrite = "Yesterday I went to work.",
                        dailyFocus = "Past tense.",
                        createdAt = 2_000L,
                    ),
                )
            val latest =
                reviewRepo.saveReview(
                    Review(
                        entryId = entry.id,
                        reviewedTextSnapshot = currentBody,
                        depth = ReviewDepth.DEEPER,
                        modelId = "gemini-3-flash-preview",
                        grammarBand = 7.5,
                        lexicalBand = 7.0,
                        corrections =
                            listOf(
                                GrammarCorrection(
                                    null,
                                    null,
                                    "nonexistent phrase",
                                    "better phrase",
                                    "style",
                                    "Missing quote.",
                                ),
                            ),
                        vocabularyUpgrades = emptyList(),
                        naturalRewrite = currentBody,
                        dailyFocus = "Rhythm.",
                        createdAt = 3_000L,
                    ),
                )

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = null)
            runCurrent()

            assertFalse(vm.uiState.value.isLoading)
            assertEquals(
                latest.id,
                vm.uiState.value.selectedReview
                    ?.id,
            )
            assertFalse(vm.uiState.value.isEarlierDraft)
            assertEquals(
                AnchorResolution.ListOnlyFallback(DegradedAnchorCause.NOT_FOUND),
                vm.uiState.value.resolvedCorrections
                    .single()
                    .resolution,
            )
            assertEquals(1, degradedLogs.size)

            // Selecting a correction card must not re-run anchor resolution or duplicate DEGRADED logs
            vm.selectCorrection(0)
            runCurrent()
            assertEquals(0, vm.uiState.value.selectedCorrectionIndex)
            assertEquals(1, degradedLogs.size)

            // Switch to older snapshot whose text differs from current entry.body
            vm.selectReview(older.id)
            runCurrent()
            assertEquals(
                older.id,
                vm.uiState.value.selectedReview
                    ?.id,
            )
            assertTrue(vm.uiState.value.isEarlierDraft)
            assertNull(vm.uiState.value.selectedCorrectionIndex)
            assertEquals(
                AnchorResolution.Anchored(12, 14),
                vm.uiState.value.resolvedCorrections
                    .single()
                    .resolution,
            )
        }

    @Test
    fun requestedDepthOnInitializeSubmitsOnceAndIgnoresDuplicateInitialize() =
        runTest {
            val entry = journalRepo.createEntry("I practice English every day.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Success(samplePayload("gemini-3-flash-preview"))

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = ReviewDepth.DEEPER)
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = ReviewDepth.DEEPER)
            runCurrent()

            assertEquals(1, aiClient.callCount)
            assertEquals(ReviewDepth.DEEPER, aiClient.lastDepth)
            assertFalse(vm.uiState.value.isSubmitting)
            assertNotNull(vm.uiState.value.selectedReview)
            assertEquals(
                ReviewStatus.REVIEWED,
                vm.uiState.value.entry
                    ?.reviewStatus,
            )
        }

    @Test
    fun transientErrorQueuesReviewShowsMessageAndRetrySucceeds() =
        runTest {
            val entry = journalRepo.createEntry("Offline journal entry.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Failure(ReviewAiError.Offline)

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = ReviewDepth.STANDARD)
            runCurrent()

            assertEquals(
                ReviewStatus.PENDING_REVIEW,
                vm.uiState.value.entry
                    ?.reviewStatus,
            )
            assertEquals(1, scheduler.calls)
            assertNotNull(vm.uiState.value.statusMessage)
            assertNull(vm.uiState.value.errorMessage)

            aiClient.nextResult = ReviewAiResult.Success(samplePayload("gemini-3.5-flash-lite"))
            vm.retryPendingReview()
            runCurrent()

            assertEquals(
                ReviewStatus.REVIEWED,
                vm.uiState.value.entry
                    ?.reviewStatus,
            )
            assertNotNull(vm.uiState.value.selectedReview)
            assertNull(vm.uiState.value.errorMessage)
        }

    @Test
    fun backgroundReviewCompletionClearsStaleQueuedStatusMessage() =
        runTest {
            val entry = journalRepo.createEntry("Temporarily unavailable entry.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Failure(ReviewAiError.ServiceUnavailable)

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = ReviewDepth.STANDARD)
            runCurrent()

            assertEquals(
                ReviewStatus.PENDING_REVIEW,
                vm.uiState.value.entry
                    ?.reviewStatus,
            )
            assertTrue(
                vm.uiState.value.statusMessage
                    ?.startsWith("Queued") == true,
            )

            // Simulate PendingReviewWorker completing the review in the background
            reviewRepo.saveReview(
                Review(
                    entryId = entry.id,
                    reviewedTextSnapshot = entry.body,
                    depth = ReviewDepth.STANDARD,
                    modelId = "gemini-3.5-flash-lite",
                    grammarBand = 6.5,
                    lexicalBand = 6.5,
                    corrections = emptyList(),
                    vocabularyUpgrades = emptyList(),
                    naturalRewrite = "Rewritten entry.",
                    dailyFocus = "Check tenses.",
                    createdAt = 2_000L,
                ),
            )
            journalRepo.updateReviewStatus(
                entryId = entry.id,
                status = ReviewStatus.REVIEWED,
                pendingDepth = null,
                updatedAt = 2_000L,
            )
            runCurrent()

            assertEquals(
                ReviewStatus.REVIEWED,
                vm.uiState.value.entry
                    ?.reviewStatus,
            )
            assertNotNull(vm.uiState.value.selectedReview)
            assertNull(
                "Stale queued banner must clear once background worker delivers the review",
                vm.uiState.value.statusMessage,
            )
        }

    @Test
    fun nonTransientErrorMarksFailedAndShowsErrorMessage() =
        runTest {
            val entry = journalRepo.createEntry("Journal entry with invalid key.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Failure(ReviewAiError.InvalidApiKey)

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = ReviewDepth.STANDARD)
            runCurrent()

            assertEquals(
                ReviewStatus.REVIEW_FAILED,
                vm.uiState.value.entry
                    ?.reviewStatus,
            )
            assertEquals(ReviewAiError.InvalidApiKey.userMessage, vm.uiState.value.errorMessage)
            assertEquals(0, scheduler.calls)
        }

    @Test
    fun saveVocabularyUpgradeUpdatesSavedSetAndHandlesFailure() =
        runTest {
            val upgrade =
                VocabularyUpgrade(
                    expression = "Quiet Reflection",
                    explanation = "Natural phrase for calm thinking.",
                    exampleSentence = "I need a moment of quiet reflection.",
                )
            val entry = journalRepo.createEntry("I sat quietly and thought.", 1_000L)!!
            val review =
                reviewRepo.saveReview(
                    Review(
                        entryId = entry.id,
                        reviewedTextSnapshot = entry.body,
                        depth = ReviewDepth.STANDARD,
                        modelId = "gemini-3.5-flash-lite",
                        grammarBand = 7.0,
                        lexicalBand = 6.5,
                        corrections = emptyList(),
                        vocabularyUpgrades = listOf(upgrade),
                        naturalRewrite = "I took a moment of quiet reflection.",
                        dailyFocus = "Use collocations.",
                        createdAt = 2_000L,
                    ),
                )

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = review.id, requestedDepth = null)
            runCurrent()

            vocabSaver.nextResult = VocabularySaveResult.Saved(1L)
            vm.saveVocabularyUpgrade(upgrade)
            runCurrent()

            assertTrue(
                vm.uiState.value.savedUpgradeExpressions
                    .contains("quiet reflection"),
            )
            assertEquals(entry.id, vocabSaver.lastSourceEntryId)
            assertEquals(review.id, vocabSaver.lastSourceReviewId)

            val badUpgrade = VocabularyUpgrade("   ", "Blank.", "Blank.")
            vocabSaver.nextResult = VocabularySaveResult.Failed("Expression cannot be blank.")
            vm.saveVocabularyUpgrade(badUpgrade)
            runCurrent()

            assertEquals("Expression cannot be blank.", vm.uiState.value.errorMessage)
        }

    @Test
    fun prePopulatesSavedUpgradeExpressionsFromVocabularyRepository() =
        runTest {
            val entry = journalRepo.createEntry("I took a calm moment.", 1_000L)!!
            vocabRepo.saveUpgrade(
                upgrade = VocabularyUpgrade("Calm   Moment", "Peaceful pause.", "I enjoyed a calm moment."),
                sourceEntryId = entry.id,
                sourceReviewId = null,
                createdAt = 1_500L,
            )

            val vm = createViewModel()
            vm.initialize(entryId = entry.id, initialReviewId = null, requestedDepth = null)
            runCurrent()

            assertTrue(
                vm.uiState.value.savedUpgradeExpressions
                    .contains("calm moment"),
            )
        }

    private fun samplePayload(modelId: String): ReviewAiPayload =
        ReviewAiPayload(
            modelId = modelId,
            grammarBand = 7.0,
            lexicalBand = 6.5,
            corrections = emptyList(),
            vocabularyUpgrades = emptyList(),
            naturalRewrite = "A polished diary entry.",
            dailyFocus = "Keep tense consistent.",
        )

    private class RecordingScheduler : PendingReviewScheduler {
        var calls = 0

        override fun schedulePendingReview(entryId: Long) {
            calls++
        }
    }

    private class FakeVocabularyUpgradeSaver : VocabularyUpgradeSaver {
        var nextResult: VocabularySaveResult = VocabularySaveResult.Saved(1L)
        var lastSourceEntryId: Long? = null
        var lastSourceReviewId: Long? = null

        override suspend fun saveUpgrade(
            upgrade: VocabularyUpgrade,
            sourceEntryId: Long,
            sourceReviewId: Long,
        ): VocabularySaveResult {
            lastSourceEntryId = sourceEntryId
            lastSourceReviewId = sourceReviewId
            return nextResult
        }
    }

    private class FakeReviewAiClient : ReviewAiClient {
        var nextResult: ReviewAiResult = ReviewAiResult.Failure(ReviewAiError.UnknownError())
        var callCount = 0
        var lastDepth: ReviewDepth? = null

        override suspend fun reviewEntry(
            textSnapshot: String,
            depth: ReviewDepth,
        ): ReviewAiResult {
            callCount++
            lastDepth = depth
            return nextResult
        }

        override suspend fun testConnection(
            apiKey: String,
            modelId: String,
        ): ConnectionTestResult = ConnectionTestResult.Success(modelId, 50L)
    }

    private class FakeReviewRepository : ReviewRepository {
        private var nextId = 1L
        private val reviews = MutableStateFlow<List<Review>>(emptyList())

        override fun observeAllReviews(): Flow<List<Review>> =
            reviews.map { list ->
                list.sortedWith(compareByDescending<Review> { it.createdAt }.thenByDescending { it.id })
            }

        override fun observeReviewsForEntry(entryId: Long): Flow<List<Review>> =
            reviews.map { list -> list.filter { it.entryId == entryId }.sortedByDescending { it.createdAt } }

        override suspend fun getReviewsForEntry(entryId: Long): List<Review> =
            reviews.value.filter { it.entryId == entryId }.sortedByDescending { it.createdAt }

        override suspend fun getReview(reviewId: Long): Review? = reviews.value.firstOrNull { it.id == reviewId }

        override suspend fun getLatestReviewForEntry(entryId: Long): Review? = getReviewsForEntry(entryId).firstOrNull()

        override suspend fun saveReview(review: Review): Review {
            val saved = review.copy(id = nextId++)
            reviews.value = listOf(saved) + reviews.value
            return saved
        }
    }

    private class FakeJournalRepository : JournalRepository {
        private var nextId = 1L
        private val entries = MutableStateFlow<List<DiaryEntry>>(emptyList())

        override fun observeEntries(): Flow<List<DiaryEntry>> = entries

        override fun observeEntry(entryId: Long): Flow<DiaryEntry?> =
            entries.map { list -> list.firstOrNull { it.id == entryId } }

        override suspend fun getEntry(entryId: Long): DiaryEntry? = entries.value.firstOrNull { it.id == entryId }

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            entries.value.filter { it.reviewStatus == status }

        override suspend fun getTodayLatestDraft(
            nowMillis: Long,
            zoneId: ZoneId,
        ): DiaryEntry? = null

        override suspend fun saveDraft(
            entryId: Long?,
            body: String,
            nowMillis: Long,
        ): DiaryEntry? {
            if (entryId == null && WordCounter.isBlankDraft(body)) return null
            val existing = entryId?.let { id -> entries.value.firstOrNull { it.id == id } }
            return if (existing == null) {
                val created =
                    DiaryEntry(
                        id = nextId++,
                        body = body,
                        wordCount = WordCounter.count(body),
                        reviewStatus = ReviewStatus.DRAFT,
                        createdAt = nowMillis,
                        updatedAt = nowMillis,
                    )
                entries.value = entries.value + created
                created
            } else {
                val updated =
                    existing.copy(
                        body = body,
                        wordCount = WordCounter.count(body),
                        updatedAt = nowMillis,
                    )
                entries.value = entries.value.map { if (it.id == updated.id) updated else it }
                updated
            }
        }

        override suspend fun createEntry(
            body: String,
            nowMillis: Long,
        ): DiaryEntry? = saveDraft(null, body, nowMillis)

        override suspend fun updateReviewStatus(
            entryId: Long,
            status: ReviewStatus,
            pendingDepth: ReviewDepth?,
            updatedAt: Long,
        ) {
            entries.value =
                entries.value.map {
                    if (it.id ==
                        entryId
                    ) {
                        it.copy(reviewStatus = status, pendingReviewDepth = pendingDepth, updatedAt = updatedAt)
                    } else {
                        it
                    }
                }
        }

        override suspend fun deleteEntry(entryId: Long) {
            entries.value = entries.value.filterNot { it.id == entryId }
        }
    }

    private class FakeVocabularyRepository : VocabularyRepository {
        private var nextId = 1L
        private val items = MutableStateFlow<List<VocabularyItem>>(emptyList())

        override fun observeItems(stage: MasteryStage?): Flow<List<VocabularyItem>> =
            items.map { list -> if (stage == null) list else list.filter { it.stage == stage } }

        override suspend fun getAllItems(): List<VocabularyItem> = items.value

        override suspend fun getItem(id: Long): VocabularyItem? = items.value.firstOrNull { it.id == id }

        override suspend fun getItemByNormalizedExpression(expression: String): VocabularyItem? {
            val normalized = ExpressionNormalizer.normalize(expression)
            return items.value.firstOrNull { it.normalizedExpression == normalized }
        }

        override suspend fun saveUpgrade(
            upgrade: VocabularyUpgrade,
            sourceEntryId: Long?,
            sourceReviewId: Long?,
            createdAt: Long,
        ): VocabularySaveResult {
            val normalized = ExpressionNormalizer.normalize(upgrade.expression)
            if (normalized.isEmpty()) return VocabularySaveResult.Failed("Expression cannot be blank.")
            val existing = items.value.firstOrNull { it.normalizedExpression == normalized }
            if (existing != null) return VocabularySaveResult.AlreadySaved(existing.id)
            val created =
                VocabularyItem(
                    id = nextId++,
                    expression = ExpressionNormalizer.display(upgrade.expression),
                    normalizedExpression = normalized,
                    explanation = upgrade.explanation,
                    exampleSentence = upgrade.exampleSentence,
                    sourceEntryId = sourceEntryId,
                    sourceReviewId = sourceReviewId,
                    stage = MasteryStage.NEW,
                    practiceCount = 0,
                    lastPracticedAt = null,
                    createdAt = createdAt,
                )
            items.value = listOf(created) + items.value
            return VocabularySaveResult.Saved(created.id)
        }

        override suspend fun updateStage(
            id: Long,
            stage: MasteryStage,
        ) {
            items.value = items.value.map { if (it.id == id) it.copy(stage = stage) else it }
        }

        override suspend fun deleteItem(id: Long) {
            items.value = items.value.filterNot { it.id == id }
        }

        override suspend fun recordUsageIfFirstForEntry(
            vocabItemId: Long,
            entryId: Long,
            detectedAt: Long,
        ): Boolean = false
    }
}
