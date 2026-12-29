package com.dailydraft.app.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import com.dailydraft.app.domain.text.TodayDraftSelector
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import java.time.Clock

@HiltWorker
class DailyReminderWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val reminderSettingsRepository: ReminderSettingsRepository,
        private val journalRepository: JournalRepository,
        private val notifier: DailyReminderNotifier,
        private val scheduler: DailyReminderScheduler,
        private val clock: Clock,
    ) : CoroutineWorker(appContext, workerParams) {
        override suspend fun doWork(): Result {
            val settings = reminderSettingsRepository.getReminderSettings()
            if (!settings.enabled) {
                return Result.success()
            }

            val (startOfTodayMillis, startOfTomorrowMillis) =
                TodayDraftSelector.dayBounds(
                    nowMillis = clock.millis(),
                    zoneId = clock.zone,
                )
            val wroteEntryToday =
                journalRepository.observeEntries().first().any { entry ->
                    entry.createdAt in startOfTodayMillis until startOfTomorrowMillis
                }

            if (!wroteEntryToday) {
                notifier.showDailyReminderNotification()
            }

            scheduler.scheduleTomorrow(settings)
            return Result.success()
        }

        companion object {
            const val UNIQUE_WORK_NAME: String = "daily_writing_reminder"
        }
    }
