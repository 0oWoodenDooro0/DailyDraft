package com.dailydraft.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.data.local.entity.ReviewEntity
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RoomJournalRepositoryTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var repository: RoomJournalRepository
    private val taipeiZone: ZoneId = ZoneId.of("Asia/Taipei")

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repository = RoomJournalRepository(database.diaryEntryDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun blankOrWhitespaceNewDraftIsNotPersisted() =
        runTest {
            assertNull(repository.saveDraft(entryId = null, body = "", nowMillis = 1_000L))
            assertNull(repository.saveDraft(entryId = null, body = "   \n\t  ", nowMillis = 2_000L))
            assertNull(repository.createEntry(body = "  ", nowMillis = 3_000L))
            assertTrue(repository.observeEntries().first().isEmpty())
        }

    @Test
    fun createsUpdatesAndListsEntriesChronologicallyNewestFirst() =
        runTest {
            val first = repository.saveDraft(null, "Morning walk in Taipei.", 10_000L)
            assertNotNull(first)
            assertEquals(4, first!!.wordCount)
            assertEquals(ReviewStatus.DRAFT, first.reviewStatus)

            val second = repository.saveDraft(null, "Evening reflection on my study habits.", 20_000L)
            assertNotNull(second)
            assertEquals(6, second!!.wordCount)

            val updatedFirst = repository.saveDraft(first.id, "Morning walk in Taipei with warm coffee.", 30_000L)
            assertNotNull(updatedFirst)
            assertEquals(first.id, updatedFirst!!.id)
            assertEquals(7, updatedFirst.wordCount)
            assertEquals(30_000L, updatedFirst.updatedAt)

            val entries = repository.observeEntries().first()
            assertEquals(listOf(second.id, first.id), entries.map { it.id })
            assertEquals("Morning walk in Taipei with warm coffee.", entries.last().body)
        }

    @Test
    fun getTodayLatestDraftRespectsCalendarBoundariesAndDraftStatus() =
        runTest {
            val yesterdayEnd =
                LocalDate
                    .of(2026, 12, 26)
                    .atTime(23, 59, 59)
                    .atZone(taipeiZone)
                    .toInstant()
                    .toEpochMilli()
            val todayMorning =
                LocalDate
                    .of(2026, 12, 27)
                    .atTime(8, 0)
                    .atZone(taipeiZone)
                    .toInstant()
                    .toEpochMilli()
            val todayNoon =
                LocalDate
                    .of(2026, 12, 27)
                    .atTime(12, 0)
                    .atZone(taipeiZone)
                    .toInstant()
                    .toEpochMilli()
            val todayEvening =
                LocalDate
                    .of(2026, 12, 27)
                    .atTime(20, 0)
                    .atZone(taipeiZone)
                    .toInstant()
                    .toEpochMilli()

            repository.createEntry("Yesterday draft.", yesterdayEnd)
            assertNull(repository.getTodayLatestDraft(todayMorning, taipeiZone))

            val earlierToday = repository.createEntry("First draft today.", todayMorning)!!
            val laterToday = repository.createEntry("Second draft today.", todayNoon)!!
            assertEquals(laterToday.id, repository.getTodayLatestDraft(todayEvening, taipeiZone)?.id)

            // Once the latest draft is submitted for review, fall back to the remaining unsubmitted DRAFT
            repository.updateReviewStatus(
                entryId = laterToday.id,
                status = ReviewStatus.PENDING_REVIEW,
                pendingDepth = ReviewDepth.STANDARD,
                updatedAt = todayEvening,
            )
            assertEquals(earlierToday.id, repository.getTodayLatestDraft(todayEvening, taipeiZone)?.id)

            // Revising the earlier draft moves its updatedAt forward, keeping it as latest draft
            repository.saveDraft(earlierToday.id, "First draft today revised.", todayEvening + 1_000L)
            assertEquals(earlierToday.id, repository.getTodayLatestDraft(todayEvening + 2_000L, taipeiZone)?.id)

            // Next calendar day starts clean
            val tomorrowStart =
                LocalDate
                    .of(2026, 12, 28)
                    .atTime(0, 0, 1)
                    .atZone(taipeiZone)
                    .toInstant()
                    .toEpochMilli()
            assertNull(repository.getTodayLatestDraft(tomorrowStart, taipeiZone))
        }

    @Test
    fun roomSchemaSupportsReviewsVocabularyAndCascadeOrSetNullRules() =
        runTest {
            val entry = repository.createEntry("I felt grateful today.", 1_000L)!!
            val reviewId =
                database.reviewDao().insertReview(
                    ReviewEntity(
                        entryId = entry.id,
                        reviewedTextSnapshot = entry.body,
                        depth = ReviewDepth.STANDARD,
                        modelId = "gemini-3.5-flash-lite",
                        grammarBand = 7.0,
                        lexicalBand = 6.5,
                        correctionsJson = "[]",
                        vocabularyUpgradesJson = "[]",
                        naturalRewrite = "Today I felt deeply grateful.",
                        dailyFocus = "Use vivid adverbs sparingly.",
                        createdAt = 2_000L,
                    ),
                )
            val vocabId =
                database.vocabularyDao().insertItemIgnore(
                    VocabularyItemEntity(
                        expression = "deeply grateful",
                        normalizedExpression = "deeply grateful",
                        explanation = "Natural collocation for strong appreciation.",
                        exampleSentence = "I am deeply grateful for your support.",
                        sourceEntryId = entry.id,
                        sourceReviewId = reviewId,
                        stage = MasteryStage.NEW,
                        practiceCount = 0,
                        lastPracticedAt = null,
                        createdAt = 3_000L,
                    ),
                )
            val insertedUsage =
                database.vocabularyUsageDao().insertUsageIgnore(
                    VocabularyUsageEntity(vocabItemId = vocabId, entryId = entry.id, detectedAt = 4_000L),
                )
            val duplicateUsage =
                database.vocabularyUsageDao().insertUsageIgnore(
                    VocabularyUsageEntity(vocabItemId = vocabId, entryId = entry.id, detectedAt = 5_000L),
                )
            assertTrue(insertedUsage > 0L)
            assertEquals(-1L, duplicateUsage)

            // Deleting entry cascades reviews and usage, and sets vocabulary source links to null
            repository.deleteEntry(entry.id)
            assertNull(database.reviewDao().getReviewById(reviewId))
            assertTrue(database.vocabularyUsageDao().getUsagesForItem(vocabId).isEmpty())
            val survivingVocab = database.vocabularyDao().getItemById(vocabId)
            assertNotNull(survivingVocab)
            assertNull(survivingVocab!!.sourceEntryId)
            assertNull(survivingVocab.sourceReviewId)
        }

    @Test
    fun saveDraftPreservesConcurrentReviewStatusAndPendingDepthUpdates() =
        runTest {
            val created = repository.createEntry("Initial draft before review.", 1_000L)!!
            val delegate = database.diaryEntryDao()
            var injectedConcurrentUpdate = false
            val racingDao =
                object : DiaryEntryDao {
                    override fun observeAllEntries() = delegate.observeAllEntries()

                    override fun observeEntryById(entryId: Long) = delegate.observeEntryById(entryId)

                    override suspend fun getEntryById(entryId: Long): DiaryEntryEntity? {
                        val snapshot = delegate.getEntryById(entryId)
                        if (!injectedConcurrentUpdate && snapshot != null) {
                            injectedConcurrentUpdate = true
                            delegate.updateReviewStatus(
                                entryId = entryId,
                                status = ReviewStatus.PENDING_REVIEW,
                                pendingDepth = ReviewDepth.DEEPER,
                                updatedAt = 1_500L,
                            )
                        }
                        return snapshot
                    }

                    override suspend fun getAllEntries() = delegate.getAllEntries()

                    override suspend fun getEntriesByStatus(status: ReviewStatus) = delegate.getEntriesByStatus(status)

                    override suspend fun getLatestDraftInRange(
                        status: ReviewStatus,
                        startOfDayMillis: Long,
                        endOfDayMillis: Long,
                    ) = delegate.getLatestDraftInRange(status, startOfDayMillis, endOfDayMillis)

                    override suspend fun insertEntry(entry: DiaryEntryEntity) = delegate.insertEntry(entry)

                    override suspend fun insertEntries(entries: List<DiaryEntryEntity>) =
                        delegate.insertEntries(entries)

                    override suspend fun updateDraftBody(
                        id: Long,
                        body: String,
                        wordCount: Int,
                        updatedAt: Long,
                    ) = delegate.updateDraftBody(id, body, wordCount, updatedAt)

                    override suspend fun updateReviewStatus(
                        entryId: Long,
                        status: ReviewStatus,
                        pendingDepth: ReviewDepth?,
                        updatedAt: Long,
                    ) = delegate.updateReviewStatus(entryId, status, pendingDepth, updatedAt)

                    override suspend fun deleteEntryById(entryId: Long) = delegate.deleteEntryById(entryId)

                    override suspend fun deleteAllEntries() = delegate.deleteAllEntries()
                }
            val racingRepository = RoomJournalRepository(racingDao)

            val saved = racingRepository.saveDraft(created.id, "Updated draft during sync.", 2_000L)

            assertTrue(injectedConcurrentUpdate)
            assertNotNull(saved)
            assertEquals("Updated draft during sync.", saved!!.body)
            assertEquals(4, saved.wordCount)
            assertEquals(ReviewStatus.PENDING_REVIEW, saved.reviewStatus)
            assertEquals(ReviewDepth.DEEPER, saved.pendingReviewDepth)

            val persisted = repository.getEntry(created.id)!!
            assertEquals("Updated draft during sync.", persisted.body)
            assertEquals(4, persisted.wordCount)
            assertEquals(ReviewStatus.PENDING_REVIEW, persisted.reviewStatus)
            assertEquals(ReviewDepth.DEEPER, persisted.pendingReviewDepth)
        }
}
