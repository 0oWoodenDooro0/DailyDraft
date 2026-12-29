package com.dailydraft.app.domain.text

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewStatus
import java.time.Instant
import java.time.ZoneId

object TodayDraftSelector {
    fun dayBounds(
        nowMillis: Long,
        zoneId: ZoneId,
    ): Pair<Long, Long> {
        val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val startOfDayMillis = today.atStartOfDay(zoneId).toInstant().toEpochMilli()
        val endOfDayMillis =
            today
                .plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()
        return startOfDayMillis to endOfDayMillis
    }

    fun selectLatestDraft(
        entries: List<DiaryEntry>,
        nowMillis: Long,
        zoneId: ZoneId,
    ): DiaryEntry? {
        val (startOfDayMillis, endOfDayMillis) = dayBounds(nowMillis, zoneId)
        return entries
            .asSequence()
            .filter { entry ->
                entry.reviewStatus == ReviewStatus.DRAFT &&
                    entry.createdAt >= startOfDayMillis &&
                    entry.createdAt < endOfDayMillis
            }.maxWithOrNull(compareBy<DiaryEntry> { it.updatedAt }.thenBy { it.id })
    }
}
