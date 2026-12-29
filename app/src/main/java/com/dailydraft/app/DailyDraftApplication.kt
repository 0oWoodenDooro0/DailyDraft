package com.dailydraft.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.dailydraft.app.data.work.DailyReminderNotifier
import com.dailydraft.app.domain.reminder.DailyReminderScheduler
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DailyDraftApplication :
    Application(),
    Configuration.Provider {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var dailyReminderNotifier: DailyReminderNotifier

    @Inject
    lateinit var reminderSettingsRepository: ReminderSettingsRepository

    @Inject
    lateinit var dailyReminderScheduler: DailyReminderScheduler

    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setWorkerFactory(workerFactory)
                .build()

    override fun onCreate() {
        super.onCreate()
        dailyReminderNotifier.ensureChannel()
        val settings = reminderSettingsRepository.getReminderSettings()
        if (settings.enabled) {
            dailyReminderScheduler.scheduleNext(settings)
        }
    }
}
