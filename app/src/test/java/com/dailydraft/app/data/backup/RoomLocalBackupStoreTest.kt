package com.dailydraft.app.data.backup

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.domain.backup.BackupDailyQuiz
import com.dailydraft.app.domain.backup.BackupQuizSettings
import com.dailydraft.app.domain.backup.BackupReminderSettings
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupValidatorTest
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.test.runTest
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
                transactionRunner = transactionRunner,
                degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
            )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun roundTripsDailyQuizzesAndReplacesPriorData() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)

            val exported = store.readSnapshot()
            assertEquals(2, exported.dailyQuizzes.size)
            assertEquals(
                originalDoc.dailyQuizzes.sortedByDescending { it.dateKey },
                exported.dailyQuizzes,
            )

            // Replace with unrelated temporary row
            database.dailyQuizDao().deleteAll()
            database.dailyQuizDao().upsert(
                sampleEntity(dateKey = "2026-01-01"),
            )

            store.replaceAll(originalDoc.copy(dailyQuizzes = exported.dailyQuizzes))

            val reExported = store.readSnapshot()
            assertEquals(exported, reExported)
        }

    @Test
    fun transactionRollbackLeavesExistingDataIntactAndLogsDegradedOnFailure() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)
            val before = store.readSnapshot()

            val realDao = database.dailyQuizDao()
            val failingDao =
                object : DailyQuizDao by realDao {
                    override suspend fun insertAllAbort(quizzes: List<DailyQuizEntity>): Unit =
                        throw IllegalStateException("Simulated AIzaSySecretInError")
                }
            val failingStore =
                RoomLocalBackupStore(
                    dailyQuizDao = failingDao,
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
            val realDao = database.dailyQuizDao()
            val trackedStore =
                RoomLocalBackupStore(
                    dailyQuizDao =
                        object : DailyQuizDao by realDao {
                            override suspend fun getAllOrderByDateDesc(): List<DailyQuizEntity> {
                                if (insideTransaction) readsInsideTransaction++
                                return realDao.getAllOrderByDateDesc()
                            }
                        },
                    transactionRunner = trackingRunner,
                    degradedEventLogger = DegradedEventLogger { tag, message -> degradedLogs.add(tag to message) },
                )

            val snapshot = trackedStore.readSnapshot()
            assertEquals(2, snapshot.dailyQuizzes.size)
            assertEquals(1, transactionCalls)
            assertEquals(1, readsInsideTransaction)

            // Verify failure during readSnapshot logs non-secret DEGRADED event and rethrows
            val failingReadStore =
                RoomLocalBackupStore(
                    dailyQuizDao =
                        object : DailyQuizDao by realDao {
                            override suspend fun getAllOrderByDateDesc(): List<DailyQuizEntity> =
                                throw IllegalStateException("AIzaSyReadSecret")
                        },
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
        }

    @Test
    fun replaceAllUsesAbortStrategyAndRollsBackOnDuplicateDateKey() =
        runTest {
            val originalDoc = LocalBackupValidatorTest.validDocument()
            store.replaceAll(originalDoc)
            val before = store.readSnapshot()

            val duplicateQuiz = originalDoc.dailyQuizzes.first().copy(dateKey = "2027-02-01")
            val badDoc =
                originalDoc.copy(
                    dailyQuizzes = listOf(duplicateQuiz, duplicateQuiz),
                )

            var threw = false
            try {
                store.replaceAll(badDoc)
            } catch (_: Exception) {
                threw = true
            }
            assertTrue("Expected ABORT insert to fail on duplicate dateKey", threw)
            assertEquals(before, store.readSnapshot())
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
        )
    }
}
