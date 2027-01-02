package com.dailydraft.app.ui.history

import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuizHistoryStats
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.model.WeaknessTrendReport

data class HistoryUiState(
    val isLoading: Boolean = true,
    val stats: QuizHistoryStats = EMPTY_STATS,
    val quizzes: List<DailyQuiz> = emptyList(),
    val selectedWindow: TrendWindow = TrendWindow.RECENT_7,
    val weaknessTrend: WeaknessTrendReport = EMPTY_TREND,
    val quizWeaknessLabels: Map<String, List<String>> = emptyMap(),
    val categoryDifficultySnapshot: CategoryDifficultySnapshot? = null,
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

        val EMPTY_TREND =
            WeaknessTrendReport(
                window = TrendWindow.RECENT_7,
                totalCompletedCount = 0,
                windowCompletedCount = 0,
                averageMcqAccuracyPercent = null,
                dailyPoints = emptyList(),
                pillarTrends = emptyList(),
                priorityWeaknesses = emptyList(),
                hasInsufficientSamplesForPriority = true,
            )
    }
}
