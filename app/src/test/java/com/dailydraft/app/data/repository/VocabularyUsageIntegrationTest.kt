package com.dailydraft.app.data.repository

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.vocab.RoomVocabularyUpgradeSaver
import com.dailydraft.app.data.vocab.VocabularyUsageReviewHook
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.review.VocabularySaveResult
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class VocabularyUsageIntegrationTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var journalRepository: RoomJournalRepository
    private lateinit var reviewRepository: RoomReviewRepository
    private lateinit var vocabularyRepository: RoomVocabularyRepository
    private lateinit var upgradeSaver: RoomVocabularyUpgradeSaver
    private lateinit var usageHook: VocabularyUsageReviewHook

    private var nowMillis = Instant.parse("2026-12-27T10:00:00Z").toEpochMilli()
    private val mutableClock =
        object : Clock() {
            override fun getZone(): ZoneId = ZoneId.of("UTC")

            override fun withZone(zone: ZoneId): Clock = this

            override fun instant(): Instant = Instant.ofEpochMilli(nowMillis)
        }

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
        val transactionRunner =
            object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction(block)
            }
        vocabularyRepository =
            RoomVocabularyRepository(
                vocabularyDao = database.vocabularyDao(),
                vocabularyUsageDao = database.vocabularyUsageDao(),
                transactionRunner = transactionRunner,
            )
        upgradeSaver = RoomVocabularyUpgradeSaver(vocabularyRepository, mutableClock)
        usageHook = VocabularyUsageReviewHook(vocabularyRepository, mutableClock)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun saveUpgradePersistsNormalizedDeduplicatesAndRejectsBlank() =
        runTest {
            val entry = journalRepository.createEntry("First entry body.", nowMillis)!!
            val review = reviewRepository.saveReview(sampleReview(entry.id, entry.body))

            val blankResult =
                upgradeSaver.saveUpgrade(
                    upgrade = VocabularyUpgrade("   \t  ", "Blank", "Blank"),
                    sourceEntryId = entry.id,
                    sourceReviewId = review.id,
                )
            assertTrue(blankResult is VocabularySaveResult.Failed)

            val savedResult =
                upgradeSaver.saveUpgrade(
                    upgrade =
                        VocabularyUpgrade(
                            expression = "  Make   a  Decision ",
                            explanation = "Choose after careful thought.",
                            exampleSentence = "She had to make a decision quickly.",
                        ),
                    sourceEntryId = entry.id,
                    sourceReviewId = review.id,
                )
            assertTrue(savedResult is VocabularySaveResult.Saved)
            val savedId = (savedResult as VocabularySaveResult.Saved).itemId

            val duplicateResult =
                upgradeSaver.saveUpgrade(
                    upgrade =
                        VocabularyUpgrade(
                            expression = "make a decision",
                            explanation = "Duplicate expression.",
                            exampleSentence = "Duplicate example.",
                        ),
                    sourceEntryId = entry.id,
                    sourceReviewId = review.id,
                )
            assertEquals(VocabularySaveResult.AlreadySaved(savedId), duplicateResult)

            val item = vocabularyRepository.getItem(savedId)
            assertNotNull(item)
            assertEquals("Make a Decision", item!!.expression)
            assertEquals("make a decision", item.normalizedExpression)
            assertEquals(entry.id, item.sourceEntryId)
            assertEquals(review.id, item.sourceReviewId)
            assertEquals(MasteryStage.NEW, item.stage)
            assertEquals(0, item.practiceCount)
            assertNull(item.lastPracticedAt)
        }

    @Test
    fun reviewSubmissionDetectsInflectedReusePromotesNewAndDeduplicatesPerEntry() =
        runTest {
            val sourceEntry = journalRepository.createEntry("Source entry.", nowMillis)!!
            val sourceReview = reviewRepository.saveReview(sampleReview(sourceEntry.id, sourceEntry.body))

            val mitigateId =
                (
                    upgradeSaver.saveUpgrade(
                        VocabularyUpgrade("mitigate", "Reduce severity.", "Policies mitigate harm."),
                        sourceEntry.id,
                        sourceReview.id,
                    ) as VocabularySaveResult.Saved
                ).itemId

            val unrelatedId =
                (
                    upgradeSaver.saveUpgrade(
                        VocabularyUpgrade("art", "Creative skill.", "Art inspires people."),
                        sourceEntry.id,
                        sourceReview.id,
                    ) as VocabularySaveResult.Saved
                ).itemId

            // Entry 2 uses "mitigated" and "mitigating" twice, and "start"/"article" (must NOT match "art")
            nowMillis += 60_000L
            val entry2 =
                journalRepository.createEntry(
                    "At the start of the article, we mitigated risks by mitigating delays early.",
                    nowMillis,
                )!!
            val review2 = reviewRepository.saveReview(sampleReview(entry2.id, entry2.body))

            usageHook.onReviewSubmitted(entry2.id, review2.id, entry2.body)

            val afterFirstReview = vocabularyRepository.getItem(mitigateId)!!
            assertEquals(MasteryStage.PRACTICING, afterFirstReview.stage)
            assertEquals(1, afterFirstReview.practiceCount)
            assertEquals(nowMillis, afterFirstReview.lastPracticedAt)

            val artItem = vocabularyRepository.getItem(unrelatedId)!!
            assertEquals(MasteryStage.NEW, artItem.stage)
            assertEquals(0, artItem.practiceCount)

            // Re-reviewing the same entry must NOT increment practiceCount again
            nowMillis += 60_000L
            val review2Again = reviewRepository.saveReview(sampleReview(entry2.id, entry2.body))
            usageHook.onReviewSubmitted(entry2.id, review2Again.id, entry2.body)

            val afterReReview = vocabularyRepository.getItem(mitigateId)!!
            assertEquals(1, afterReReview.practiceCount)
        }

    @Test
    fun masteredItemIsNeverDowngradedOnReuseAndManualStageUpdateAndDeleteWork() =
        runTest {
            val entry1 = journalRepository.createEntry("First entry.", nowMillis)!!
            val review1 = reviewRepository.saveReview(sampleReview(entry1.id, entry1.body))
            val itemId =
                (
                    upgradeSaver.saveUpgrade(
                        VocabularyUpgrade("make a decision", "Decide.", "I made a decision."),
                        entry1.id,
                        review1.id,
                    ) as VocabularySaveResult.Saved
                ).itemId

            vocabularyRepository.updateStage(itemId, MasteryStage.MASTERED)
            assertEquals(MasteryStage.MASTERED, vocabularyRepository.getItem(itemId)!!.stage)

            nowMillis += 60_000L
            val entry2 = journalRepository.createEntry("Today I made a decision to read more.", nowMillis)!!
            val review2 = reviewRepository.saveReview(sampleReview(entry2.id, entry2.body))
            usageHook.onReviewSubmitted(entry2.id, review2.id, entry2.body)

            val afterReuse = vocabularyRepository.getItem(itemId)!!
            assertEquals(MasteryStage.MASTERED, afterReuse.stage)
            assertEquals(1, afterReuse.practiceCount)

            vocabularyRepository.deleteItem(itemId)
            assertNull(vocabularyRepository.getItem(itemId))
            assertTrue(vocabularyRepository.observeItems().first().isEmpty())
        }

    private fun sampleReview(
        entryId: Long,
        snapshot: String,
    ) = Review(
        entryId = entryId,
        reviewedTextSnapshot = snapshot,
        depth = ReviewDepth.STANDARD,
        modelId = "gemini-3.5-flash-lite",
        grammarBand = 7.0,
        lexicalBand = 6.5,
        corrections = emptyList(),
        vocabularyUpgrades = emptyList(),
        naturalRewrite = snapshot,
        dailyFocus = "Use varied verbs.",
        createdAt = nowMillis,
    )
}
