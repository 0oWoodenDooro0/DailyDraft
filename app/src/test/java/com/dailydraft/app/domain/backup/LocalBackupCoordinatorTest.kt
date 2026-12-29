package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ModelSettingsRepository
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
    fun suggestedFileNamesUseLocalDate() {
        val harness = Harness()
        assertEquals("dailydraft-backup-2026-12-29.json", harness.coordinator.suggestedBackupFileName())
        assertEquals("dailydraft-diary-2026-12-29.txt", harness.coordinator.suggestedDiaryTextFileName())
    }

    @Test
    fun exportBackupJsonIncludesAllTablesAndNonSecretSettingsWithoutAnyApiKeyField() =
        runTest {
            val harness =
                Harness(
                    initialSnapshot =
                        LocalBackupValidatorTest.validDocument().let {
                            BackupDatabaseSnapshot(
                                it.diaryEntries,
                                it.reviews,
                                it.vocabularyItems,
                                it.vocabularyUsages,
                                it.weeklyDigests,
                            )
                        },
                    modelSettings = ReviewSettings("custom-std", "custom-deep"),
                    reminderSettings = ReminderSettings(enabled = true, hour = 20, minute = 45),
                )

            val jsonText = harness.coordinator.exportBackupJson()

            assertFalse(jsonText.contains("apiKey", ignoreCase = true))
            assertFalse(jsonText.contains("AIza"))
            val parsed = harness.coordinator.prepareRestore(jsonText)
            assertTrue(parsed is BackupParseResult.Valid)
            val doc = (parsed as BackupParseResult.Valid).document
            assertEquals(fixedClock.millis(), doc.exportedAtMillis)
            assertEquals(BackupSettings("custom-std", "custom-deep", true, 20, 45), doc.settings)
            assertEquals(2, doc.diaryEntries.size)
        }

    @Test
    fun confirmRestoreUpdatesSettingsAndSchedulesReminderWhenEnabled() =
        runTest {
            val harness =
                Harness(
                    modelSettings = ReviewSettings("old-std", "old-deep"),
                    reminderSettings = ReminderSettings(enabled = false, hour = 10, minute = 0),
                )
            val doc =
                LocalBackupValidatorTest.validDocument().copy(
                    settings = BackupSettings("restored-std", "restored-deep", true, 22, 15),
                )

            val outcome = harness.coordinator.confirmRestore(doc)

            assertTrue(outcome is RestoreOutcome.Success)
            assertEquals(1, harness.store.replaceCalls)
            assertEquals(ReviewSettings("restored-std", "restored-deep"), harness.modelRepo.getSettings())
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
                    settings = BackupSettings("gemini-3.5-flash-lite", "gemini-3-flash-preview", false, 21, 0),
                )

            val outcome = harness.coordinator.confirmRestore(doc)

            assertTrue(outcome is RestoreOutcome.Success)
            assertEquals(1, harness.scheduler.cancelCount)
            assertTrue(harness.scheduler.scheduledNext.isEmpty())
        }

    @Test
    fun confirmRestoreRejectsInvalidDocumentWithoutTouchingStoreOrSettings() =
        runTest {
            val harness =
                Harness(
                    modelSettings = ReviewSettings("keep-std", "keep-deep"),
                    reminderSettings = ReminderSettings(enabled = true, hour = 8, minute = 0),
                )
            val invalidDoc = LocalBackupValidatorTest.validDocument().copy(schemaVersion = 99)

            val outcome = harness.coordinator.confirmRestore(invalidDoc)

            assertTrue(outcome is RestoreOutcome.InvalidBackup)
            assertEquals(0, harness.store.replaceCalls)
            assertEquals(ReviewSettings("keep-std", "keep-deep"), harness.modelRepo.getSettings())
            assertEquals(
                ReminderSettings(enabled = true, hour = 8, minute = 0),
                harness.reminderRepo.getReminderSettings(),
            )
            assertTrue(harness.scheduler.scheduledNext.isEmpty())
            assertEquals(0, harness.scheduler.cancelCount)
        }

    @Test
    fun confirmRestoreLogsDegradedAndPreservesSettingsOnStoreFailure() =
        runTest {
            val harness =
                Harness(
                    modelSettings = ReviewSettings("keep-std", "keep-deep"),
                    reminderSettings = ReminderSettings(enabled = true, hour = 8, minute = 0),
                    throwOnReplace = IllegalStateException("disk full"),
                )
            val doc = LocalBackupValidatorTest.validDocument()

            val outcome = harness.coordinator.confirmRestore(doc)

            assertTrue(outcome is RestoreOutcome.Failure)
            assertEquals(ReviewSettings("keep-std", "keep-deep"), harness.modelRepo.getSettings())
            assertEquals(
                ReminderSettings(enabled = true, hour = 8, minute = 0),
                harness.reminderRepo.getReminderSettings(),
            )
            assertTrue(harness.degradedLogs.any { it.contains("status=\"DEGRADED\"") })
            assertFalse(harness.degradedLogs.any { it.contains("walked by the river") })
        }

    @Test
    fun exportPlainTextDiaryFormatsEntriesAndReviewsChronologically() =
        runTest {
            val entry =
                DiaryEntry(
                    id = 1L,
                    body = "A peaceful morning walk.",
                    wordCount = 4,
                    reviewStatus = ReviewStatus.REVIEWED,
                    pendingReviewDepth = null,
                    createdAt = fixedClock.millis(),
                    updatedAt = fixedClock.millis(),
                )
            val review =
                Review(
                    id = 10L,
                    entryId = 1L,
                    reviewedTextSnapshot = entry.body,
                    depth = ReviewDepth.STANDARD,
                    modelId = "gemini-3.5-flash-lite",
                    grammarBand = 7.0,
                    lexicalBand = 7.5,
                    corrections = emptyList(),
                    vocabularyUpgrades = emptyList(),
                    naturalRewrite = "Rewrite",
                    dailyFocus = "Focus",
                    createdAt = fixedClock.millis() + 1_000L,
                )
            val harness = Harness(entries = listOf(entry), reviews = listOf(review))

            val output = harness.coordinator.exportPlainTextDiary()

            assertTrue(output.contains("DailyDraft Diary Export"))
            assertTrue(output.contains("A peaceful morning walk."))
            assertTrue(output.contains("Grammar Band: 7.0 | Lexical Band: 7.5"))
        }

    private inner class Harness(
        initialSnapshot: BackupDatabaseSnapshot =
            BackupDatabaseSnapshot(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
        modelSettings: ReviewSettings = ReviewSettings(),
        reminderSettings: ReminderSettings = ReminderSettings(),
        throwOnReplace: Throwable? = null,
        entries: List<DiaryEntry> = emptyList(),
        reviews: List<Review> = emptyList(),
    ) {
        val store = FakeStore(initialSnapshot, throwOnReplace, entries, reviews)
        val modelRepo = FakeModelSettingsRepo(modelSettings)
        val reminderRepo = FakeReminderSettingsRepo(reminderSettings)
        val scheduler = RecordingScheduler()
        val degradedLogs = mutableListOf<String>()

        val coordinator =
            LocalBackupCoordinator(
                localBackupStore = store,
                modelSettingsRepository = modelRepo,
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
        private val entries: List<DiaryEntry>,
        private val reviews: List<Review>,
    ) : LocalBackupStore {
        var replaceCalls = 0

        override suspend fun readSnapshot(): BackupDatabaseSnapshot = snapshot

        override suspend fun replaceAll(document: LocalBackupDocument) {
            replaceCalls++
            throwOnReplace?.let { throw it }
            snapshot =
                BackupDatabaseSnapshot(
                    document.diaryEntries,
                    document.reviews,
                    document.vocabularyItems,
                    document.vocabularyUsages,
                    document.weeklyDigests,
                )
        }

        override suspend fun readEntriesAndReviews(): Pair<List<DiaryEntry>, List<Review>> = entries to reviews
    }

    private class FakeModelSettingsRepo(
        initial: ReviewSettings,
    ) : ModelSettingsRepository {
        private val flow = MutableStateFlow(initial)

        override fun observeSettings(): Flow<ReviewSettings> = flow

        override fun getSettings(): ReviewSettings = flow.value

        override fun saveSettings(
            standardModelId: String,
            deeperModelId: String,
        ): Result<ReviewSettings> {
            val updated = ReviewSettings(standardModelId, deeperModelId)
            flow.value = updated
            return Result.success(updated)
        }

        override fun resetToDefaults(): ReviewSettings {
            val defaults = ReviewSettings()
            flow.value = defaults
            return defaults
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
