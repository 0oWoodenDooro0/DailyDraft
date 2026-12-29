package com.dailydraft.app.domain.model

import java.util.Locale

data class ReminderSettings(
    val enabled: Boolean = false,
    val hour: Int = DEFAULT_HOUR,
    val minute: Int = DEFAULT_MINUTE,
) {
    fun formattedTime(): String = formatTime(hour, minute)

    companion object {
        const val DEFAULT_HOUR: Int = 21
        const val DEFAULT_MINUTE: Int = 0

        fun isValidTime(
            hour: Int,
            minute: Int,
        ): Boolean = hour in 0..23 && minute in 0..59

        fun formatTime(
            hour: Int,
            minute: Int,
        ): String = String.format(Locale.US, "%02d:%02d", hour, minute)
    }
}
