package com.dailydraft.app.domain.progress

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ProgressOverviewCalculatorTest {
    private val zoneId = ZoneId.of("Asia/Taipei")
    private val today = LocalDate.of(2026, 12, 29)

    @Test
    fun emptyEntriesReturnsZeroesAndNullBandsEvenWithOrphanReviews() {
        val orphanReview =
            review(id = 1L, entryId = 99L, createdAt = millis(today, 10), grammarBand = 7.0, lexicalBand = 7.5)

        val result =
            ProgressOverviewCalculator.calculate(
                entries = emptyList(),
                reviews = listOf(orphanReview),
                today = today,
                zoneId = zoneId,
            )

        assertEquals(0, result.currentStreakDays)
        assertEquals(0, result.longestStreakDays)
        assertEquals(0, result.totalEntries)
        assertEquals(0, result.totalWords)
        assertEquals(0, result.reviewedEntriesCount)
        assertNull(result.latestGrammarBand)
        assertNull(result.latestLexicalBand)
        assertNull(result.averageGrammarBand)
        assertNull(result.averageLexicalBand)
        assertEquals(emptyList<BandTrendPoint>(), result.bandTrendPoints)
    }

    @Test
    fun multipleEntriesOnSameLocalDayCountOnceForStreakAndAllForTotals() {
        val entries =
            listOf(
                entry(id = 1L, createdAt = millis(today, 1), wordCount = 120),
                entry(id = 2L, createdAt = millis(today, 23), wordCount = 180),
                entry(id = 3L, createdAt = millis(today.minusDays(1), 22), wordCount = 200),
            )

        val result =
            ProgressOverviewCalculator.calculate(
                entries = entries,
                reviews = emptyList(),
                today = today,
                zoneId = zoneId,
            )

        assertEquals(2, result.currentStreakDays)
        assertEquals(2, result.longestStreakDays)
        assertEquals(3, result.totalEntries)
        assertEquals(500, result.totalWords)
        assertEquals(0, result.reviewedEntriesCount)
        assertNull(result.latestGrammarBand)
        assertNull(result.averageLexicalBand)
    }

    @Test
    fun streakStaysActiveWhenLatestEntryIsYesterdayAndRespectsLocalDayBoundary() {
        val entries =
            listOf(
                entry(id = 1L, createdAt = millis(today.minusDays(3), 9), wordCount = 100),
                entry(id = 2L, createdAt = millis(today.minusDays(2), 12), wordCount = 100),
                // 00:30 local time on yesterday (still previous UTC date in Asia/Taipei UTC+8).
                entry(id = 3L, createdAt = millis(today.minusDays(1), 0, 30), wordCount = 100),
            )

        val result =
            ProgressOverviewCalculator.calculate(
                entries = entries,
                reviews = emptyList(),
                today = today,
                zoneId = zoneId,
            )

        assertEquals(3, result.currentStreakDays)
        assertEquals(3, result.longestStreakDays)
    }

    @Test
    fun streakResetsToZeroAfterTwoDayGapWhilePreservingLongestStreak() {
        val entries =
            listOf(
                // Older 4-day streak.
                entry(id = 1L, createdAt = millis(today.minusDays(10), 10), wordCount = 50),
                entry(id = 2L, createdAt = millis(today.minusDays(9), 10), wordCount = 50),
                entry(id = 3L, createdAt = millis(today.minusDays(8), 10), wordCount = 50),
                entry(id = 4L, createdAt = millis(today.minusDays(7), 10), wordCount = 50),
                // Latest entry is 2 days ago -> current streak resets to 0.
                entry(id = 5L, createdAt = millis(today.minusDays(2), 15), wordCount = 50),
            )

        val result =
            ProgressOverviewCalculator.calculate(
                entries = entries,
                reviews = emptyList(),
                today = today,
                zoneId = zoneId,
            )

        assertEquals(0, result.currentStreakDays)
        assertEquals(4, result.longestStreakDays)
    }

    @Test
    fun longestStreakIsRetainedWhenCurrentStreakIsShorter() {
        val entries =
            listOf(
                entry(id = 1L, createdAt = millis(today.minusDays(10), 10), wordCount = 50),
                entry(id = 2L, createdAt = millis(today.minusDays(9), 10), wordCount = 50),
                entry(id = 3L, createdAt = millis(today.minusDays(8), 10), wordCount = 50),
                entry(id = 4L, createdAt = millis(today.minusDays(1), 10), wordCount = 50),
                entry(id = 5L, createdAt = millis(today, 10), wordCount = 50),
            )

        val result =
            ProgressOverviewCalculator.calculate(
                entries = entries,
                reviews = emptyList(),
                today = today,
                zoneId = zoneId,
            )

        assertEquals(2, result.currentStreakDays)
        assertEquals(3, result.longestStreakDays)
    }

    @Test
    fun bandTrendsUseStrictlyLatestReviewPerEntrySortedChronologicallyWithIdTieBreak() {
        val day1 = millis(today.minusDays(4), 10)
        val day2 = millis(today.minusDays(2), 10)
        val day3 = millis(today, 10)

        // Deliberately unsorted entries including an unreviewed entry.
        val entries =
            listOf(
                entry(id = 30L, createdAt = day3, wordCount = 210),
                entry(id = 10L, createdAt = day1, wordCount = 150),
                entry(
                    id = 40L,
                    createdAt = millis(today.minusDays(1), 10),
                    wordCount = 90,
                    status = ReviewStatus.DRAFT,
                ),
                entry(id = 20L, createdAt = day2, wordCount = 180),
            )

        val reviews =
            listOf(
                // Entry 10: older review + newer review (must pick newer 6.5 / 7.0).
                review(id = 1L, entryId = 10L, createdAt = day1 + 1_000L, grammarBand = 5.5, lexicalBand = 5.0),
                review(id = 2L, entryId = 10L, createdAt = day1 + 5_000L, grammarBand = 6.5, lexicalBand = 7.0),
                // Entry 20: tie on createdAt -> must pick higher id (id = 5, 7.0 / 7.5).
                review(id = 4L, entryId = 20L, createdAt = day2 + 2_000L, grammarBand = 6.0, lexicalBand = 6.0),
                review(id = 5L, entryId = 20L, createdAt = day2 + 2_000L, grammarBand = 7.0, lexicalBand = 7.5),
                // Entry 30: single latest review (8.0 / 7.0).
                review(id = 6L, entryId = 30L, createdAt = day3 + 3_000L, grammarBand = 8.0, lexicalBand = 7.0),
            )

        val result =
            ProgressOverviewCalculator.calculate(
                entries = entries,
                reviews = reviews,
                today = today,
                zoneId = zoneId,
            )

        assertEquals(4, result.totalEntries)
        assertEquals(630, result.totalWords)
        assertEquals(3, result.reviewedEntriesCount)
        assertEquals(
            listOf(
                BandTrendPoint(entryId = 10L, entryDateMillis = day1, grammarBand = 6.5, lexicalBand = 7.0),
                BandTrendPoint(entryId = 20L, entryDateMillis = day2, grammarBand = 7.0, lexicalBand = 7.5),
                BandTrendPoint(entryId = 30L, entryDateMillis = day3, grammarBand = 8.0, lexicalBand = 7.0),
            ),
            result.bandTrendPoints,
        )
        assertEquals(8.0, result.latestGrammarBand ?: 0.0, 0.001)
        assertEquals(7.0, result.latestLexicalBand ?: 0.0, 0.001)
        // Average of (6.5, 7.0, 8.0) = 21.5 / 3 = 7.1666...
        assertEquals(21.5 / 3.0, result.averageGrammarBand ?: 0.0, 0.001)
        // Average of (7.0, 7.5, 7.0) = 21.5 / 3 = 7.1666...
        assertEquals(21.5 / 3.0, result.averageLexicalBand ?: 0.0, 0.001)
    }

    private fun millis(
        date: LocalDate,
        hour: Int,
        minute: Int = 0,
    ): Long =
        date
            .atTime(hour, minute)
            .atZone(zoneId)
            .toInstant()
            .toEpochMilli()

    private fun entry(
        id: Long,
        createdAt: Long,
        wordCount: Int,
        status: ReviewStatus = ReviewStatus.REVIEWED,
    ) = DiaryEntry(
        id = id,
        body = "Entry $id",
        wordCount = wordCount,
        reviewStatus = status,
        createdAt = createdAt,
        updatedAt = createdAt,
    )

    private fun review(
        id: Long,
        entryId: Long,
        createdAt: Long,
        grammarBand: Double,
        lexicalBand: Double,
    ) = Review(
        id = id,
        entryId = entryId,
        reviewedTextSnapshot = "Snapshot $entryId",
        depth = ReviewDepth.STANDARD,
        modelId = "gemini-3.5-flash-lite",
        grammarBand = grammarBand,
        lexicalBand = lexicalBand,
        corrections = emptyList(),
        vocabularyUpgrades = emptyList(),
        naturalRewrite = "Rewrite.",
        dailyFocus = "Focus.",
        createdAt = createdAt,
    )
}
