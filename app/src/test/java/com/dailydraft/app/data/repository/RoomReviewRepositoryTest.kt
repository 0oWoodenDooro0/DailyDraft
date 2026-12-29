package com.dailydraft.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyUpgrade
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomReviewRepositoryTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var journalRepository: RoomJournalRepository
    private lateinit var reviewRepository: RoomReviewRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        journalRepository = RoomJournalRepository(database.diaryEntryDao())
        reviewRepository = RoomReviewRepository(database.reviewDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun persistsMultipleReviewsAndKeepsEarlierSnapshotsIntactAfterEntryEdit() =
        runTest {
            val initialBody = "Yesterday I go to the library and read a good book."
            val entry = journalRepository.createEntry(initialBody, nowMillis = 1_000L)!!

            val firstSaved =
                reviewRepository.saveReview(
                    Review(
                        entryId = entry.id,
                        reviewedTextSnapshot = initialBody,
                        depth = ReviewDepth.STANDARD,
                        modelId = "gemini-3.5-flash-lite",
                        grammarBand = 6.5,
                        lexicalBand = 6.5,
                        corrections =
                            listOf(
                                GrammarCorrection(
                                    startOffset = 12,
                                    endOffset = 14,
                                    originalExcerpt = "go",
                                    correctedText = "went",
                                    category = "verb tense",
                                    explanation = "Use past simple for yesterday.",
                                ),
                            ),
                        vocabularyUpgrades =
                            listOf(
                                VocabularyUpgrade(
                                    expression = "engrossing book",
                                    explanation = "Stronger alternative to 'good book'.",
                                    exampleSentence = "I spent the afternoon reading an engrossing book.",
                                ),
                            ),
                        naturalRewrite = "Yesterday I went to the library and read an engrossing book.",
                        dailyFocus = "Keep past tense consistent.",
                        createdAt = 2_000L,
                    ),
                )
            journalRepository.updateReviewStatus(
                entryId = entry.id,
                status = ReviewStatus.REVIEWED,
                pendingDepth = null,
                updatedAt = 2_000L,
            )

            val revisedBody = "Yesterday I went to the quiet library and finished an engrossing book."
            val editedEntry = journalRepository.saveDraft(entry.id, revisedBody, nowMillis = 3_000L)!!
            assertEquals(revisedBody, editedEntry.body)

            val secondSaved =
                reviewRepository.saveReview(
                    Review(
                        entryId = entry.id,
                        reviewedTextSnapshot = revisedBody,
                        depth = ReviewDepth.DEEPER,
                        modelId = "gemini-3-flash-preview",
                        grammarBand = 7.5,
                        lexicalBand = 7.5,
                        corrections = emptyList(),
                        vocabularyUpgrades = emptyList(),
                        naturalRewrite = revisedBody,
                        dailyFocus = "Experiment with varied sentence openers.",
                        createdAt = 4_000L,
                    ),
                )

            val observed = reviewRepository.observeReviewsForEntry(entry.id).first()
            assertEquals(listOf(secondSaved.id, firstSaved.id), observed.map { it.id })

            val loadedFirst = reviewRepository.getReview(firstSaved.id)
            assertNotNull(loadedFirst)
            assertEquals(initialBody, loadedFirst!!.reviewedTextSnapshot)
            assertEquals(ReviewDepth.STANDARD, loadedFirst.depth)
            assertEquals(1, loadedFirst.corrections.size)
            assertEquals("went", loadedFirst.corrections.single().correctedText)
            assertEquals(1, loadedFirst.vocabularyUpgrades.size)
            assertEquals("engrossing book", loadedFirst.vocabularyUpgrades.single().expression)

            assertEquals(secondSaved.id, reviewRepository.getLatestReviewForEntry(entry.id)?.id)
            assertNull(reviewRepository.getReview(999_999L))
        }

    @Test
    fun observeAllReviewsReturnsAllReviewsOrderedByCreatedAtDescThenIdDesc() =
        runTest {
            val entryA = journalRepository.createEntry("Entry A.", 1_000L)!!
            val entryB = journalRepository.createEntry("Entry B.", 2_000L)!!

            val first = reviewRepository.saveReview(minimalReview(entryA.id, createdAt = 2_000L))
            val tieSecond = reviewRepository.saveReview(minimalReview(entryB.id, createdAt = 3_000L))
            val tieThird = reviewRepository.saveReview(minimalReview(entryA.id, createdAt = 3_000L))

            val all = reviewRepository.observeAllReviews().first()
            assertEquals(listOf(tieThird.id, tieSecond.id, first.id), all.map { it.id })
        }

    private fun minimalReview(
        entryId: Long,
        createdAt: Long,
    ) = Review(
        entryId = entryId,
        reviewedTextSnapshot = "Snapshot.",
        depth = ReviewDepth.STANDARD,
        modelId = "gemini-3.5-flash-lite",
        grammarBand = 6.5,
        lexicalBand = 6.5,
        corrections = emptyList(),
        vocabularyUpgrades = emptyList(),
        naturalRewrite = "Rewrite.",
        dailyFocus = "Focus.",
        createdAt = createdAt,
    )

    @Test
    fun getEntriesByStatusReturnsOnlyMatchingPendingEntries() =
        runTest {
            val draft = journalRepository.createEntry("Still drafting.", 1_000L)!!
            val pendingA = journalRepository.createEntry("Waiting offline A.", 2_000L)!!
            val pendingB = journalRepository.createEntry("Waiting offline B.", 3_000L)!!
            val failed = journalRepository.createEntry("Bad key failure.", 4_000L)!!

            journalRepository.updateReviewStatus(pendingA.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.STANDARD, 2_500L)
            journalRepository.updateReviewStatus(pendingB.id, ReviewStatus.PENDING_REVIEW, ReviewDepth.DEEPER, 3_500L)
            journalRepository.updateReviewStatus(failed.id, ReviewStatus.REVIEW_FAILED, ReviewDepth.STANDARD, 4_500L)

            val pending = journalRepository.getEntriesByStatus(ReviewStatus.PENDING_REVIEW)
            assertEquals(listOf(pendingA.id, pendingB.id), pending.map { it.id })
            assertEquals(listOf(ReviewDepth.STANDARD, ReviewDepth.DEEPER), pending.map { it.pendingReviewDepth })
            assertEquals(listOf(draft.id), journalRepository.getEntriesByStatus(ReviewStatus.DRAFT).map { it.id })
        }
}
