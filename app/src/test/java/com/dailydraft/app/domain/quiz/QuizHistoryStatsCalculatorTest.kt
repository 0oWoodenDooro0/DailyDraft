package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizHistoryStats
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class QuizHistoryStatsCalculatorTest {
    private val today = LocalDate.of(2027, 1, 10)

    @Test
    fun emptyHistoryReturnsZeroCountsAndNullPercentages() {
        val stats = QuizHistoryStatsCalculator.calculate(quizzes = emptyList(), today = today)

        assertEquals(
            QuizHistoryStats(
                practiceStreak = 0,
                completedQuizCount = 0,
                totalAnsweredMcqs = 0,
                totalCorrectMcqs = 0,
                mcqAccuracyPercent = null,
                evaluatedTranslationCount = 0,
                passedTranslationCount = 0,
                translationPassRatePercent = null,
            ),
            stats,
        )
    }

    @Test
    fun calculatesConsecutiveStreakEndingToday() {
        val quizzes =
            listOf(
                buildQuiz(dateKey = "2027-01-10", completedAt = 100L),
                buildQuiz(dateKey = "2027-01-09", completedAt = 90L),
                buildQuiz(dateKey = "2027-01-08", completedAt = 80L),
                buildQuiz(dateKey = "2027-01-06", completedAt = 60L),
            )

        val stats = QuizHistoryStatsCalculator.calculate(quizzes = quizzes, today = today)
        assertEquals(3, stats.practiceStreak)
        assertEquals(4, stats.completedQuizCount)
    }

    @Test
    fun preservesStreakEndingYesterdayWhenTodayIsIncomplete() {
        val quizzes =
            listOf(
                buildQuiz(dateKey = "2027-01-10", completedAt = null, answeredCount = 4, correctCount = 3),
                buildQuiz(dateKey = "2027-01-09", completedAt = 90L, answeredCount = 10, correctCount = 8),
                buildQuiz(dateKey = "2027-01-08", completedAt = 80L, answeredCount = 10, correctCount = 7),
            )

        val stats = QuizHistoryStatsCalculator.calculate(quizzes = quizzes, today = today)
        assertEquals(2, stats.practiceStreak)
        assertEquals(2, stats.completedQuizCount)
        assertEquals(24, stats.totalAnsweredMcqs)
        assertEquals(18, stats.totalCorrectMcqs)
        assertEquals(75, stats.mcqAccuracyPercent)
    }

    @Test
    fun resetsStreakToZeroWhenNeitherTodayNorYesterdayIsCompleted() {
        val quizzes =
            listOf(
                buildQuiz(dateKey = "2027-01-08", completedAt = 80L),
                buildQuiz(dateKey = "2027-01-07", completedAt = 70L),
                buildQuiz(dateKey = "2027-01-09", completedAt = null),
            )

        val stats = QuizHistoryStatsCalculator.calculate(quizzes = quizzes, today = today)
        assertEquals(0, stats.practiceStreak)
        assertEquals(2, stats.completedQuizCount)
    }

    @Test
    fun computesRoundedMcqAccuracyAndTranslationPassRateExcludingSelfChecks() {
        val quizzes =
            listOf(
                buildQuiz(
                    dateKey = "2027-01-10",
                    completedAt = 100L,
                    answeredCount = 3,
                    correctCount = 2,
                    verdict = TranslationVerdict.PASS,
                ),
                buildQuiz(
                    dateKey = "2027-01-09",
                    completedAt = 90L,
                    answeredCount = 0,
                    correctCount = 0,
                    verdict = TranslationVerdict.CLOSE,
                ),
                buildQuiz(
                    dateKey = "2027-01-08",
                    completedAt = 80L,
                    answeredCount = 0,
                    correctCount = 0,
                    verdict = TranslationVerdict.NEEDS_WORK,
                ),
                buildQuiz(
                    dateKey = "2027-01-07",
                    completedAt = 70L,
                    answeredCount = 0,
                    correctCount = 0,
                    selfChecked = true,
                    verdict = null,
                ),
            )

        val stats = QuizHistoryStatsCalculator.calculate(quizzes = quizzes, today = today)
        assertEquals(4, stats.practiceStreak)
        assertEquals(4, stats.completedQuizCount)
        assertEquals(3, stats.totalAnsweredMcqs)
        assertEquals(2, stats.totalCorrectMcqs)
        assertEquals(67, stats.mcqAccuracyPercent)
        assertEquals(3, stats.evaluatedTranslationCount)
        assertEquals(1, stats.passedTranslationCount)
        assertEquals(33, stats.translationPassRatePercent)
    }

    @Test
    fun ignoresUnparseableDateKeysAndHandlesZeroEvaluations() {
        val quizzes =
            listOf(
                buildQuiz(
                    dateKey = "not-a-date",
                    completedAt = 50L,
                    answeredCount = 2,
                    correctCount = 2,
                    selfChecked = true,
                ),
                buildQuiz(
                    dateKey = "2027-01-10",
                    completedAt = 100L,
                    answeredCount = 0,
                    correctCount = 0,
                    selfChecked = true,
                ),
            )

        val stats = QuizHistoryStatsCalculator.calculate(quizzes = quizzes, today = today)
        assertEquals(1, stats.practiceStreak)
        assertEquals(2, stats.completedQuizCount)
        assertEquals(2, stats.totalAnsweredMcqs)
        assertEquals(2, stats.totalCorrectMcqs)
        assertEquals(100, stats.mcqAccuracyPercent)
        assertEquals(0, stats.evaluatedTranslationCount)
        assertEquals(0, stats.passedTranslationCount)
        assertNull(stats.translationPassRatePercent)
    }

    private fun buildQuiz(
        dateKey: String,
        completedAt: Long?,
        answeredCount: Int = 0,
        correctCount: Int = 0,
        selfChecked: Boolean = false,
        verdict: TranslationVerdict? = null,
    ): DailyQuiz {
        val questions =
            (0 until answeredCount).map { idx ->
                McqQuestion(
                    index = idx,
                    category = QuestionCategory.VOCABULARY,
                    stem = "Stem $idx",
                    options = listOf("A", "B", "C", "D"),
                    correctOptionIndex = 0,
                    explanationZh = "解釋",
                    selectedOptionIndex = if (idx < correctCount) 0 else 1,
                )
            }
        val evaluation =
            verdict?.let {
                TranslationEvaluation(
                    verdict = it,
                    feedbackZh = "回饋",
                    tipsZh = emptyList(),
                    referenceTranslations = listOf("Ref."),
                    evaluatedAt = 1_000L,
                    modelId = "gemini-3.5-flash-lite",
                )
            }
        return DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions = questions,
            translationPrompt =
                TranslationPrompt(
                    chinesePrompt = "題目",
                    referenceTranslations = listOf("Ref."),
                ),
            translationEvaluation = evaluation,
            selfChecked = selfChecked,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 500L,
            completedAt = completedAt,
        )
    }
}
