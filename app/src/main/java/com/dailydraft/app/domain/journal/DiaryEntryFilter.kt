package com.dailydraft.app.domain.journal

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewStatus
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class JournalDateRange {
    ALL,
    LAST_7_DAYS,
    LAST_30_DAYS,
    THIS_MONTH,
    ;

    companion object {
        val options: List<JournalDateRange> = entries

        fun labelOf(range: JournalDateRange): String =
            when (range) {
                JournalDateRange.ALL -> "All"
                JournalDateRange.LAST_7_DAYS -> "Last 7 days"
                JournalDateRange.LAST_30_DAYS -> "Last 30 days"
                JournalDateRange.THIS_MONTH -> "This month"
            }
    }
}

/**
 * Pure Kotlin composable filter for [DiaryEntry] history.
 *
 * Keyword search is case-insensitive on [DiaryEntry.body], surrounding whitespace is
 * trimmed, and a blank query is treated as unfiltered. Date presets use local calendar
 * day boundaries derived from the injected `nowMillis`/`zoneId` (production supplies
 * `Clock.systemDefaultZone()` via Hilt so tests stay deterministic).
 */
data class JournalFilter(
    val query: String = "",
    val status: ReviewStatus? = null,
    val dateRange: JournalDateRange = JournalDateRange.ALL,
) {
    val isActive: Boolean
        get() = query.isNotBlank() || status != null || dateRange != JournalDateRange.ALL

    companion object {
        val Empty = JournalFilter()
    }
}

object DiaryEntryFilter {
    fun apply(
        entries: List<DiaryEntry>,
        filter: JournalFilter,
        nowMillis: Long,
        zoneId: ZoneId,
    ): List<DiaryEntry> {
        if (!filter.isActive) return entries
        val window = dateWindow(filter.dateRange, nowMillis, zoneId)
        return entries.filter { entry -> matches(entry, filter, window) }
    }

    fun matches(
        entry: DiaryEntry,
        filter: JournalFilter,
        window: Pair<Long, Long>?,
    ): Boolean {
        if (filter.status != null && entry.reviewStatus != filter.status) return false
        if (window != null &&
            (entry.createdAt < window.first || entry.createdAt >= window.second)
        ) {
            return false
        }
        val trimmedQuery = filter.query.trim()
        if (trimmedQuery.isNotEmpty() &&
            !entry.body.contains(trimmedQuery, ignoreCase = true)
        ) {
            return false
        }
        return true
    }

    /**
     * Inclusive local-calendar start (millis) / exclusive end (millis) for a date
     * preset, or null for [JournalDateRange.ALL]. Windows always include "today".
     */
    fun dateWindow(
        range: JournalDateRange,
        nowMillis: Long,
        zoneId: ZoneId,
    ): Pair<Long, Long>? {
        if (range == JournalDateRange.ALL) return null
        val today: LocalDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val start: LocalDate =
            when (range) {
                JournalDateRange.LAST_7_DAYS -> today.minusDays(6)
                JournalDateRange.LAST_30_DAYS -> today.minusDays(29)
                JournalDateRange.THIS_MONTH -> today.withDayOfMonth(1)
                JournalDateRange.ALL -> return null
            }
        return start.atStartOfDay(zoneId).toInstant().toEpochMilli() to
            today
                .plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
    }
}
