package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class LocalBackupCoordinatorTest {
    private val zoneId: ZoneId = ZoneId.of("Asia/Taipei")
    private val fixedClock: Clock = Clock.fixed(Instant.parse("2026-12-29T01:30:00Z"), zoneId)

    @Test
    fun suggestedBackupFileNameUsesLocalDate() {
        val harness = Harness()
        assertEquals("dailydraft-backup-2026-12-29.json", harness.coordinator.suggestedBackupFileName())
    }

    @Test
    fun exportBackupJsonIncludesQuizzesVocabularyDifficultyAndSettingsWithoutAnyApiKeyField() =
        runTest {
            val validDoc = LocalBackupValidatorTest.validDocument()
            val harness =
                Harness(
                    initialSnapshot =
                        BackupDatabaseSnapshot(
                            dailyQuizzes = validDoc.dailyQuizzes,
                            vocabularyEntries = validDoc.vocabularyEntries,
                            categoryDifficulties = validDoc.categoryDifficulties,
                        ),
                    quizSettings =
                        QuizSettings(
                            targetBand = TargetBand.BAND_8_0,
                            quizGeneratorModelId = "custom-gen",
                            translationEvaluatorModelId = "custom-eval",
                        ),
                    reminderSettings = ReminderSettings(enabled = true, hour = 20, minute = 45),
                )

            val jsonText = harness.coordinator.exportBackupJson()

            assertFalse(jsonText.contains("apiKey", ignoreCase = true))
            assertFalse(jsonText.contains("AIza"))
            val parsed = harness.coordinator.prepareRestore(jsonText)
            assertTrue(parsed is BackupParseResult.Valid)
            val doc = (parsed as BackupParseResult.Valid).document
            assertEquals(LocalBackupDocument.CURRENT_SCHEMA_VERSION, doc.schemaVersion)
            assertEquals(fixedClock.millis(), doc.exportedAtMillis)
            assertEquals(
                BackupQuizSettings(
                    targetBand = TargetBand.BAND_8_0.name,
                    quizGeneratorModelId = "custom-gen",
                    translationEvaluatorModelId = "custom-eval",
                ),
                doc.quizSettings,
            )
            assertEquals(BackupReminderSettings(enabled = true, hour = 20, minute = 45), doc.reminderSettings)
            assertEquals(2, doc.dailyQuizzes.size)
            assertEquals(validDoc.vocabularyEntries, doc.vocabularyEntries)
            assertEquals(validDoc.categoryDifficulties, doc.categoryDifficulties)
            assertEquals(2, parsed.summary.vocabularyEntryCount)
        }

    @Test
    fun confirmRestoreUpdatesQuizAndReminderSettingsAndSchedulesReminderWhenEnabled() =
        runTest {
            val harness =
                Harness(
                    quizSettings = QuizSettings(TargetBand.BAND_6_5, "old-gen", "old-eval"),
                    reminderSettings = ReminderSettings(enabled = false, hour = 10, minute = 0),
                )
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    quizSettings =
                        BackupQuizSettings(
                            targetBand = TargetBand.BAND_8_0.name,
                            quizGeneratorModelId = "restored-gen",
                            translationEvaluatorModelId = "restored-eval",
                        ),
                    reminderSettings = BackupReminderSettings(enabled = true, hour = 22, minute = 15),
                )

            val outcome = harness.coordinator.confirmRestore(doc)

            assertTrue(outcome is RestoreOutcome.Success)
            val summary = (outcome as RestoreOutcome.Success).summary
            assertEquals(2, summary.dailyQuizCount)
            assertEquals(1, summary.completedQuizCount)
            assertEquals(2, summary.vocabularyEntryCount)
            assertEquals(1, harness.store.replaceCalls)
            assertEquals(
                QuizSettings(TargetBand.BAND_8_0, "restored-gen", "restored-eval"),
                harness.quizSettingsRepo.getQuizSettings(),
            )
            assertEquals(
                ReminderSettings(enabled = true, hour = 22, minute = 15),
                harness.reminderRepo.getReminderSettings(),
            )
            assertEquals(
                listOf(ReminderSettings(enabled = true, hour = 22, minute = 15)),
                harness.scheduler.scheduledNext,
            )
            assertEquals(0, harness.scheduler.cancelCount)
        }

    @Test
    fun confirmRestoreCancelsReminderWhenRestoredSettingsDisableIt() =
        runTest {
            val harness =
                Harness(
                    reminderSettings = ReminderSettings(enabled = true, hour = 21, minute = 0),
                )
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    reminderSettings = BackupReminderSettings(enabled = false, hour = 21, minute = 0),
                )

            val outcome = harness.coordinator.confirmRestore(doc)

            assertTrue(outcome is RestoreOutcome.Success)
            assertEquals(1, harness.scheduler.cancelCount)
            assertTrue(harness.scheduler.scheduledNext.isEmpty())
        }

    @Test
    fun confirmRestoreRejectsInvalidDocumentWithoutTouchingStoreOrSettings() =
        runTest {
            val initialQuizSettings = QuizSettings(TargetBand.BAND_6_5, "keep-gen", "keep-eval")
            val initialReminder = ReminderSettings(enabled = true, hour = 8, minute = 0)
            val harness =
                Harness(
                    quizSettings = initialQuizSettings,
                    reminderSettings = initialReminder,
                )
            val invalidDoc = LocalBackupValidatorTest.validDocument().copy(schemaVersion = 1)

            val outcome = harness.coordinator.confirmRestore(invalidDoc)

            assertTrue(outcome is RestoreOutcome.InvalidBackup)
            assertEquals(0, harness.store.replaceCalls)
            assertEquals(initialQuizSettings, harness.quizSettingsRepo.getQuizSettings())
            assertEquals(initialReminder, harness.reminderRepo.getReminderSettings())
            assertTrue(harness.scheduler.scheduledNext.isEmpty())
            assertEquals(0, harness.scheduler.cancelCount)
        }

    @Test
    fun confirmRestoreLogsDegradedAndPreservesSettingsOnStoreFailure() =
        runTest {
            val initialQuizSettings = QuizSettings(TargetBand.BAND_6_5, "keep-gen", "keep-eval")
            val initialReminder = ReminderSettings(enabled = true, hour = 8, minute = 0)
            val harness =
                Harness(
                    quizSettings = initialQuizSettings,
                    reminderSettings = initialReminder,
                    throwOnReplace = IllegalStateException("disk full"),
                )
            val doc = LocalBackupValidatorTest.validDocument()

            val outcome = harness.coordinator.confirmRestore(doc)

            assertTrue(outcome is RestoreOutcome.Failure)
            assertEquals(initialQuizSettings, harness.quizSettingsRepo.getQuizSettings())
            assertEquals(initialReminder, harness.reminderRepo.getReminderSettings())
            assertTrue(harness.degradedLogs.any { it.contains("status=\"DEGRADED\"") })
            assertFalse(harness.degradedLogs.any { it.contains("urban life") })
        }

    @Test
    fun confirmRestoreLogsDegradedWhenQuizSettingsSaveFailsAfterDbReplace() =
        runTest {
            val harness =
                Harness(
                    quizSettings = QuizSettings(TargetBand.BAND_6_5, "keep-gen", "keep-eval"),
                    reminderSettings = ReminderSettings(enabled = false, hour = 9, minute = 0),
                )
            harness.quizSettingsRepo.saveFailure = IllegalStateException("AIzaSySecretQuizPrefs")

            val outcome = harness.coordinator.confirmRestore(LocalBackupValidatorTest.validDocument())

            assertTrue(outcome is RestoreOutcome.Failure)
            assertEquals(1, harness.store.replaceCalls)
            assertTrue(harness.degradedLogs.any { it.contains("status=\"DEGRADED\"") })
            assertFalse(harness.degradedLogs.any { it.contains("AIzaSySecretQuizPrefs") })
        }

    private inner class Harness(
        initialSnapshot: BackupDatabaseSnapshot = BackupDatabaseSnapshot(emptyList()),
        quizSettings: QuizSettings = QuizSettings(),
        reminderSettings: ReminderSettings = ReminderSettings(),
        throwOnReplace: Throwable? = null,
    ) {
        val store = FakeStore(initialSnapshot, throwOnReplace)
        val quizSettingsRepo = FakeQuizSettingsRepo(quizSettings)
        val reminderRepo = FakeReminderSettingsRepo(reminderSettings)
        val scheduler = RecordingScheduler()
        val degradedLogs = mutableListOf<String>()

        val coordinator =
            LocalBackupCoordinator(
                localBackupStore = store,
                quizSettingsRepository = quizSettingsRepo,
                reminderSettingsRepository = reminderRepo,
                dailyReminderScheduler = scheduler,
                degradedEventLogger = DegradedEventLogger { _, msg -> degradedLogs.add(msg) },
                clock = fixedClock,
                zoneId = zoneId,
            )
    }

    private class FakeStore(
        private var snapshot: BackupDatabaseSnapshot,
        private val throwOnReplace: Throwable?,
    ) : LocalBackupStore {
        var replaceCalls = 0

        override suspend fun readSnapshot(): BackupDatabaseSnapshot = snapshot

        override suspend fun replaceAll(document: LocalBackupDocument) {
            replaceCalls++
            throwOnReplace?.let { throw it }
            snapshot =
                BackupDatabaseSnapshot(
                    dailyQuizzes = document.dailyQuizzes,
                    vocabularyEntries = document.vocabularyEntries,
                    categoryDifficulties = document.categoryDifficulties,
                )
        }
    }

    private class FakeQuizSettingsRepo(
        initial: QuizSettings,
    ) : QuizSettingsRepository {
        private val flow = MutableStateFlow(initial)
        var saveFailure: Throwable? = null

        override fun observeQuizSettings(): Flow<QuizSettings> = flow

        override fun getQuizSettings(): QuizSettings = flow.value

        override fun saveQuizSettings(settings: QuizSettings) {
            saveFailure?.let { throw it }
            flow.value = settings
        }
    }

    private class FakeReminderSettingsRepo(
        initial: ReminderSettings,
    ) : ReminderSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeReminderSettings(): Flow<ReminderSettings> = flow

        override fun getReminderSettings(): ReminderSettings = flow.value

        override fun saveReminderSettings(settings: ReminderSettings) {
            flow.value = settings
        }
    }

    private class RecordingScheduler : DailyReminderScheduler {
        val scheduledNext = mutableListOf<ReminderSettings>()
        var cancelCount = 0

        override fun scheduleNext(settings: ReminderSettings) {
            scheduledNext.add(settings)
        }

        override fun scheduleTomorrow(settings: ReminderSettings) = Unit

        override fun cancel() {
            cancelCount++
        }
    }
}
