package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.QuizSettingsRepository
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
 * Coordinates Local Backup v3 export, pre-restore validation (v2 and v3), atomic Replace-All restore,
 * and reminder rescheduling without ever accessing `ApiKeyStore` (ADR-0004, ADR-0005, ADR-0007).
 */
@Singleton
class LocalBackupCoordinator
    @Inject
    constructor(
        private val localBackupStore: LocalBackupStore,
        private val quizSettingsRepository: QuizSettingsRepository,
        private val reminderSettingsRepository: ReminderSettingsRepository,
        private val dailyReminderScheduler: DailyReminderScheduler,
        private val degradedEventLogger: DegradedEventLogger,
        private val clock: Clock,
        private val zoneId: ZoneId,
    ) {
        fun suggestedBackupFileName(): String = "dailydraft-backup-${todayDateString()}.json"

        suspend fun exportBackupJson(): String {
            val snapshot = localBackupStore.readSnapshot()
            val quizSettings = quizSettingsRepository.getQuizSettings()
            val reminderSettings = reminderSettingsRepository.getReminderSettings()
            val document =
                LocalBackupDocument(
                    schemaVersion = LocalBackupDocument.CURRENT_SCHEMA_VERSION,
                    exportedAtMillis = clock.millis(),
                    dailyQuizzes = snapshot.dailyQuizzes,
                    vocabularyEntries = snapshot.vocabularyEntries,
                    categoryDifficulties = snapshot.categoryDifficulties,
                    quizSettings =
                        BackupQuizSettings(
                            targetBand = quizSettings.targetBand.name,
                            quizGeneratorModelId = quizSettings.quizGeneratorModelId,
                            translationEvaluatorModelId = quizSettings.translationEvaluatorModelId,
                        ),
                    reminderSettings =
                        BackupReminderSettings(
                            enabled = reminderSettings.enabled,
                            hour = reminderSettings.hour,
                            minute = reminderSettings.minute,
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
            applyRestoredSettings(document.quizSettings, document.reminderSettings)?.let { return it }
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
                    "status=\"DEGRADED\" event=\"backup_restore_db_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                )
                RestoreOutcome.Failure("Restore failed and existing local data was kept intact.")
            }

        // Intentional settings/scheduler fault-isolation boundary: CancellationException is rethrown and
        // fatal Errors propagate, while post-DB settings failures log DEGRADED and return Failure.
        @Suppress("TooGenericExceptionCaught")
        private fun applyRestoredSettings(
            restoredQuizSettings: BackupQuizSettings,
            restoredReminderSettings: BackupReminderSettings,
        ): RestoreOutcome.Failure? =
            try {
                val targetBand = TargetBand.valueOf(restoredQuizSettings.targetBand)
                quizSettingsRepository.saveQuizSettings(
                    QuizSettings(
                        targetBand = targetBand,
                        quizGeneratorModelId = restoredQuizSettings.quizGeneratorModelId,
                        translationEvaluatorModelId = restoredQuizSettings.translationEvaluatorModelId,
                    ),
                )
                val reminderSettings =
                    ReminderSettings(
                        enabled = restoredReminderSettings.enabled,
                        hour = restoredReminderSettings.hour,
                        minute = restoredReminderSettings.minute,
                    )
                reminderSettingsRepository.saveReminderSettings(reminderSettings)
                if (reminderSettings.enabled) {
                    dailyReminderScheduler.scheduleNext(reminderSettings)
                } else {
                    dailyReminderScheduler.cancel()
                }
                null
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=\"DEGRADED\" event=\"backup_restore_settings_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                )
                RestoreOutcome.Failure(
                    "Local quiz data was restored, but settings or reminder schedule could not be updated.",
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
