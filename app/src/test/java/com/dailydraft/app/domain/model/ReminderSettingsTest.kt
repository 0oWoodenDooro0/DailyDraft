package com.dailydraft.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderSettingsTest {

    @Test
    fun defaultsToDisabledAt2100() {
        val defaults = ReminderSettings()
        assertFalse(defaults.enabled)
        assertEquals(21, defaults.hour)
        assertEquals(0, defaults.minute)
        assertEquals("21:00", defaults.formattedTime())
    }

    @Test
    fun formatsSingleDigitHourAndMinuteWithLeadingZeroes() {
        assertEquals("00:00", ReminderSettings(hour = 0, minute = 0).formattedTime())
        assertEquals("07:05", ReminderSettings(hour = 7, minute = 5).formattedTime())
        assertEquals("23:59", ReminderSettings(hour = 23, minute = 59).formattedTime())
    }

    @Test
    fun validatesInclusiveHourAndMinuteBounds() {
        assertTrue(ReminderSettings.isValidTime(0, 0))
        assertTrue(ReminderSettings.isValidTime(23, 59))
        assertTrue(ReminderSettings.isValidTime(12, 30))

        assertFalse(ReminderSettings.isValidTime(-1, 0))
        assertFalse(ReminderSettings.isValidTime(24, 0))
        assertFalse(ReminderSettings.isValidTime(12, -1))
        assertFalse(ReminderSettings.isValidTime(12, 60))
        assertFalse(ReminderSettings.isValidTime(99, 99))
    }
}
