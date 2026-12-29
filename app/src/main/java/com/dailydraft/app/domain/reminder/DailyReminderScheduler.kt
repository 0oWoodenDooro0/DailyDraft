package com.dailydraft.app.domain.reminder

import com.dailydraft.app.domain.model.ReminderSettings

interface DailyReminderScheduler {
    fun scheduleNext(settings: ReminderSettings)

    fun scheduleTomorrow(settings: ReminderSettings)

    fun cancel()
}
