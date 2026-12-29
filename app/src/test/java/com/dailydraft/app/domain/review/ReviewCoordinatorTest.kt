package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiPayload
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.text.WordCounter
import kotlinx.coroutines.CancellationException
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

class ReviewCoordinatorTest {
    private val fixedInstant = Instant.parse("2026-12-27T10:00:00Z")
    private val fixedClock = Clock.fixed(fixedInstant, ZoneId.of("UTC"))

    private lateinit var journalRepo: FakeJournalRepository
    private lateinit var reviewRepo: FakeReviewRepository
    private lateinit var aiClient: FakeReviewAiClient
    private lateinit var scheduler: RecordingPendingReviewScheduler
    private lateinit var hook: RecordingReviewSubmittedHook
    private lateinit var degradedLogs: MutableList<String>
    private lateinit var coordinator: ReviewCoordinator

    @Before
    fun setUp() {
        journalRepo = FakeJournalRepository()
        reviewRepo = FakeReviewRepository()
        aiClient = FakeReviewAiClient()
        scheduler = RecordingPendingReviewScheduler()
        hook = RecordingReviewSubmittedHook()
        degradedLogs = mutableListOf()
        coordinator =
            ReviewCoordinator(
                journalRepository = journalRepo,
                reviewRepository = reviewRepo,
                reviewAiClient = aiClient,
                pendingReviewScheduler = scheduler,
                reviewSubmittedHook = hook,
                transactionRunner = TransactionRunner.Direct,
                degradedEventLogger = DegradedEventLogger { _, message -> degradedLogs.add(message) },
                clock = fixedClock,
            )
    }

