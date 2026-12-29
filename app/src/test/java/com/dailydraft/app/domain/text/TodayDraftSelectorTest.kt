package com.dailydraft.app.domain.text

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TodayDraftSelectorTest {
    private val zone = ZoneId.of("Asia/Taipei")

    private fun epochAt(
        date: LocalDate,
        hour: Int,
        minute: Int = 0,
    ): Long =
        date
            .atTime(hour, minute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

    @Test
    fun selectsLatestUnsubmittedDraftCreatedToday() {
        val today = LocalDate.of(2026, 12, 27)
        val entries =
            listOf(
                DiaryEntry(
                    id = 1,
                    body = "Yesterday",
                    wordCount = 1,
                    reviewStatus = ReviewStatus.DRAFT,
                    createdAt = epochAt(today.minusDays(1), 23, 59),
                    updatedAt = epochAt(today, 9, 0),
                ),
                DiaryEntry(
                    id = 2,
                    body = "Today reviewed",
                    wordCount = 2,
                    reviewStatus = ReviewStatus.REVIEWED,
                    createdAt = epochAt(today, 10, 0),
                    updatedAt = epochAt(today, 11, 0),
                ),
                DiaryEntry(
                    id = 3,
                    body = "Today older draft",
                    wordCount = 3,
                    reviewStatus = ReviewStatus.DRAFT,
                    createdAt = epochAt(today, 8, 0),
                    updatedAt = epochAt(today, 8, 30),
                ),
                DiaryEntry(
                    id = 4,
                    body = "Today newer draft",
                    wordCount = 3,
                    reviewStatus = ReviewStatus.DRAFT,
                    createdAt = epochAt(today, 9, 0),
                    updatedAt = epochAt(today, 9, 45),
                ),
            )

        val selected = TodayDraftSelector.selectLatestDraft(entries, epochAt(today, 15, 0), zone)
        assertEquals(4L, selected?.id)
    }

    @Test
    fun returnsNullWhenOnlyYesterdayOrSubmittedEntriesExist() {
        val today = LocalDate.of(2026, 12, 27)
        val entries =
            listOf(
                DiaryEntry(
                    id = 1,
                    body = "Yesterday draft",
                    wordCount = 2,
                    reviewStatus = ReviewStatus.DRAFT,
                    createdAt = epochAt(today.minusDays(1), 23, 59),
                    updatedAt = epochAt(today.minusDays(1), 23, 59),
                ),
                DiaryEntry(
                    id = 2,
                    body = "Today pending",
                    wordCount = 2,
                    reviewStatus = ReviewStatus.PENDING_REVIEW,
                    createdAt = epochAt(today, 7, 0),
                    updatedAt = epochAt(today, 7, 5),
                ),
            )

        assertNull(TodayDraftSelector.selectLatestDraft(entries, epochAt(today, 12, 0), zone))
    }
}
