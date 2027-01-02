package com.dailydraft.app.data.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.CategoryDifficultyDao
import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.entity.CategoryDifficultyEntity
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.data.local.entity.VocabularyEntryEntity
import com.dailydraft.app.domain.backup.BackupDailyQuiz
import com.dailydraft.app.domain.backup.BackupQuizSettings
import com.dailydraft.app.domain.backup.BackupReminderSettings
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupValidatorTest
import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.CancellationException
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
    private lateinit var degradedLogs: MutableList<Pair<String, String>>
    private lateinit var store: RoomLocalBackupStore
    private val json = Json { encodeDefaults = true }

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
        degradedLogs = mutableListOf()
        store =
            RoomLocalBackupStore(
                dailyQuizDao = database.dailyQuizDao(),
                vocabularyDao = database.vocabularyDao(),
                categoryDifficultyDao = database.categoryDifficultyDao(),
                transactionRunner = transactionRunner,
                degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roundTripsV3QuizzesVocabularyAndCategoryDifficultiesAndReplacesPriorData() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)

            val exported = store.readSnapshot()
            assertEquals(2, exported.dailyQuizzes.size)
            assertEquals(
                originalDoc.dailyQuizzes.sortedByDescending { it.dateKey },
                exported.dailyQuizzes,
            )
            assertEquals(
                originalDoc.vocabularyEntries.sortedWith(
                    compareByDescending { it.updatedAt },
                ),
                exported.vocabularyEntries,
            )
            assertEquals(
                originalDoc.categoryDifficulties.sortedBy { it.category },
                exported.categoryDifficulties,
            )

            // Replace with unrelated temporary row
            database.dailyQuizDao().deleteAll()
            database.dailyQuizDao().upsert(sampleEntity(dateKey = "2026-01-01"))

            store.replaceAll(
                originalDoc.copy(
                    dailyQuizzes = exported.dailyQuizzes,
                    vocabularyEntries = exported.vocabularyEntries,
                    categoryDifficulties = exported.categoryDifficulties,
                ),
            )

            val reExported = store.readSnapshot()
            assertEquals(exported, reExported)
        }

    @Test
    fun restoringV2ClearsVocabularyAndDeterministicallyReseedsCategoryDifficulties() =
        runTest {
            val v3Doc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(v3Doc)
            assertEquals(2, store.readSnapshot().vocabularyEntries.size)

            // All VOCABULARY questions wrong -> step down from 7.5 to 7.0; others all correct (streak -> 1, hold)
            val mixedQuestions =
                (0 until 10).map { idx ->
                    val category = QuestionCategory.entries[idx % QuestionCategory.entries.size]
                    val selected = if (category == QuestionCategory.VOCABULARY) (idx + 1) % 4 else idx % 4
                    McqQuestion(
                        index = idx,
                        category = category,
                        passage = if (category == QuestionCategory.READING) "Passage $idx" else null,
                        stem = "Stem $idx?",
                        options = listOf("A", "B", "C", "D"),
                        correctOptionIndex = idx % 4,
                        explanationZh = "解析 $idx",
                        selectedOptionIndex = selected,
                    )
                }
            val v2Quiz =
                v3Doc.dailyQuizzes.first().copy(
                    dateKey = "2026-12-20",
                    questionsJson = json.encodeToString(mixedQuestions),
                    completedAt = 1_734_500_000_000L,
                )
            val v2Doc =
                LocalBackupDocument(
                    schemaVersion = LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION,
                    exportedAtMillis = 1_735_111_000_000L,
                    dailyQuizzes = listOf(v2Quiz),
                    quizSettings = v3Doc.quizSettings.copy(targetBand = TargetBand.BAND_7_5.name),
                    reminderSettings = v3Doc.reminderSettings,
                )

            store.replaceAll(v2Doc)

            val after = store.readSnapshot()
            assertEquals(1, after.dailyQuizzes.size)
            assertTrue("Expected v2 restore to clear vocabulary_entries", after.vocabularyEntries.isEmpty())
            val diffByCat = after.categoryDifficulties.associateBy { it.category }
            assertEquals(4, diffByCat.size)
            assertEquals(AdaptiveBand.BAND_7_0.tenths, diffByCat[QuestionCategory.VOCABULARY.name]?.currentBandTenths)
            assertEquals(DifficultyDelta.STEPPED_DOWN.name, diffByCat[QuestionCategory.VOCABULARY.name]?.lastDelta)
            assertEquals(0, diffByCat[QuestionCategory.VOCABULARY.name]?.lastScorePercent)
            assertEquals(AdaptiveBand.BAND_7_5.tenths, diffByCat[QuestionCategory.GRAMMAR.name]?.currentBandTenths)
            assertEquals(1, diffByCat[QuestionCategory.GRAMMAR.name]?.consecutiveHighScoreCount)
            assertEquals(DifficultyDelta.HELD.name, diffByCat[QuestionCategory.GRAMMAR.name]?.lastDelta)
            assertEquals(100, diffByCat[QuestionCategory.GRAMMAR.name]?.lastScorePercent)
        }

    @Test
    fun restoringV3WithEmptyOrPartialCategoryDifficultiesReseedsMissingCategories() =
        runTest {
            val base = LocalBackupValidatorTest.validDocument()

            // Empty categoryDifficulties with completed quiz -> deterministic replay
            store.replaceAll(base.copy(categoryDifficulties = emptyList()))
            val emptySeeded = store.readSnapshot().categoryDifficulties.associateBy { it.category }
            assertEquals(4, emptySeeded.size)
            assertEquals(AdaptiveBand.BAND_7_5.tenths, emptySeeded[QuestionCategory.VOCABULARY.name]?.currentBandTenths)

            // Empty categoryDifficulties with NO completed quizzes -> stays empty for exact round-trip
            val uncompletedOnly = base.dailyQuizzes.filter { it.completedAt == null }
            store.replaceAll(base.copy(dailyQuizzes = uncompletedOnly, categoryDifficulties = emptyList()))
            assertTrue(store.readSnapshot().categoryDifficulties.isEmpty())

            // Partial categoryDifficulties -> preserves exact provided row and fills missing categories
            val customVocab =
                base.categoryDifficulties.first { it.category == QuestionCategory.VOCABULARY.name }.copy(
                    currentBandTenths = AdaptiveBand.BAND_5_5.tenths,
                    consecutiveHighScoreCount = 1,
                    lastScorePercent = 100,
                    lastDelta = DifficultyDelta.HELD.name,
                )
            store.replaceAll(base.copy(categoryDifficulties = listOf(customVocab)))
            val partial = store.readSnapshot().categoryDifficulties.associateBy { it.category }
            assertEquals(4, partial.size)
            assertEquals(customVocab, partial[QuestionCategory.VOCABULARY.name])
            assertEquals(AdaptiveBand.BAND_7_0.tenths, partial[QuestionCategory.GRAMMAR.name]?.currentBandTenths)
            assertEquals(DifficultyDelta.STEPPED_DOWN.name, partial[QuestionCategory.GRAMMAR.name]?.lastDelta)
            assertEquals(0, partial[QuestionCategory.GRAMMAR.name]?.lastScorePercent)
        }

    @Test
    fun transactionRollbackLeavesExistingDataIntactAndLogsDegradedOnFailure() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)
            val before = store.readSnapshot()

            val realQuizDao = database.dailyQuizDao()
            val failingDao =
                object : DailyQuizDao by realQuizDao {
                    override suspend fun insertAllAbort(quizzes: List<DailyQuizEntity>): Unit =
                        throw IllegalStateException("Simulated AIzaSySecretInError")
                }
            val failingStore =
                RoomLocalBackupStore(
                    dailyQuizDao = failingDao,
                    vocabularyDao = database.vocabularyDao(),
                    categoryDifficultyDao = database.categoryDifficultyDao(),
                    transactionRunner = transactionRunner,
                    degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
                )

            val replacement =
                LocalBackupDocument(
                    schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                    exportedAtMillis = 9_999L,
                    dailyQuizzes = listOf(originalDoc.dailyQuizzes.first().copy(dateKey = "2027-01-01")),
                    quizSettings =
                        BackupQuizSettings(
                            targetBand = TargetBand.BAND_8_0.name,
                            quizGeneratorModelId = QuizSettings.DEFAULT_QUIZ_GENERATOR_MODEL_ID,
                            translationEvaluatorModelId = QuizSettings.DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
                        ),
                    reminderSettings = BackupReminderSettings(enabled = false, hour = 21, minute = 0),
                )

            var threw = false
            try {
                failingStore.replaceAll(replacement)
            } catch (_: IllegalStateException) {
                threw = true
            }
            assertTrue("Expected failing restore to throw", threw)
            assertEquals(before, store.readSnapshot())
            assertTrue(degradedLogs.any { it.second.contains("status=\"DEGRADED\"") })
            assertTrue(degradedLogs.none { it.second.contains("AIzaSySecretInError") })
        }

    @Test
    fun readSnapshotRunsInsideSingleTransactionAndLogsDegradedOnFailure() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)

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
            val realQuizDao = database.dailyQuizDao()
            val realVocabDao = database.vocabularyDao()
            val realDiffDao = database.categoryDifficultyDao()
            val trackedStore =
                RoomLocalBackupStore(
                    dailyQuizDao =
                        object : DailyQuizDao by realQuizDao {
                            override suspend fun getAllOrderByDateDesc(): List<DailyQuizEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realQuizDao.getAllOrderByDateDesc()
                            }
                        },
                    vocabularyDao =
                        object : VocabularyDao by realVocabDao {
                            override suspend fun getAllOrderByUpdatedDesc(): List<VocabularyEntryEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realVocabDao.getAllOrderByUpdatedDesc()
                            }
                        },
                    categoryDifficultyDao =
                        object : CategoryDifficultyDao by realDiffDao {
                            override suspend fun getAll(): List<CategoryDifficultyEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realDiffDao.getAll()
                            }
                        },
                    transactionRunner = trackingRunner,
                    degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
                )

            val snapshot = trackedStore.readSnapshot()
            assertEquals(2, snapshot.dailyQuizzes.size)
            assertEquals(2, snapshot.vocabularyEntries.size)
            assertEquals(4, snapshot.categoryDifficulties.size)
            assertEquals(1, transactionCalls)
            assertEquals(3, readsInsideTransaction)

            // Verify failure during readSnapshot logs non-secret DEGRADED event and rethrows
            val failingReadStore =
                RoomLocalBackupStore(
                    dailyQuizDao =
                        object : DailyQuizDao by realQuizDao {
                            override suspend fun getAllOrderByDateDesc(): List<DailyQuizEntity> =
                                throw IllegalStateException("AIzaSyReadSecret")
                        },
                    vocabularyDao = realVocabDao,
                    categoryDifficultyDao = realDiffDao,
                    transactionRunner = transactionRunner,
                    degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
                )

            var threw = false
            try {
                failingReadStore.readSnapshot()
            } catch (_: IllegalStateException) {
                threw = true
            }
            assertTrue(threw)
            assertTrue(degradedLogs.any { it.second.contains("backup_store_read_failed") })
            assertTrue(degradedLogs.none { it.second.contains("AIzaSyReadSecret") })

            // Verify CancellationException propagates without DEGRADED log
            degradedLogs.clear()
            val cancellingStore =
                RoomLocalBackupStore(
                    dailyQuizDao =
                        object : DailyQuizDao by realQuizDao {
                            override suspend fun getAllOrderByDateDesc(): List<DailyQuizEntity> =
                                throw CancellationException("cancelled")
                        },
                    vocabularyDao = realVocabDao,
                    categoryDifficultyDao = realDiffDao,
                    transactionRunner = transactionRunner,
                    degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
                )
            var cancelled = false
            try {
                cancellingStore.readSnapshot()
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
            assertTrue(degradedLogs.isEmpty())
        }

    @Test
    fun replaceAllUsesAbortStrategyAndRollsBackOnDuplicateKeys() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)
            val before = store.readSnapshot()

            val duplicateQuiz = originalDoc.dailyQuizzes.first().copy(dateKey = "2027-02-01")
            assertAbortRollback(originalDoc.copy(dailyQuizzes = listOf(duplicateQuiz, duplicateQuiz)), before)

            val duplicateVocab = originalDoc.vocabularyEntries.first()
            assertAbortRollback(originalDoc.copy(vocabularyEntries = listOf(duplicateVocab, duplicateVocab)), before)

            val duplicateDiff = originalDoc.categoryDifficulties.first()
            assertAbortRollback(originalDoc.copy(categoryDifficulties = listOf(duplicateDiff, duplicateDiff)), before)
        }

    private suspend fun assertAbortRollback(
        badDoc: LocalBackupDocument,
        expectedBefore: com.dailydraft.app.domain.backup.BackupDatabaseSnapshot,
    ) {
        var threw = false
        try {
            store.replaceAll(badDoc)
        } catch (_: Exception) {
            threw = true
        }
        assertTrue("Expected ABORT insert to fail for duplicate key", threw)
        assertEquals(expectedBefore, store.readSnapshot())
    }

    private fun sampleEntity(dateKey: String): DailyQuizEntity {
        val sample: BackupDailyQuiz = LocalBackupValidatorTest.validDocument().dailyQuizzes.first()
        return DailyQuizEntity(
            dateKey = dateKey,
            targetBand = sample.targetBand,
            questionsJson = sample.questionsJson,
            translationPromptJson = sample.translationPromptJson,
            translationAnswer = sample.translationAnswer,
            translationEvaluationJson = sample.translationEvaluationJson,
            selfChecked = sample.selfChecked,
            generationModelId = sample.generationModelId,
            createdAt = sample.createdAt,
            completedAt = sample.completedAt,
            categoryBandsJson = sample.categoryBandsJson,
            targetVocabularyWordsJson = sample.targetVocabularyWordsJson,
        )
    }
}
