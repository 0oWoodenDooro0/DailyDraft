package com.dailydraft.app.domain.model

data class QuizHistoryStats(
    val practiceStreak: Int,
    val completedQuizCount: Int,
    val totalAnsweredMcqs: Int,
    val totalCorrectMcqs: Int,
    val mcqAccuracyPercent: Int?,
    val evaluatedTranslationCount: Int,
    val passedTranslationCount: Int,
    val translationPassRatePercent: Int?,
)
