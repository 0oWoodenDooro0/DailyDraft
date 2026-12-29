package com.dailydraft.app.data.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.dao.VocabularyUsageDao
import com.dailydraft.app.data.local.dao.WeeklyDigestDao
import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.data.local.entity.ReviewEntity
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity
import com.dailydraft.app.data.local.entity.WeeklyMistakeDigestEntity
import com.dailydraft.app.domain.backup.BackupDiaryEntry
import com.dailydraft.app.domain.backup.BackupReview
import com.dailydraft.app.domain.backup.BackupSettings
import com.dailydraft.app.domain.backup.BackupVocabularyItem
import com.dailydraft.app.domain.backup.BackupVocabularyUsage
import com.dailydraft.app.domain.backup.BackupWeeklyDigest
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.digest.PracticeSentence
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RoomLocalBackupStoreTest {
    private lateinit var database: DailyDraftDatabase
    private lateinit var transactionRunner: TransactionRunner
    private lateinit var store: RoomLocalBackupStore

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        database =
            Room
                .inMemoryDatabaseBuilder(context, DailyDraftDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        transactionRunner =
            object : TransactionRunner {
                override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction(block)
            }
        store =
            RoomLocalBackupStore(
                diaryEntryDao = database.diaryEntryDao(),
                reviewDao = database.reviewDao(),
                vocabularyDao = database.vocabularyDao(),
                vocabularyUsageDao = database.vocabularyUsageDao(),
                weeklyDigestDao = database.weeklyDigestDao(),
                transactionRunner = transactionRunner,
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roundTripsAllFiveTablesPreservingIdsAndReplacingPriorData() =
        runTest {
            seedOriginalDatabase()
            val exported = store.readSnapshot()
            assertEquals(2, exported.diaryEntries.size)
            assertEquals(2, exported.reviews.size)
            assertEquals(1, exported.vocabularyItems.size)
            assertEquals(1, exported.vocabularyUsages.size)
            assertEquals(1, exported.weeklyDigests.size)

            // Mutate and wipe DB completely before restoring
            database.vocabularyUsageDao().deleteAllUsages()
            database.vocabularyDao().deleteAllItems()
            database.reviewDao().deleteAllReviews()
            database.weeklyDigestDao().deleteAllDigests()
            database.diaryEntryDao().deleteAllEntries()
            database.diaryEntryDao().insertEntry(
                DiaryEntryEntity(
                    id = 999L,
                    body = "Temporary unrelated entry.",
                    wordCount = 3,
                    reviewStatus = ReviewStatus.DRAFT,
                    pendingReviewDepth = null,
                    createdAt = 500L,
                    updatedAt = 500L,
                ),
            )

            val document =
                LocalBackupDocument(
                    schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                    exportedAtMillis = 1_735_000_000_000L,
                    diaryEntries = exported.diaryEntries,
                    reviews = exported.reviews,
                    vocabularyItems = exported.vocabularyItems,
                    vocabularyUsages = exported.vocabularyUsages,
                    weeklyDigests = exported.weeklyDigests,
                    settings = BackupSettings("gemini-3.5-flash-lite", "gemini-3-flash-preview", true, 21, 0),
                )

            store.replaceAll(document)

            val reExported = store.readSnapshot()
            assertEquals(exported, reExported)
        }

    @Test
    fun transactionRollbackLeavesExistingDatabaseIntactWhenMidRestoreFails() =
        runTest {
            seedOriginalDatabase()
            val before = store.readSnapshot()

            val realDigestDao = database.weeklyDigestDao()
            val failingDigestDao =
                object : WeeklyDigestDao by realDigestDao {
                    override suspend fun insertDigests(digests: List<WeeklyMistakeDigestEntity>): Unit =
                        throw IllegalStateException("Simulated mid-restore write failure")
                }
            val failingStore =
                RoomLocalBackupStore(
                    diaryEntryDao = database.diaryEntryDao(),
                    reviewDao = database.reviewDao(),
                    vocabularyDao = database.vocabularyDao(),
                    vocabularyUsageDao = database.vocabularyUsageDao(),
                    weeklyDigestDao = failingDigestDao,
                    transactionRunner = transactionRunner,
                )

            val replacement =
                LocalBackupDocument(
                    schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                    exportedAtMillis = 9_999L,
                    diaryEntries =
                        listOf(
                            BackupDiaryEntry(50L, "Replacement entry.", 2, "DRAFT", null, 2_000L, 2_000L),
                        ),
                    reviews =
                        listOf(
                            BackupReview(
                                51L,
                                50L,
                                "Replacement entry.",
                                "STANDARD",
                                "gemini-3.5-flash-lite",
                                6.5,
                                6.5,
                                "[]",
                                "[]",
                                "Rewrite",
                                "Focus",
                                2_001L,
                            ),
                        ),
                    vocabularyItems =
                        listOf(
                            BackupVocabularyItem(
                                52L,
                                "new word",
                                "new word",
                                "desc",
                                "ex",
                                50L,
                                51L,
                                "NEW",
                                0,
                                null,
                                2_002L,
                            ),
                        ),
                    vocabularyUsages = listOf(BackupVocabularyUsage(52L, 50L, 2_003L)),
                    weeklyDigests =
                        listOf(
                            BackupWeeklyDigest(53L, 1_000L, 2_000L, 1, 1, false, null, "[]", 2_004L),
                        ),
                    settings = BackupSettings("gemini-3.5-flash-lite", "gemini-3-flash-preview", false, 21, 0),
                )

            var threw = false
            try {
                failingStore.replaceAll(replacement)
            } catch (_: IllegalStateException) {
                threw = true
            }
            assertTrue("Expected failing restore to throw", threw)

            // Prior DB data must remain 100% intact
            val after = store.readSnapshot()
            assertEquals(before, after)
        }

    @Test
    fun readEntriesAndReviewsReturnsDomainModelsForPlainTextExport() =
        runTest {
            seedOriginalDatabase()
            val (entries, reviews) = store.readEntriesAndReviews()
            assertEquals(2, entries.size)
            assertEquals(2, reviews.size)
            assertEquals(listOf(1L, 2L), entries.map { it.id })
            assertEquals(listOf(10L, 11L), reviews.map { it.id })
        }

    @Test
    fun readSnapshotRunsAllDaoReadsInsideSingleTransaction() =
        runTest {
            seedOriginalDatabase()
            var transactionCalls = 0
            var readsInsideTransaction = 0
            var insideTransaction = false
            val trackingRunner =
                object : TransactionRunner {
                    override suspend fun <T> runInTransaction(block: suspend () -> T): T {
                        transactionCalls++
                        insideTransaction = true
                        return try {
                            database.withTransaction(block)
                        } finally {
                            insideTransaction = false
                        }
                    }
                }
            val realEntryDao = database.diaryEntryDao()
            val realReviewDao = database.reviewDao()
            val realVocabDao = database.vocabularyDao()
            val realUsageDao = database.vocabularyUsageDao()
            val realDigestDao = database.weeklyDigestDao()
            val trackedStore =
                RoomLocalBackupStore(
                    diaryEntryDao =
                        object : DiaryEntryDao by realEntryDao {
                            override suspend fun getAllEntries(): List<DiaryEntryEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realEntryDao.getAllEntries()
                            }
                        },
                    reviewDao =
                        object : ReviewDao by realReviewDao {
                            override suspend fun getAllReviews(): List<ReviewEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realReviewDao.getAllReviews()
                            }
                        },
                    vocabularyDao =
                        object : VocabularyDao by realVocabDao {
                            override suspend fun getAllItems(): List<VocabularyItemEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realVocabDao.getAllItems()
                            }
                        },
                    vocabularyUsageDao =
                        object : VocabularyUsageDao by realUsageDao {
                            override suspend fun getAllUsages(): List<VocabularyUsageEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realUsageDao.getAllUsages()
                            }
                        },
                    weeklyDigestDao =
                        object : WeeklyDigestDao by realDigestDao {
                            override suspend fun getAllDigests(): List<WeeklyMistakeDigestEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realDigestDao.getAllDigests()
                            }
                        },
                    transactionRunner = trackingRunner,
                )

            val snapshot = trackedStore.readSnapshot()
            assertEquals(2, snapshot.diaryEntries.size)
            assertEquals(1, transactionCalls)
            assertEquals(5, readsInsideTransaction)
        }

    private suspend fun seedOriginalDatabase() {
        database.diaryEntryDao().insertEntries(
            listOf(
                DiaryEntryEntity(1L, "First entry body.", 3, ReviewStatus.REVIEWED, null, 1_000L, 1_100L),
                DiaryEntryEntity(
                    2L,
                    "Second entry body.",
                    3,
                    ReviewStatus.PENDING_REVIEW,
                    ReviewDepth.DEEPER,
                    2_000L,
                    2_100L,
                ),
            ),
        )
        database.reviewDao().insertReviews(
            listOf(
                ReviewEntity(
                    10L,
                    1L,
                    "First entry body.",
                    ReviewDepth.STANDARD,
                    "gemini-3.5-flash-lite",
                    6.5,
                    7.0,
                    "[]",
                    "[]",
                    "Rewrite 1",
                    "Focus 1",
                    1_200L,
                ),
                ReviewEntity(
                    11L,
                    1L,
                    "First entry body.",
                    ReviewDepth.DEEPER,
                    "gemini-3-flash-preview",
                    7.0,
                    7.5,
                    "[]",
                    "[]",
                    "Rewrite 2",
                    "Focus 2",
                    1_500L,
                ),
            ),
        )
        database.vocabularyDao().insertItems(
            listOf(
                VocabularyItemEntity(
                    20L,
                    "concise",
                    "concise",
                    "Brief and clear.",
                    "Keep answers concise.",
                    1L,
                    10L,
                    MasteryStage.PRACTICING,
                    1,
                    2_000L,
                    1_300L,
                ),
            ),
        )
        database.vocabularyUsageDao().insertUsages(
            listOf(VocabularyUsageEntity(20L, 2L, 2_000L)),
        )
        database.weeklyDigestDao().insertDigests(
            listOf(
                WeeklyMistakeDigestEntity(
                    30L,
                    100L,
                    2_000L,
                    1,
                    2,
                    true,
                    "gemini-3.5-flash-lite",
                    Json { encodeDefaults = true }.encodeToString(
                        listOf(
                            MistakePattern(
                                title = "Articles",
                                category = "Articles",
                                occurrenceCount = 2,
                                summary = "Missing articles before singular nouns.",
                                examples = listOf("buy book -> buy a book"),
                                practiceSentences =
                                    listOf(
                                        PracticeSentence(
                                            prompt = "I read book yesterday.",
                                            suggestedCorrection = "I read a book yesterday.",
                                            focusNote = "Add 'a'.",
                                        ),
                                    ),
                            ),
                        ),
                    ),
                    2_500L,
                ),
            ),
        )
    }
}
