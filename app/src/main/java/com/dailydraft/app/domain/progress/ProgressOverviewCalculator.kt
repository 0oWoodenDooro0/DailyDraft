package com.dailydraft.app.domain.progress

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.latestReviewByEntryId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object ProgressOverviewCalculator {
    fun calculate(
        entries: List<DiaryEntry>,
        reviews: List<Review>,
        today: LocalDate,
        zoneId: ZoneId,
    ): ProgressOverview {
        if (entries.isEmpty()) {
            return ProgressOverview()
        }

        val activeDays =
            entries
                .map { entry -> Instant.ofEpochMilli(entry.createdAt).atZone(zoneId).toLocalDate() }
                .toSortedSet()

        val currentStreak = calculateCurrentStreak(activeDays, today)
        val longestStreak = calculateLongestStreak(activeDays)

        val latestReviewByEntryId = reviews.latestReviewByEntryId()

        val bandTrendPoints =
            entries
                .sortedWith(compareBy<DiaryEntry> { it.createdAt }.thenBy { it.id })
                .mapNotNull { entry ->
                    val latestReview = latestReviewByEntryId[entry.id] ?: return@mapNotNull null
                    BandTrendPoint(
                        entryId = entry.id,
                        entryDateMillis = entry.createdAt,
                        grammarBand = latestReview.grammarBand,
                        lexicalBand = latestReview.lexicalBand,
                    )
                }

        val latestPoint = bandTrendPoints.lastOrNull()
        val averageGrammar =
            bandTrendPoints
                .takeIf { it.isNotEmpty() }
                ?.map { it.grammarBand }
                ?.average()
        val averageLexical =
            bandTrendPoints
                .takeIf { it.isNotEmpty() }
                ?.map { it.lexicalBand }
                ?.average()

        return ProgressOverview(
            currentStreakDays = currentStreak,
            longestStreakDays = longestStreak,
            totalEntries = entries.size,
            totalWords = entries.sumOf { it.wordCount },
            reviewedEntriesCount = bandTrendPoints.size,
            latestGrammarBand = latestPoint?.grammarBand,
            latestLexicalBand = latestPoint?.lexicalBand,
            averageGrammarBand = averageGrammar,
            averageLexicalBand = averageLexical,
            bandTrendPoints = bandTrendPoints,
        )
    }

    private fun calculateCurrentStreak(
        activeDays: Set<LocalDate>,
        today: LocalDate,
    ): Int {
        val anchor =
            when {
                today in activeDays -> today
                today.minusDays(1) in activeDays -> today.minusDays(1)
                else -> return 0
            }
        var streak = 0
        var cursor = anchor
        while (cursor in activeDays) {
            streak += 1
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    private fun calculateLongestStreak(sortedActiveDays: Set<LocalDate>): Int {
        var longest = 0
        var currentRun = 0
        var previousDay: LocalDate? = null
        for (day in sortedActiveDays) {
            currentRun =
                if (previousDay != null && day == previousDay.plusDays(1)) {
                    currentRun + 1
                } else {
                    1
                }
            if (currentRun > longest) {
                longest = currentRun
            }
            previousDay = day
        }
        return longest
    }
}
