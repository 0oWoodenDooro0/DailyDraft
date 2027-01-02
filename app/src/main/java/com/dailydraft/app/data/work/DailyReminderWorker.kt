package com.dailydraft.app.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Clock
import java.time.LocalDate

@HiltWorker
class DailyReminderWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val reminderSettingsRepository: ReminderSettingsRepository,
        private val dailyQuizRepository: DailyQuizRepository,
        private val notifier: DailyReminderNotifier,
        private val scheduler: DailyReminderScheduler,
        private val clock: Clock,
    ) : CoroutineWorker(appContext, workerParams) {
        override suspend fun doWork(): Result {
            val settings = reminderSettingsRepository.getReminderSettings()
            if (!settings.enabled) {
                return Result.success()
            }

            val todayDateKey = LocalDate.now(clock).toString()
            val completedToday = dailyQuizRepository.getByDate(todayDateKey)?.isCompleted == true

            if (!completedToday) {
                notifier.showDailyReminderNotification()
            }

            scheduler.scheduleTomorrow(settings)
            return Result.success()
        }

        companion object {
            const val UNIQUE_WORK_NAME: String = "daily_writing_reminder"
        }
    }
