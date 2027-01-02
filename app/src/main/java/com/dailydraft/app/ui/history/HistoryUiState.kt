package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuizHistoryStats

data class HistoryUiState(
    val isLoading: Boolean = true,
    val stats: QuizHistoryStats = EMPTY_STATS,
    val quizzes: List<DailyQuiz> = emptyList(),
) {
    companion object {
        val EMPTY_STATS =
            QuizHistoryStats(
                practiceStreak = 0,
                completedQuizCount = 0,
                totalAnsweredMcqs = 0,
                totalCorrectMcqs = 0,
                mcqAccuracyPercent = null,
                evaluatedTranslationCount = 0,
                passedTranslationCount = 0,
                translationPassRatePercent = null,
            )
    }
}
