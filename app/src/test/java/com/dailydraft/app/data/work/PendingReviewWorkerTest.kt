package com.dailydraft.app.data.work

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.repository.RoomJournalRepository
import com.dailydraft.app.data.repository.RoomReviewRepository
import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiPayload
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.PendingReviewScheduler
import com.dailydraft.app.domain.review.ReviewAiClient
import com.dailydraft.app.domain.review.ReviewCoordinator
import com.dailydraft.app.domain.review.ReviewSubmittedHook
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class PendingReviewWorkerTest {
    private lateinit var context: Context
    private lateinit var database: DailyDraftDatabase
    private lateinit var journalRepository: RoomJournalRepository
    private lateinit var reviewRepository: RoomReviewRepository
    private lateinit var aiClient: MapReviewAiClient
    private lateinit var scheduler: RecordingScheduler
    private lateinit var coordinator: ReviewCoordinator
    private val fixedClock = Clock.fixed(Instant.parse("2026-12-27T11:00:00Z"), ZoneId.of("UTC"))

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        journalRepository = RoomJournalRepository(database.diaryEntryDao())
        reviewRepository = RoomReviewRepository(database.reviewDao())
        aiClient = MapReviewAiClient()
        scheduler = RecordingScheduler()
        coordinator =
            ReviewCoordinator(
                journalRepository = journalRepository,
                reviewRepository = reviewRepository,
                reviewAiClient = aiClient,
                pendingReviewScheduler = scheduler,
                reviewSubmittedHook = ReviewSubmittedHook { _, _, _ -> },
                transactionRunner =
                    object : TransactionRunner {
                        override suspend fun <T> runInTransaction(block: suspend () -> T): T =
                            database.withTransaction(block)
                    },
                degradedEventLogger = DegradedEventLogger { _, _ -> },
                clock = fixedClock,
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    private fun buildWorker(): PendingReviewWorker {
        val factory =
            object : WorkerFactory() {
                override fun createWorker(
                    appContext: Context,
                    workerClassName: String,
                    workerParameters: WorkerParameters,
                ): ListenableWorker =
                    PendingReviewWorker(
                        appContext = appContext,
                        workerParams = workerParameters,
                        journalRepository = journalRepository,
                        reviewCoordinator = coordinator,
                    )
            }
        return TestListenableWorkerBuilder<PendingReviewWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }

    @Test
    fun processesAllPendingEntriesAndReturnsSuccess() =
        runTest {
            val first = journalRepository.createEntry("First queued entry.", 1_000L)!!
            val second = journalRepository.createEntry("Second queued entry.", 2_000L)!!
            journalRepository.updateReviewStatus(first.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.STANDARD, 1_500L)
            journalRepository.updateReviewStatus(second.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.DEEPER, 2_500L)

            aiClient.responsesByText["First queued entry."] =
                ReviewAiResult.Success(samplePayload("gemini-3.5-flash-lite"))
            aiClient.responsesByText["Second queued entry."] =
                ReviewAiResult.Success(samplePayload("gemini-3-flash-preview"))

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            assertEquals(ReviewStatus.REVIEWED, journalRepository.getEntry(first.id)?.reviewStatus)
            assertNull(journalRepository.getEntry(first.id)?.pendingReviewDepth)
            assertEquals(1, reviewRepository.getReviewsForEntry(first.id).size)
            assertEquals(ReviewStatus.REVIEWED, journalRepository.getEntry(second.id)?.reviewStatus)
            assertEquals(ReviewDepth.DEEPER, reviewRepository.getLatestReviewForEntry(second.id)?.depth)
            assertEquals(0, scheduler.calls)
        }

    @Test
    fun transientFailureReturnsRetryAndPreservesPendingStatusAndBody() =
        runTest {
            val body = "Entry experiencing network timeout on sync."
            val entry = journalRepository.createEntry(body, 1_000L)!!
            journalRepository.updateReviewStatus(entry.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.STANDARD, 1_500L)

            aiClient.responsesByText[body] = ReviewAiResult.Failure(ReviewAiError.NetworkTimeout)

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            val reloaded = journalRepository.getEntry(entry.id)!!
            assertEquals(ReviewStatus.PENDING_REVIEW, reloaded.reviewStatus)
            assertEquals(ReviewDepth.STANDARD, reloaded.pendingReviewDepth)
            assertEquals(body, reloaded.body)
            assertEquals(0, scheduler.calls)
        }

    @Test
    fun nonTransientFailureMarksReviewFailedAndReturnsSuccessWithoutSpinning() =
        runTest {
            val body = "Entry failing due to invalid API key."
            val entry = journalRepository.createEntry(body, 1_000L)!!
            journalRepository.updateReviewStatus(entry.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.DEEPER, 1_500L)

            aiClient.responsesByText[body] = ReviewAiResult.Failure(ReviewAiError.InvalidApiKey)

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.success(), result)
            val reloaded = journalRepository.getEntry(entry.id)!!
            assertEquals(ReviewStatus.REVIEW_FAILED, reloaded.reviewStatus)
            assertEquals(ReviewDepth.DEEPER, reloaded.pendingReviewDepth)
            assertEquals(body, reloaded.body)
            assertTrue(reviewRepository.getReviewsForEntry(entry.id).isEmpty())
        }

    @Test
    fun mixedBatchSavesSucceededMarksPermanentFailureAndRetriesTransient() =
        runTest {
            val okEntry = journalRepository.createEntry("Will succeed.", 1_000L)!!
            val badKeyEntry = journalRepository.createEntry("Will fail permanently.", 2_000L)!!
            val timeoutEntry = journalRepository.createEntry("Will time out.", 3_000L)!!

            journalRepository.updateReviewStatus(okEntry.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.STANDARD, 1_100L)
            journalRepository.updateReviewStatus(
                badKeyEntry.id,
                ReviewStatus.PENDING_REVIEW,
                ReviewDepth.STANDARD,
                2_100L,
            )
            journalRepository.updateReviewStatus(
                timeoutEntry.id,
                ReviewStatus.PENDING_REVIEW,
                ReviewDepth.DEEPER,
                3_100L,
            )

            aiClient.responsesByText["Will succeed."] = ReviewAiResult.Success(samplePayload("gemini-3.5-flash-lite"))
            aiClient.responsesByText["Will fail permanently."] = ReviewAiResult.Failure(ReviewAiError.InvalidApiKey)
            aiClient.responsesByText["Will time out."] = ReviewAiResult.Failure(ReviewAiError.ServiceUnavailable)

            val result = buildWorker().doWork()

            assertEquals(ListenableWorker.Result.retry(), result)
            assertEquals(ReviewStatus.REVIEWED, journalRepository.getEntry(okEntry.id)?.reviewStatus)
            assertEquals(ReviewStatus.REVIEW_FAILED, journalRepository.getEntry(badKeyEntry.id)?.reviewStatus)
            assertEquals(ReviewStatus.PENDING_REVIEW, journalRepository.getEntry(timeoutEntry.id)?.reviewStatus)
            assertEquals("Will time out.", journalRepository.getEntry(timeoutEntry.id)?.body)
            assertEquals(0, scheduler.calls)
        }

    @Test
    fun schedulerEnqueuesUniqueWorkWithConnectedNetworkConstraint() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)
        val realScheduler = WorkManagerPendingReviewScheduler(context)

        realScheduler.schedulePendingReview(entryId = 42L)

        val workInfos = workManager.getWorkInfosForUniqueWork(PendingReviewWorker.UNIQUE_WORK_NAME).get()
        assertEquals(1, workInfos.size)
        val info = workInfos.single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)

        realScheduler.schedulePendingReview(entryId = 99L)
        val afterSecondEnqueue = workManager.getWorkInfosForUniqueWork(PendingReviewWorker.UNIQUE_WORK_NAME).get()
        assertEquals(1, afterSecondEnqueue.size)
        assertEquals(info.id, afterSecondEnqueue.single().id)
    }

    @Test
    fun submitReviewRollsBackSavedReviewWhenStatusUpdateFails() =
        runTest {
            val entry = journalRepository.createEntry("Entry for rollback verification.", 1_000L)!!
            aiClient.responsesByText[entry.body] = ReviewAiResult.Success(samplePayload("gemini-3.5-flash-lite"))

            val failingStatusJournalRepo =
                object : JournalRepository {
                    override fun observeEntries() = journalRepository.observeEntries()

                    override fun observeEntry(entryId: Long) = journalRepository.observeEntry(entryId)

                    override suspend fun getEntry(entryId: Long): DiaryEntry? = journalRepository.getEntry(entryId)

                    override suspend fun getEntriesByStatus(status: ReviewStatus) =
                        journalRepository.getEntriesByStatus(status)

                    override suspend fun getTodayLatestDraft(
                        nowMillis: Long,
                        zoneId: ZoneId,
                    ) = journalRepository.getTodayLatestDraft(nowMillis, zoneId)

                    override suspend fun saveDraft(
                        entryId: Long?,
                        body: String,
                        nowMillis: Long,
                    ) = journalRepository.saveDraft(entryId, body, nowMillis)

                    override suspend fun createEntry(
                        body: String,
                        nowMillis: Long,
                    ) = journalRepository.createEntry(body, nowMillis)

                    override suspend fun updateReviewStatus(
                        entryId: Long,
                        status: ReviewStatus,
                        pendingDepth: ReviewDepth?,
                        updatedAt: Long,
                    ): Unit = throw IllegalStateException("Simulated failure updating entry status")

                    override suspend fun deleteEntry(entryId: Long) = journalRepository.deleteEntry(entryId)
                }

            val rollbackCoordinator =
                ReviewCoordinator(
                    journalRepository = failingStatusJournalRepo,
                    reviewRepository = reviewRepository,
                    reviewAiClient = aiClient,
                    pendingReviewScheduler = scheduler,
                    reviewSubmittedHook = ReviewSubmittedHook { _, _, _ -> },
                    transactionRunner =
                        object : TransactionRunner {
                            override suspend fun <T> runInTransaction(block: suspend () -> T): T =
                                database.withTransaction(block)
                        },
                    degradedEventLogger = DegradedEventLogger { _, _ -> },
                    clock = fixedClock,
                )

            var caught: IllegalStateException? = null
            try {
                rollbackCoordinator.submitReview(entry.id, ReviewDepth.STANDARD)
            } catch (e: IllegalStateException) {
                caught = e
            }

            assertEquals("Simulated failure updating entry status", caught?.message)
            assertTrue(
                "Saved review must be rolled back when status update fails",
                reviewRepository.getReviewsForEntry(entry.id).isEmpty(),
            )
            assertEquals(ReviewStatus.DRAFT, journalRepository.getEntry(entry.id)?.reviewStatus)
        }

    private fun samplePayload(modelId: String): ReviewAiPayload =
        ReviewAiPayload(
            modelId = modelId,
            grammarBand = 7.0,
            lexicalBand = 6.5,
            corrections = emptyList(),
            vocabularyUpgrades = emptyList(),
            naturalRewrite = "Rewritten text.",
            dailyFocus = "Vary sentence structure.",
        )

    private class RecordingScheduler : PendingReviewScheduler {
        var calls = 0

        override fun schedulePendingReview(entryId: Long) {
            calls++
        }
    }

    private class MapReviewAiClient : ReviewAiClient {
        val responsesByText = mutableMapOf<String, ReviewAiResult>()

        override suspend fun reviewEntry(
            textSnapshot: String,
            depth: ReviewDepth,
        ): ReviewAiResult = responsesByText[textSnapshot] ?: ReviewAiResult.Failure(ReviewAiError.UnknownError())

        override suspend fun testConnection(
            apiKey: String,
            modelId: String,
        ): ConnectionTestResult = ConnectionTestResult.Success(modelId, 50L)
    }
}
