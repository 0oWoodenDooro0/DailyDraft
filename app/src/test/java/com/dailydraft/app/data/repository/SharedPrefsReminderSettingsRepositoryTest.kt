package com.dailydraft.app.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.domain.model.ReminderSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SharedPrefsReminderSettingsRepositoryTest {
    private lateinit var prefs: SharedPreferences
    private lateinit var repository: SharedPrefsReminderSettingsRepository

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(SharedPrefsReminderSettingsRepository.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        repository = SharedPrefsReminderSettingsRepository(prefs)
    }

    @Test
    fun returnsDefaultsWhenUnconfigured() =
        runTest {
            val settings = repository.getReminderSettings()
            assertFalse(settings.enabled)
            assertEquals(21, settings.hour)
            assertEquals(0, settings.minute)
            assertEquals(settings, repository.observeReminderSettings().first())
        }

    @Test
    fun usesDedicatedPrefsFileSeparateFromEncryptedApiKeyStore() {
        assertFalse(SharedPrefsReminderSettingsRepository.PREFS_NAME == EncryptedApiKeyStore.PREFS_NAME)
        assertEquals("dailydraft_reminder_settings", SharedPrefsReminderSettingsRepository.PREFS_NAME)
    }

    @Test
    fun persistsReminderSettingsAcrossInstancesAndEmitsUpdates() =
        runTest {
            val updated = ReminderSettings(enabled = true, hour = 8, minute = 30)
            repository.saveReminderSettings(updated)

            assertEquals(updated, repository.getReminderSettings())
            assertEquals(updated, repository.observeReminderSettings().first())

            val reloaded = SharedPrefsReminderSettingsRepository(prefs).getReminderSettings()
            assertEquals(updated, reloaded)
        }

    @Test
    fun rejectsOutOfRangeHourAndMinuteWithoutOverwritingSavedSettings() {
        val initial = ReminderSettings(enabled = true, hour = 20, minute = 15)
        repository.saveReminderSettings(initial)

        val invalidValues =
            listOf(
                ReminderSettings(enabled = true, hour = -1, minute = 0),
                ReminderSettings(enabled = true, hour = 24, minute = 0),
                ReminderSettings(enabled = true, hour = 10, minute = -1),
                ReminderSettings(enabled = true, hour = 10, minute = 60),
            )

        invalidValues.forEach { invalid ->
            assertThrows(IllegalArgumentException::class.java) {
                repository.saveReminderSettings(invalid)
            }
        }

        assertEquals(initial, repository.getReminderSettings())
    }

    @Test
    fun fallsBackToDefaultsWhenPersistedPrefsAreCorrupted() {
        prefs
            .edit()
            .putBoolean(SharedPrefsReminderSettingsRepository.KEY_ENABLED, true)
            .putInt(SharedPrefsReminderSettingsRepository.KEY_HOUR, 42)
            .putInt(SharedPrefsReminderSettingsRepository.KEY_MINUTE, -5)
            .commit()

        val settings = SharedPrefsReminderSettingsRepository(prefs).getReminderSettings()
        assertEquals(ReminderSettings(enabled = true, hour = 21, minute = 0), settings)

        prefs
            .edit()
            .clear()
            .putString(SharedPrefsReminderSettingsRepository.KEY_ENABLED, "not-a-boolean")
            .putString(SharedPrefsReminderSettingsRepository.KEY_HOUR, "not-an-int")
            .putString(SharedPrefsReminderSettingsRepository.KEY_MINUTE, "not-an-int")
            .commit()

        val recovered = SharedPrefsReminderSettingsRepository(prefs).getReminderSettings()
        assertEquals(ReminderSettings(), recovered)
    }
}
