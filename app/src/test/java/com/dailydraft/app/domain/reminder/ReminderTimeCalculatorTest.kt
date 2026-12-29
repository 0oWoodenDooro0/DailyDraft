package com.dailydraft.app.domain.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTimeCalculatorTest {

    private val utc = ZoneId.of("UTC")
    private val newYork = ZoneId.of("America/New_York")
    private val taipei = ZoneId.of("Asia/Taipei")

    @Test
    fun schedulesTodayWhenTargetTimeIsStrictlyInFuture() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(20, 30, 0), taipei)

        val delayMillis = ReminderTimeCalculator.computeInitialDelayMillis(now, hour = 21, minute = 0)

        assertEquals(Duration.ofMinutes(30).toMillis(), delayMillis)
    }

    @Test
    fun schedulesTodayWhenTargetTimeIsHalfSecondInFuture() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(20, 59, 59, 500_000_000), utc)

        val delayMillis = ReminderTimeCalculator.computeInitialDelayMillis(now, hour = 21, minute = 0)

        assertEquals(500L, delayMillis)
    }

    @Test
    fun schedulesTomorrowWhenTargetTimeEqualsNow() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(21, 0, 0), utc)

        val delayMillis = ReminderTimeCalculator.computeInitialDelayMillis(now, hour = 21, minute = 0)

        assertEquals(Duration.ofHours(24).toMillis(), delayMillis)
    }

    @Test
    fun schedulesTomorrowWhenTargetTimeHasAlreadyPassedToday() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(21, 15, 0), taipei)

        val delayMillis = ReminderTimeCalculator.computeInitialDelayMillis(now, hour = 21, minute = 0)

        assertEquals(Duration.ofHours(23).plusMinutes(45).toMillis(), delayMillis)
    }

    @Test
    fun handlesMidnightBoundaryCorrectly() {
        val justBeforeMidnight = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(23, 59, 0), utc)
        assertEquals(
            Duration.ofMinutes(1).toMillis(),
            ReminderTimeCalculator.computeInitialDelayMillis(justBeforeMidnight, hour = 0, minute = 0),
        )

        val exactMidnight = ZonedDateTime.of(LocalDate.of(2026, 12, 30), LocalTime.of(0, 0, 0), utc)
        assertEquals(
            Duration.ofHours(24).toMillis(),
            ReminderTimeCalculator.computeInitialDelayMillis(exactMidnight, hour = 0, minute = 0),
        )
    }

    @Test
    fun respectsDstSpringForwardTwentyThreeHourDay() {
        // America/New_York springs forward on 2026-03-08 at 02:00 -> 03:00
        val beforeSpringForward = ZonedDateTime.of(LocalDate.of(2026, 3, 7), LocalTime.of(21, 0, 0), newYork)

        val delayMillis = ReminderTimeCalculator.computeInitialDelayMillis(beforeSpringForward, hour = 21, minute = 0)

        assertEquals(Duration.ofHours(23).toMillis(), delayMillis)
    }

    @Test
    fun respectsDstFallBackTwentyFiveHourDay() {
        // America/New_York falls back on 2026-11-01 at 02:00 -> 01:00
        val beforeFallBack = ZonedDateTime.of(LocalDate.of(2026, 10, 31), LocalTime.of(21, 0, 0), newYork)

        val delayMillis = ReminderTimeCalculator.computeInitialDelayMillis(beforeFallBack, hour = 21, minute = 0)

        assertEquals(Duration.ofHours(25).toMillis(), delayMillis)
    }

    @Test
    fun computeNextDayDelayAlwaysTargetsTomorrowEvenWhenTodayTargetIsFuture() {
        val morning = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(9, 0, 0), utc)

        val delayMillis = ReminderTimeCalculator.computeNextDayDelayMillis(morning, hour = 21, minute = 0)

        assertEquals(Duration.ofHours(36).toMillis(), delayMillis)
    }

    @Test
    fun rejectsOutOfRangeHourOrMinute() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 12, 29), LocalTime.of(12, 0, 0), utc)

        assertThrows(IllegalArgumentException::class.java) {
            ReminderTimeCalculator.computeInitialDelayMillis(now, hour = 24, minute = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReminderTimeCalculator.computeInitialDelayMillis(now, hour = -1, minute = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReminderTimeCalculator.computeNextDayDelayMillis(now, hour = 21, minute = 60)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ReminderTimeCalculator.computeNextDayDelayMillis(now, hour = 21, minute = -1)
        }
    }
}
