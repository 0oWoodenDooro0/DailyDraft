package com.dailydraft.app.domain.journal

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DiaryEntryFilterTest {
    private val zone = ZoneId.of("America/New_York")

    private fun entry(
        id: Long,
        body: String,
        status: ReviewStatus = ReviewStatus.DRAFT,
        createdAt: Long,
    ) = DiaryEntry(
        id = id,
        body = body,
        wordCount = body.split(" ").size,
        reviewStatus = status,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun millis(
        date: LocalDate,
        hour: Int = 12,
    ): Long =
        date
            .atTime(hour, 0)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    private val today = LocalDate.of(2026, 3, 18)
    private val now = millis(today, 15)

    // 1. Case-insensitive keyword search, whitespace trimming, blank = unfiltered.

    @Test
    fun blankQueryIsUnfiltered() {
        val entries = listOf(entry(1, "Hello world", createdAt = now))
        assertEquals(
            entries,
            DiaryEntryFilter.apply(entries, JournalFilter(query = "   "), now, zone),
        )
        assertEquals(
            entries,
            DiaryEntryFilter.apply(entries, JournalFilter(), now, zone),
        )
    }

    @Test
    fun keywordSearchIsCaseInsensitiveAndTrimsQuery() {
        val entries =
            listOf(
                entry(1, "IELTS TASK one practice", createdAt = now),
                entry(2, "ielts task 2 essay", createdAt = now),
                entry(3, "unrelated vocabulary", createdAt = now),
            )
        val result =
            DiaryEntryFilter.apply(
                entries,
                JournalFilter(query = "  iElTS tAsK  "),
                now,
                zone,
            )
        assertEquals(listOf(1L, 2L), result.map { it.id })
    }

    // 2. Status + date presets compose with keyword search.

    @Test
    fun statusFilterExcludesNonMatchingStatuses() {
        val entries =
            listOf(
                entry(1, "a", ReviewStatus.DRAFT, now),
                entry(2, "b", ReviewStatus.PENDING_REVIEW, now),
                entry(3, "c", ReviewStatus.REVIEWED, now),
                entry(4, "d", ReviewStatus.REVIEW_FAILED, now),
            )
        val result =
            DiaryEntryFilter.apply(
                entries,
                JournalFilter(status = ReviewStatus.PENDING_REVIEW),
                now,
                zone,
            )
        assertEquals(listOf(2L), result.map { it.id })
    }

    @Test
    fun allDateRangeKeepsEverythingRegardlessOfAge() {
        val entries =
            listOf(
                entry(1, "old", createdAt = millis(today.minusYears(2))),
                entry(2, "new", createdAt = now),
            )
        val result = DiaryEntryFilter.apply(entries, JournalFilter(), now, zone)
        assertEquals(listOf(1L, 2L), result.map { it.id })
    }

    @Test
    fun last7DaysUsesLocalCalendarBoundariesInclusiveOfToday() {
        val window = DiaryEntryFilter.dateWindow(JournalDateRange.LAST_7_DAYS, now, zone)
        assertEquals(
            today
                .minusDays(6)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli(),
            window!!.first,
        )
        assertEquals(
            today
                .plusDays(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli(),
            window.second,
        )

        val entries =
            listOf(
                entry(
                    1,
                    "boundary day",
                    createdAt =
                        today
                            .minusDays(6)
                            .atStartOfDay(zone)
                            .toInstant()
                            .toEpochMilli(),
                ),
                entry(
                    2,
                    "just outside",
                    createdAt =
                        today
                            .minusDays(7)
                            .atStartOfDay(zone)
                            .toInstant()
                            .toEpochMilli(),
                ),
                entry(
                    3,
                    "tomorrow-ish",
                    createdAt =
                        today
                            .atTime(23, 59)
                            .atZone(zone)
                            .toInstant()
                            .toEpochMilli(),
                ),
            )
        val result =
            DiaryEntryFilter.apply(
                entries,
                JournalFilter(dateRange = JournalDateRange.LAST_7_DAYS),
                now,
                zone,
            )
        assertEquals(listOf(1L, 3L), result.map { it.id })
    }

    @Test
    fun last30DaysWindowStartsTwentyNineDaysBack() {
        val window = DiaryEntryFilter.dateWindow(JournalDateRange.LAST_30_DAYS, now, zone)
        assertEquals(
            today
                .minusDays(29)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli(),
            window!!.first,
        )
        val excluded =
            entry(
                1,
                "day 30",
                createdAt =
                    today
                        .minusDays(30)
                        .atStartOfDay(zone)
                        .toInstant()
                        .toEpochMilli(),
            )
        val included =
            entry(
                2,
                "day 29",
                createdAt =
                    today
                        .minusDays(29)
                        .atStartOfDay(zone)
                        .toInstant()
                        .toEpochMilli(),
            )
        val result =
            DiaryEntryFilter.apply(
                listOf(excluded, included),
                JournalFilter(dateRange = JournalDateRange.LAST_30_DAYS),
                now,
                zone,
            )
        assertEquals(listOf(2L), result.map { it.id })
    }

    @Test
    fun thisMonthSpansFromFirstOfLocalMonthThroughToday() {
        val window = DiaryEntryFilter.dateWindow(JournalDateRange.THIS_MONTH, now, zone)
        assertEquals(
            today
                .withDayOfMonth(1)
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli(),
            window!!.first,
        )
        val lastMonth =
            entry(
                1,
                "feb",
                createdAt =
                    today
                        .minusMonths(1)
                        .atStartOfDay(zone)
                        .toInstant()
                        .toEpochMilli(),
            )
        val firstOfMarch =
            entry(
                2,
                "mar 1",
                createdAt =
                    today
                        .withDayOfMonth(1)
                        .atStartOfDay(zone)
                        .toInstant()
                        .toEpochMilli(),
            )
        val result =
            DiaryEntryFilter.apply(
                listOf(lastMonth, firstOfMarch),
                JournalFilter(dateRange = JournalDateRange.THIS_MONTH),
                now,
                zone,
            )
        assertEquals(listOf(2L), result.map { it.id })
    }

    @Test
    fun filtersComposeTogether() {
        val entries =
            listOf(
                entry(1, "ielts essay plan", ReviewStatus.DRAFT, now),
                entry(2, "IELTS Essay", ReviewStatus.REVIEWED, now),
                entry(3, "ielts essay", ReviewStatus.DRAFT, millis(today.minusDays(10))),
                entry(4, "grammar notes", ReviewStatus.DRAFT, now),
            )
        val result =
            DiaryEntryFilter.apply(
                entries,
                JournalFilter(
                    query = "ielts",
                    status = ReviewStatus.DRAFT,
                    dateRange = JournalDateRange.LAST_7_DAYS,
                ),
                now,
                zone,
            )
        assertEquals(listOf(1L), result.map { it.id })
    }

    // 3. Negative boundary checks + isActive semantics.

    @Test
    fun entriesOutsideWindowOrWithNonMatchingStatusAreExcluded() {
        val entries =
            listOf(
                entry(1, "match", ReviewStatus.DRAFT, now),
                entry(2, "match wrong status", ReviewStatus.REVIEWED, now),
                entry(3, "match too old", ReviewStatus.DRAFT, millis(today.minusDays(30))),
                entry(4, "no keyword", ReviewStatus.DRAFT, now),
            )
        val result =
            DiaryEntryFilter.apply(
                entries,
                JournalFilter(
                    query = "match",
                    status = ReviewStatus.DRAFT,
                    dateRange = JournalDateRange.LAST_7_DAYS,
                ),
                now,
                zone,
            )
        assertEquals(listOf(1L), result.map { it.id })
        assertFalse(result.any { it.id == 2L || it.id == 3L || it.id == 4L })
    }

    @Test
    fun isActiveReflectsAnyActiveDimension() {
        assertFalse(JournalFilter().isActive)
        assertFalse(JournalFilter(query = "  ").isActive)
        assertTrue(JournalFilter(query = "x").isActive)
        assertTrue(JournalFilter(status = ReviewStatus.DRAFT).isActive)
        assertTrue(JournalFilter(dateRange = JournalDateRange.THIS_MONTH).isActive)
        assertNull(DiaryEntryFilter.dateWindow(JournalDateRange.ALL, now, zone))
    }
}
