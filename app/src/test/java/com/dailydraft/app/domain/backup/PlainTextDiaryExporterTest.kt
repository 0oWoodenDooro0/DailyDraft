package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PlainTextDiaryExporterTest {
    private val zoneId: ZoneId = ZoneId.of("Asia/Taipei")

    private fun millis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
    ): Long =
        LocalDateTime
            .of(year, month, day, hour, minute)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()

    @Test
    fun formatsEmptyJournalCleanly() {
        val output =
            PlainTextDiaryExporter.format(
                entries = emptyList(),
                reviews = emptyList(),
                zoneId = zoneId,
                exportedAtMillis = millis(2026, 12, 29, 9, 0),
            )

        assertTrue(output.contains("DailyDraft Diary Export"))
        assertTrue(output.contains("Entries: 0"))
        assertTrue(output.contains("No diary entries yet."))
    }

    @Test
    fun ordersChronologicallyAscendingWithIdTieBreakAndUsesLatestReviewBands() {
        val entryLater =
            DiaryEntry(
                id = 2L,
                body = "Later evening walk in the rain.",
                wordCount = 6,
                reviewStatus = ReviewStatus.DRAFT,
                pendingReviewDepth = null,
                createdAt = millis(2026, 12, 28, 20, 15),
                updatedAt = millis(2026, 12, 28, 20, 15),
            )
        val entryTieSecond =
            DiaryEntry(
                id = 5L,
                body = "Second entry at same timestamp.",
                wordCount = 5,
                reviewStatus = ReviewStatus.DRAFT,
                pendingReviewDepth = null,
                createdAt = millis(2026, 12, 27, 8, 30),
                updatedAt = millis(2026, 12, 27, 8, 30),
            )
        val entryTieFirst =
            DiaryEntry(
                id = 1L,
                body = "First morning journal entry.",
                wordCount = 4,
                reviewStatus = ReviewStatus.REVIEWED,
                pendingReviewDepth = null,
                createdAt = millis(2026, 12, 27, 8, 30),
                updatedAt = millis(2026, 12, 27, 8, 45),
            )

        val olderReview =
            Review(
                id = 10L,
                entryId = 1L,
                reviewedTextSnapshot = entryTieFirst.body,
                depth = ReviewDepth.STANDARD,
                modelId = "gemini-3.5-flash-lite",
                grammarBand = 5.5,
                lexicalBand = 6.0,
                corrections = emptyList(),
                vocabularyUpgrades = emptyList(),
                naturalRewrite = "Rewrite old",
                dailyFocus = "Focus old",
                createdAt = millis(2026, 12, 27, 9, 0),
            )
        val latestReview =
            olderReview.copy(
                id = 11L,
                depth = ReviewDepth.DEEPER,
                grammarBand = 7.5,
                lexicalBand = 7.0,
                createdAt = millis(2026, 12, 27, 9, 30),
            )

        val output =
            PlainTextDiaryExporter.format(
                entries = listOf(entryLater, entryTieSecond, entryTieFirst),
                reviews = listOf(latestReview, olderReview),
                zoneId = zoneId,
            )

        val idxFirst = output.indexOf("First morning journal entry.")
        val idxTieSecond = output.indexOf("Second entry at same timestamp.")
        val idxLater = output.indexOf("Later evening walk in the rain.")

        assertTrue(idxFirst in 0 until idxTieSecond)
        assertTrue(idxTieSecond < idxLater)

        assertTrue(output.contains("2026-12-27 08:30"))
        assertTrue(output.contains("2026-12-28 20:15"))
        assertTrue(output.contains("4 words"))
        assertTrue(output.contains("5 words"))
        assertTrue(output.contains("6 words"))
        // Latest review per ADR-0002 is selected, older bands do not appear
        assertTrue(output.contains("Grammar Band: 7.5 | Lexical Band: 7.0"))
        assertFalse(output.contains("5.5"))
        assertFalse(output.contains("6.0"))

        // Unreviewed entries omit band line cleanly
        val bandHeaderOccurrences = Regex("Grammar Band:").findAll(output).count()
        assertTrue("Expected exactly 1 reviewed band line, got $bandHeaderOccurrences", bandHeaderOccurrences == 1)
    }

    @Test
    fun usesSingularWordLabelForOneWordEntry() {
        val entry =
            DiaryEntry(
                id = 1L,
                body = "Grateful.",
                wordCount = 1,
                reviewStatus = ReviewStatus.DRAFT,
                pendingReviewDepth = null,
                createdAt = millis(2026, 12, 29, 7, 0),
                updatedAt = millis(2026, 12, 29, 7, 0),
            )

        val output =
            PlainTextDiaryExporter.format(
                entries = listOf(entry),
                reviews = emptyList(),
                zoneId = zoneId,
            )

        assertTrue(output.contains("1 word"))
        assertFalse(output.contains("1 words"))
    }
}
