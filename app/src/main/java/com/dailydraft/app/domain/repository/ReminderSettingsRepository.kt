package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.ReminderSettings
import kotlinx.coroutines.flow.Flow

interface ReminderSettingsRepository {
    fun observeReminderSettings(): Flow<ReminderSettings>

    fun getReminderSettings(): ReminderSettings

    /**
     * Persists [settings] for the daily writing reminder.
     *
     * @throws IllegalArgumentException if `settings.hour` is outside `0..23`
     * or `settings.minute` is outside `0..59`.
     */
    fun saveReminderSettings(settings: ReminderSettings)
}
