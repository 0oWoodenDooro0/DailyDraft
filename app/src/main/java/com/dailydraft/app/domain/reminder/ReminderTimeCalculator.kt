package com.dailydraft.app.domain.reminder

import com.dailydraft.app.domain.model.ReminderSettings
import java.time.Duration
import java.time.ZonedDateTime

object ReminderTimeCalculator {
    fun computeInitialDelayMillis(
        now: ZonedDateTime,
        hour: Int,
        minute: Int,
    ): Long {
        requireValidTime(hour, minute)
        val todayTarget = now.toLocalDate().atTime(hour, minute).atZone(now.zone)
        val target =
            if (todayTarget.toInstant().isAfter(now.toInstant())) {
                todayTarget
            } else {
                now
                    .toLocalDate()
                    .plusDays(1)
                    .atTime(hour, minute)
                    .atZone(now.zone)
            }
        return Duration.between(now.toInstant(), target.toInstant()).toMillis()
    }

    fun computeNextDayDelayMillis(
        now: ZonedDateTime,
        hour: Int,
        minute: Int,
    ): Long {
        requireValidTime(hour, minute)
        val tomorrowTarget =
            now
                .toLocalDate()
                .plusDays(1)
                .atTime(hour, minute)
                .atZone(now.zone)
        return Duration.between(now.toInstant(), tomorrowTarget.toInstant()).toMillis()
    }

    private fun requireValidTime(
        hour: Int,
        minute: Int,
    ) {
        require(ReminderSettings.isValidTime(hour, minute)) {
            "Reminder time out of range: hour=$hour, minute=$minute. Expected hour in 0..23 and minute in 0..59."
        }
    }
}
