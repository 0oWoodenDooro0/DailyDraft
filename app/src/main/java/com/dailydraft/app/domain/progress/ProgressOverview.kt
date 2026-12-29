package com.dailydraft.app.domain.progress

data class BandTrendPoint(
    val entryId: Long,
    val entryDateMillis: Long,
    val grammarBand: Double,
    val lexicalBand: Double,
)

data class ProgressOverview(
    val currentStreakDays: Int = 0,
    val longestStreakDays: Int = 0,
    val totalEntries: Int = 0,
    val totalWords: Int = 0,
    val reviewedEntriesCount: Int = 0,
    val latestGrammarBand: Double? = null,
    val latestLexicalBand: Double? = null,
    val averageGrammarBand: Double? = null,
    val averageLexicalBand: Double? = null,
    val bandTrendPoints: List<BandTrendPoint> = emptyList(),
)
