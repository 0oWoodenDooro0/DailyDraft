package com.dailydraft.app.data.repository

import android.content.SharedPreferences
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.repository.ReminderSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SharedPrefsReminderSettingsRepository(
    private val preferences: SharedPreferences,
) : ReminderSettingsRepository {
    private val settingsFlow = MutableStateFlow(readSettings())

    override fun observeReminderSettings(): Flow<ReminderSettings> = settingsFlow.asStateFlow()

    override fun getReminderSettings(): ReminderSettings = readSettings()

    override fun saveReminderSettings(settings: ReminderSettings) {
        require(ReminderSettings.isValidTime(settings.hour, settings.minute)) {
            "Reminder time out of range: hour=${settings.hour}, minute=${settings.minute}. Expected hour in 0..23 and minute in 0..59."
        }

        val saved =
            preferences
                .edit()
                .putBoolean(KEY_ENABLED, settings.enabled)
                .putInt(KEY_HOUR, settings.hour)
                .putInt(KEY_MINUTE, settings.minute)
                .commit()
        if (!saved) {
            throw IllegalStateException("Failed to persist reminder settings.")
        }

        settingsFlow.value = settings
    }

    private fun readSettings(): ReminderSettings {
        val enabled =
            try {
                preferences.getBoolean(KEY_ENABLED, false)
            } catch (_: ClassCastException) {
                false
            }
        val hour =
            try {
                preferences
                    .getInt(KEY_HOUR, ReminderSettings.DEFAULT_HOUR)
                    .takeIf { it in 0..23 }
                    ?: ReminderSettings.DEFAULT_HOUR
            } catch (_: ClassCastException) {
                ReminderSettings.DEFAULT_HOUR
            }
        val minute =
            try {
                preferences
                    .getInt(KEY_MINUTE, ReminderSettings.DEFAULT_MINUTE)
                    .takeIf { it in 0..59 }
                    ?: ReminderSettings.DEFAULT_MINUTE
            } catch (_: ClassCastException) {
                ReminderSettings.DEFAULT_MINUTE
            }
        return ReminderSettings(
            enabled = enabled,
            hour = hour,
            minute = minute,
        )
    }

    companion object {
        const val PREFS_NAME = "dailydraft_reminder_settings"
        const val KEY_ENABLED = "reminder_enabled"
        const val KEY_HOUR = "reminder_hour"
        const val KEY_MINUTE = "reminder_minute"
    }
}
