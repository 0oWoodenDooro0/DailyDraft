package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ModelSettingsRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import kotlinx.coroutines.CancellationException
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates local backup export, pre-restore validation, atomic Replace-All restore,
 * and plain-text diary export without ever accessing `ApiKeyStore` (ADR-0004).
 */
@Singleton
class LocalBackupCoordinator
    @Inject
    constructor(
        private val localBackupStore: LocalBackupStore,
        private val modelSettingsRepository: ModelSettingsRepository,
        private val reminderSettingsRepository: ReminderSettingsRepository,
        private val dailyReminderScheduler: DailyReminderScheduler,
        private val degradedEventLogger: DegradedEventLogger,
        private val clock: Clock,
        private val zoneId: ZoneId,
    ) {
        fun suggestedBackupFileName(): String = "dailydraft-backup-${todayDateString()}.json"

        fun suggestedDiaryTextFileName(): String = "dailydraft-diary-${todayDateString()}.txt"

        suspend fun exportBackupJson(): String {
            val snapshot = localBackupStore.readSnapshot()
            val modelSettings = modelSettingsRepository.getSettings()
            val reminderSettings = reminderSettingsRepository.getReminderSettings()
            val document =
                LocalBackupDocument(
                    schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                    exportedAtMillis = clock.millis(),
                    diaryEntries = snapshot.diaryEntries,
                    reviews = snapshot.reviews,
                    vocabularyItems = snapshot.vocabularyItems,
                    vocabularyUsages = snapshot.vocabularyUsages,
                    weeklyDigests = snapshot.weeklyDigests,
                    settings =
                        BackupSettings(
                            standardModelId = modelSettings.standardModelId,
                            deeperModelId = modelSettings.deeperModelId,
                            reminderEnabled = reminderSettings.enabled,
                            reminderHour = reminderSettings.hour,
                            reminderMinute = reminderSettings.minute,
                        ),
                )
            return LocalBackupValidator.encode(document)
        }

        fun prepareRestore(jsonText: String): BackupParseResult = LocalBackupValidator.parseAndValidate(jsonText)

        suspend fun confirmRestore(document: LocalBackupDocument): RestoreOutcome {
            val summary =
                when (val validation = LocalBackupValidator.validate(document)) {
                    is BackupValidationResult.Valid -> validation.summary
                    is BackupValidationResult.Invalid -> return RestoreOutcome.InvalidBackup(validation.reason)
                }

            replaceLocalData(document)?.let { return it }
            applyRestoredSettings(document.settings)?.let { return it }
            return RestoreOutcome.Success(summary)
        }

        // Intentional DB fault-isolation boundary: CancellationException is rethrown and fatal Errors
        // propagate, while storage failures log a non-secret DEGRADED event and return Failure.
        @Suppress("TooGenericExceptionCaught")
        private suspend fun replaceLocalData(document: LocalBackupDocument): RestoreOutcome.Failure? =
            try {
                localBackupStore.replaceAll(document)
                null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=\"DEGRADED\" event=\"backup_restore_db_failed\" cause=\"${e::class.simpleName}\"",
                )
                RestoreOutcome.Failure("Restore failed and existing local data was kept intact.")
            }

        // Intentional settings/scheduler fault-isolation boundary: CancellationException is rethrown and
        // fatal Errors propagate, while post-DB settings failures log DEGRADED and return Failure.
        @Suppress("TooGenericExceptionCaught")
        private fun applyRestoredSettings(restoredSettings: BackupSettings): RestoreOutcome.Failure? =
            try {
                val modelResult =
                    modelSettingsRepository.saveSettings(
                        standardModelId = restoredSettings.standardModelId,
                        deeperModelId = restoredSettings.deeperModelId,
                    )
                if (modelResult.isFailure) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" event=\"backup_restore_model_settings_failed\"",
                    )
                    RestoreOutcome.Failure(
                        "Local data was restored, but model settings could not be applied.",
                    )
                } else {
                    val reminderSettings =
                        ReminderSettings(
                            enabled = restoredSettings.reminderEnabled,
                            hour = restoredSettings.reminderHour,
                            minute = restoredSettings.reminderMinute,
                        )
                    reminderSettingsRepository.saveReminderSettings(reminderSettings)
                    if (reminderSettings.enabled) {
                        dailyReminderScheduler.scheduleNext(reminderSettings)
                    } else {
                        dailyReminderScheduler.cancel()
                    }
                    null
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=\"DEGRADED\" event=\"backup_restore_settings_failed\" cause=\"${e::class.simpleName}\"",
                )
                RestoreOutcome.Failure(
                    "Local data was restored, but settings or reminder schedule could not be updated.",
                )
            }

        suspend fun exportPlainTextDiary(): String {
            val (entries, reviews) = localBackupStore.readEntriesAndReviews()
            return PlainTextDiaryExporter.format(
                entries = entries,
                reviews = reviews,
                zoneId = zoneId,
                exportedAtMillis = clock.millis(),
            )
        }

        private fun todayDateString(): String =
            Instant
                .ofEpochMilli(clock.millis())
                .atZone(zoneId)
                .toLocalDate()
                .format(fileDateFormatter)

        companion object {
            private const val LOG_TAG = "LocalBackupCoordinator"
            private val fileDateFormatter: DateTimeFormatter =
                DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
        }
    }
