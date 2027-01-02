package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuizHistoryStats
import com.dailydraft.app.domain.model.TranslationVerdict
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.roundToInt

object QuizHistoryStatsCalculator {
    fun calculate(
        quizzes: List<DailyQuiz>,
        today: LocalDate,
    ): QuizHistoryStats {
        if (quizzes.isEmpty()) {
            return QuizHistoryStats(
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

        val completedDays =
            quizzes
                .filter { it.isCompleted }
                .mapNotNull { quiz -> parseDateKey(quiz.dateKey) }
                .toSet()

        val totalAnsweredMcqs = quizzes.sumOf { it.answeredMcqCount }
        val totalCorrectMcqs = quizzes.sumOf { it.correctMcqCount }
        val evaluatedQuizzes = quizzes.filter { it.translationEvaluation != null }
        val passedTranslationCount =
            evaluatedQuizzes.count { it.translationEvaluation?.verdict == TranslationVerdict.PASS }

        return QuizHistoryStats(
            practiceStreak = calculatePracticeStreak(completedDays, today),
            completedQuizCount = quizzes.count { it.isCompleted },
            totalAnsweredMcqs = totalAnsweredMcqs,
            totalCorrectMcqs = totalCorrectMcqs,
            mcqAccuracyPercent = toPercentOrNull(numerator = totalCorrectMcqs, denominator = totalAnsweredMcqs),
            evaluatedTranslationCount = evaluatedQuizzes.size,
            passedTranslationCount = passedTranslationCount,
            translationPassRatePercent =
                toPercentOrNull(
                    numerator = passedTranslationCount,
                    denominator = evaluatedQuizzes.size,
                ),
        )
    }

    private fun parseDateKey(dateKey: String): LocalDate? =
        try {
            LocalDate.parse(dateKey)
        } catch (_: DateTimeParseException) {
            null
        }

    private fun calculatePracticeStreak(
        completedDays: Set<LocalDate>,
        today: LocalDate,
    ): Int {
        val anchor =
            when {
                today in completedDays -> today
                today.minusDays(1) in completedDays -> today.minusDays(1)
                else -> return 0
            }
        var streak = 0
        var cursor = anchor
        while (cursor in completedDays) {
            streak += 1
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    private fun toPercentOrNull(
        numerator: Int,
        denominator: Int,
    ): Int? {
        if (denominator <= 0) return null
        return ((numerator * 100.0) / denominator).roundToInt()
    }
}
