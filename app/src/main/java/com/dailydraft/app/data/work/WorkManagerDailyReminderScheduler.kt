package com.dailydraft.app.data.work

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.reminder.ReminderTimeCalculator
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Clock
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class WorkManagerDailyReminderScheduler
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val clock: Clock,
    ) : DailyReminderScheduler {
        override fun scheduleNext(settings: ReminderSettings) {
            if (!settings.enabled) {
                cancel()
                return
            }
            val delayMillis =
                ReminderTimeCalculator.computeInitialDelayMillis(
                    now = ZonedDateTime.now(clock),
                    hour = settings.hour,
                    minute = settings.minute,
                )
            enqueueWithDelay(delayMillis)
        }

        override fun scheduleTomorrow(settings: ReminderSettings) {
            if (!settings.enabled) {
                cancel()
                return
            }
            val delayMillis =
                ReminderTimeCalculator.computeNextDayDelayMillis(
                    now = ZonedDateTime.now(clock),
                    hour = settings.hour,
                    minute = settings.minute,
                )
            enqueueWithDelay(delayMillis)
        }

        override fun cancel() {
            WorkManager.getInstance(context).cancelUniqueWork(DailyReminderWorker.UNIQUE_WORK_NAME)
        }

        private fun enqueueWithDelay(delayMillis: Long) {
            val request =
                OneTimeWorkRequestBuilder<DailyReminderWorker>()
                    .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                    .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                DailyReminderWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request,
            )
        }
    }