    @Test
    fun successfulSubmissionPersistsSnapshotMarksReviewedAndInvokesHook() =
        runTest {
            val body = "Today I walk through the city center and enjoyed coffee."
            val entry = journalRepo.createEntry(body, nowMillis = 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Success(samplePayload(modelId = "gemini-3.5-flash-lite"))

            val result = coordinator.submitReview(entry.id, ReviewDepth.STANDARD)

            assertTrue(result is ReviewSubmissionResult.Success)
            val savedReview = (result as ReviewSubmissionResult.Success).review
            assertEquals(entry.id, savedReview.entryId)
            assertEquals(body, savedReview.reviewedTextSnapshot)
            assertEquals(ReviewDepth.STANDARD, savedReview.depth)
            assertEquals("gemini-3.5-flash-lite", savedReview.modelId)
            assertEquals(fixedInstant.toEpochMilli(), savedReview.createdAt)

            val updatedEntry = journalRepo.getEntry(entry.id)!!
            assertEquals(ReviewStatus.REVIEWED, updatedEntry.reviewStatus)
            assertNull(updatedEntry.pendingReviewDepth)
            assertEquals(body, updatedEntry.body)

            assertEquals(
                listOf(HookCall(entry.id, savedReview.id, body)),
                hook.calls,
            )
            assertTrue(scheduler.scheduledEntryIds.isEmpty())
        }

    @Test
    fun multipleReviewsAccumulateWithoutOverwritingPriorSnapshots() =
        runTest {
            val firstBody = "First draft of my day."
            val entry = journalRepo.createEntry(firstBody, 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Success(samplePayload(modelId = "gemini-3.5-flash-lite"))

            val firstResult = coordinator.submitReview(entry.id, ReviewDepth.STANDARD) as ReviewSubmissionResult.Success

            val secondBody = "First draft of my day, expanded with richer reflection."
            journalRepo.saveDraft(entry.id, secondBody, 2_000L)
            aiClient.nextResult = ReviewAiResult.Success(samplePayload(modelId = "gemini-3-flash-preview"))

            val secondResult = coordinator.submitReview(entry.id, ReviewDepth.DEEPER) as ReviewSubmissionResult.Success

            val allReviews = reviewRepo.getReviewsForEntry(entry.id)
            assertEquals(2, allReviews.size)
            assertEquals(firstBody, reviewRepo.getReview(firstResult.review.id)?.reviewedTextSnapshot)
            assertEquals(secondBody, reviewRepo.getReview(secondResult.review.id)?.reviewedTextSnapshot)
            assertEquals(ReviewDepth.STANDARD, reviewRepo.getReview(firstResult.review.id)?.depth)
            assertEquals(ReviewDepth.DEEPER, reviewRepo.getReview(secondResult.review.id)?.depth)
            assertEquals(2, hook.calls.size)
        }

    @Test
    fun transientErrorsMarkPendingReviewPreserveBodyAndScheduleWorker() =
        runTest {
            val body = "A thoughtful entry written on the subway without signal."
            val entry = journalRepo.createEntry(body, 1_000L)!!
            val transientErrors =
                listOf(
                    ReviewAiError.Offline,
                    ReviewAiError.NetworkTimeout,
                    ReviewAiError.ServiceUnavailable,
                    ReviewAiError.QuotaExceeded,
                )

            transientErrors.forEachIndexed { index, error ->
                aiClient.nextResult = ReviewAiResult.Failure(error)
                val result = coordinator.submitReview(entry.id, ReviewDepth.DEEPER)

                assertTrue("Expected Queued for $error", result is ReviewSubmissionResult.Queued)
                assertEquals(error, (result as ReviewSubmissionResult.Queued).error)
                val updated = journalRepo.getEntry(entry.id)!!
                assertEquals(ReviewStatus.PENDING_REVIEW, updated.reviewStatus)
                assertEquals(ReviewDepth.DEEPER, updated.pendingReviewDepth)
                assertEquals(body, updated.body)
                assertEquals(index + 1, scheduler.scheduledEntryIds.size)
            }
            assertTrue(reviewRepo.getReviewsForEntry(entry.id).isEmpty())
            assertTrue(hook.calls.isEmpty())
        }

    @Test
    fun transientErrorWithoutReschedulingKeepsPendingWithoutCallingScheduler() =
        runTest {
            val entry = journalRepo.createEntry("Queued worker test entry.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Failure(ReviewAiError.NetworkTimeout)

            val result =
                coordinator.submitReview(
                    entryId = entry.id,
                    depth = ReviewDepth.STANDARD,
                    scheduleOnTransientFailure = false,
                )

            assertTrue(result is ReviewSubmissionResult.Queued)
            assertEquals(ReviewStatus.PENDING_REVIEW, journalRepo.getEntry(entry.id)?.reviewStatus)
            assertTrue(scheduler.scheduledEntryIds.isEmpty())
        }

    @Test
    fun nonTransientErrorMarksReviewFailedWithoutSchedulingAndPreservesBody() =
        runTest {
            val body = "Important reflection that must never be lost."
            val entry = journalRepo.createEntry(body, 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Failure(ReviewAiError.InvalidApiKey)

            val result = coordinator.submitReview(entry.id, ReviewDepth.STANDARD)

            assertTrue(result is ReviewSubmissionResult.Failed)
            assertEquals(ReviewAiError.InvalidApiKey, (result as ReviewSubmissionResult.Failed).error)
            val updated = journalRepo.getEntry(entry.id)!!
            assertEquals(ReviewStatus.REVIEW_FAILED, updated.reviewStatus)
            assertEquals(ReviewDepth.STANDARD, updated.pendingReviewDepth)
            assertEquals(body, updated.body)
            assertTrue(scheduler.scheduledEntryIds.isEmpty())
            assertTrue(hook.calls.isEmpty())
        }

    @Test
    fun retryPendingReviewUsesStoredDepthAndClearsPendingOnSuccess() =
        runTest {
            val entry = journalRepo.createEntry("Retried entry body.", 1_000L)!!
            journalRepo.updateReviewStatus(entry.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.DEEPER, 1_500L)
            aiClient.nextResult = ReviewAiResult.Success(samplePayload(modelId = "gemini-3-flash-preview"))

            val result = coordinator.retryPendingReview(entry.id)

            assertTrue(result is ReviewSubmissionResult.Success)
            assertEquals(ReviewDepth.DEEPER, aiClient.lastDepth)
            val updated = journalRepo.getEntry(entry.id)!!
            assertEquals(ReviewStatus.REVIEWED, updated.reviewStatus)
            assertNull(updated.pendingReviewDepth)
        }

    @Test
    fun blankAndMissingEntriesAreRejectedWithoutCallingClientOrScheduler() =
        runTest {
            val missingResult = coordinator.submitReview(entryId = 404L, depth = ReviewDepth.STANDARD)
            assertTrue(missingResult is ReviewSubmissionResult.Rejected)

            val blankEntry = journalRepo.insertRawBlankEntry("   \n\t ")
            val blankResult = coordinator.submitReview(blankEntry.id, ReviewDepth.STANDARD)
            assertTrue(blankResult is ReviewSubmissionResult.Rejected)
            assertEquals(0, aiClient.callCount)
            assertTrue(scheduler.scheduledEntryIds.isEmpty())
        }

    @Test
    fun hookFailureAfterCommitStillReturnsSuccessAndPreservesReview() =
        runTest {
            val entry = journalRepo.createEntry("Entry whose hook throws.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Success(samplePayload(modelId = "gemini-3.5-flash-lite"))
            hook.throwOnCall = RuntimeException("Simulated vocabulary hook failure")

            val result = coordinator.submitReview(entry.id, ReviewDepth.STANDARD)

            assertTrue(result is ReviewSubmissionResult.Success)
            assertEquals(ReviewStatus.REVIEWED, journalRepo.getEntry(entry.id)?.reviewStatus)
            assertEquals(1, reviewRepo.getReviewsForEntry(entry.id).size)
            assertEquals(1, degradedLogs.size)
            assertTrue(degradedLogs.single().contains("status=\"DEGRADED\""))
            assertTrue(degradedLogs.single().contains("component=\"ReviewCoordinator\""))
            assertTrue(degradedLogs.single().contains("cause=\"REVIEW_SUBMITTED_HOOK_FAILED\""))
        }

    @Test
    fun hookCancellationExceptionIsRethrown() =
        runTest {
            val entry = journalRepo.createEntry("Entry whose hook cancels.", 1_000L)!!
            aiClient.nextResult = ReviewAiResult.Success(samplePayload(modelId = "gemini-3.5-flash-lite"))
            hook.throwOnCall = CancellationException("Coroutine cancelled")

            var rethrown = false
            try {
                coordinator.submitReview(entry.id, ReviewDepth.STANDARD)
            } catch (_: CancellationException) {
                rethrown = true
            }

            assertTrue(rethrown)
        }

    private fun samplePayload(modelId: String): ReviewAiPayload =
        ReviewAiPayload(
            modelId = modelId,
            grammarBand = 6.5,
            lexicalBand = 7.0,
            corrections =
                listOf(
                    GrammarCorrection(
                        startOffset = 8,
                        endOffset = 12,
                        originalExcerpt = "walk",
                        correctedText = "walked",
                        category = "verb tense",
                        explanation = "Use past simple.",
                    ),
                ),
            vocabularyUpgrades =
                listOf(
                    VocabularyUpgrade(
                        expression = "strolled through",
                        explanation = "More vivid verb for a relaxed walk.",
                        exampleSentence = "I strolled through the city center.",
                    ),
                ),
            naturalRewrite = "Today I strolled through the city center and enjoyed a cup of coffee.",
            dailyFocus = "Keep past-tense narration consistent.",
        )

    private data class HookCall(
        val entryId: Long,
        val reviewId: Long,
        val reviewedTextSnapshot: String,
    )

    private class RecordingReviewSubmittedHook : ReviewSubmittedHook {
        val calls = mutableListOf<HookCall>()
        var throwOnCall: Throwable? = null

        override suspend fun onReviewSubmitted(
            entryId: Long,
            reviewId: Long,
            reviewedTextSnapshot: String,
        ) {
            calls.add(HookCall(entryId, reviewId, reviewedTextSnapshot))
            throwOnCall?.let { throw it }
        }
    }

    private class RecordingPendingReviewScheduler : PendingReviewScheduler {
        val scheduledEntryIds = mutableListOf<Long>()

        override fun schedulePendingReview(entryId: Long) {
            scheduledEntryIds.add(entryId)
        }
    }

    private class FakeReviewAiClient : ReviewAiClient {
        var nextResult: ReviewAiResult = ReviewAiResult.Failure(ReviewAiError.UnknownError())
        var callCount: Int = 0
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
        ): ConnectionTestResult = ConnectionTestResult.Success(modelId, 100L)
    }

    private class FakeReviewRepository : ReviewRepository {
        private var nextId = 1L
        private val reviews = MutableStateFlow<List<Review>>(emptyList())

        override fun observeAllReviews(): Flow<List<Review>> =
            reviews.map { list ->
                list.sortedWith(compareByDescending<Review> { it.createdAt }.thenByDescending { it.id })
            }

        override fun observeReviewsForEntry(entryId: Long): Flow<List<Review>> =
            reviews.map { list -> list.filter { it.entryId == entryId }.sortedByDescending { it.id } }

        override suspend fun getReviewsForEntry(entryId: Long): List<Review> =
            reviews.value.filter { it.entryId == entryId }.sortedByDescending { it.id }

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

        fun insertRawBlankEntry(body: String): DiaryEntry {
            val created =
                DiaryEntry(
                    id = nextId++,
                    body = body,
                    wordCount = 0,
                    reviewStatus = ReviewStatus.DRAFT,
                    createdAt = 1_000L,
                    updatedAt = 1_000L,
                )
            entries.value = entries.value + created
            return created
        }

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
}
