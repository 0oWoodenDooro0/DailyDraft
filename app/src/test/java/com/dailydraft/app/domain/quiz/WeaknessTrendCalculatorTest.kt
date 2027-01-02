package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.SkillPillar
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.model.TrendDirection
import com.dailydraft.app.domain.model.TrendWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeaknessTrendCalculatorTest {
    @Test
    fun dailyResultSummarizesMissedFocusAreasTranslationWeaknessesAndComparisonDeltas() {
        val day1 =
            completedQuiz(
                dateKey = "2027-01-01",
                correctCount = 6,
                verdict = TranslationVerdict.PASS,
            )
        val day2 =
            completedQuiz(
                dateKey = "2027-01-02",
                correctCount = 8,
                verdict = TranslationVerdict.PASS,
            )
        val todayQuestions =
            listOf(
                mcq(0, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, correct = true),
                mcq(1, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, correct = true),
                mcq(2, QuestionCategory.VOCABULARY, FocusArea.CONTEXT_NUANCE, correct = true),
                mcq(3, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, correct = false),
                mcq(4, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, correct = false),
                mcq(5, QuestionCategory.GRAMMAR, FocusArea.TENSE_AND_ASPECT, correct = true),
                mcq(6, QuestionCategory.PARAPHRASING, FocusArea.SYNONYM_PRECISION, correct = false),
                mcq(7, QuestionCategory.PARAPHRASING, FocusArea.REGISTER_AND_TONE, correct = true),
                mcq(8, QuestionCategory.READING, FocusArea.INFERENCE_AND_ATTITUDE, correct = true),
                mcq(9, QuestionCategory.READING, FocusArea.DETAIL_AND_EVIDENCE, correct = true),
            )
        val today =
            DailyQuiz(
                dateKey = "2027-01-03",
                targetBand = TargetBand.BAND_7_5,
                questions = todayQuestions,
                translationPrompt = samplePrompt(),
                translationAnswer = "Draft",
                translationEvaluation =
                    sampleEval(
                        verdict = TranslationVerdict.CLOSE,
                        weakFocusAreas = listOf(FocusArea.NATURAL_ACADEMIC_PHRASING),
                    ),
                selfChecked = false,
                generationModelId = "gemini-3-flash-preview",
                createdAt = 3_000L,
                completedAt = 3_500L,
            )

        val summary = WeaknessTrendCalculator.calculateDailyResult(today, listOf(day1, day2, today))

        assertEquals("2027-01-03", summary.dateKey)
        assertTrue(summary.isCompleted)
        assertEquals(7, summary.correctMcqCount)
        assertEquals(10, summary.totalMcqCount)
        assertEquals(70, summary.mcqAccuracyPercent)
        assertEquals(3, summary.firstMissedQuestionIndex)
        assertFalse(summary.isPerfectScore)

        // Day 2 was 80%, recent average of Day 1 (60%) & Day 2 (80%) is 70%
        assertEquals(-10, summary.deltaVsPreviousPercent)
        assertEquals(0, summary.deltaVsRecentAveragePercent)

        val grammar = summary.categoryBreakdowns.first { it.category == QuestionCategory.GRAMMAR }
        assertEquals(1, grammar.correctCount)
        assertEquals(3, grammar.totalCount)
        assertEquals(33, grammar.accuracyPercent)
        assertEquals(2, grammar.missedCount)

        // Weaknesses ordered by missedCount desc: COMPLEX_CLAUSES (2), SYNONYM_PRECISION (1), NATURAL_ACADEMIC_PHRASING (1)
        assertEquals(3, summary.weaknesses.size)
        assertEquals(FocusArea.COMPLEX_CLAUSES, summary.weaknesses[0].focusArea)
        assertEquals(2, summary.weaknesses[0].missedCount)
        assertEquals(2, summary.weaknesses[0].totalCount)
        assertEquals(FocusArea.SYNONYM_PRECISION, summary.weaknesses[1].focusArea)
        assertEquals(FocusArea.NATURAL_ACADEMIC_PHRASING, summary.weaknesses[2].focusArea)
        assertTrue(summary.weaknesses.all { it.reinforcementTipZh.isNotBlank() })
    }

    @Test
    fun dailyResultHandlesPerfectScoreFirstQuizAndLegacyNullFocusAreas() {
        val perfectFirst =
            completedQuiz(
                dateKey = "2027-01-01",
                correctCount = 10,
                verdict = null,
                selfChecked = true,
            )

        val perfectSummary = WeaknessTrendCalculator.calculateDailyResult(perfectFirst, listOf(perfectFirst))

        assertTrue(perfectSummary.isPerfectScore)
        assertFalse(perfectSummary.hasWeaknesses)
        assertNull(perfectSummary.deltaVsPreviousPercent)
        assertNull(perfectSummary.deltaVsRecentAveragePercent)
        assertNull(perfectSummary.firstMissedQuestionIndex)

        val legacyQuestions =
            listOf(
                mcq(0, QuestionCategory.VOCABULARY, focusArea = null, correct = false),
                mcq(1, QuestionCategory.VOCABULARY, focusArea = null, correct = true),
                mcq(2, QuestionCategory.GRAMMAR, focusArea = null, correct = true),
            )
        val legacyQuiz =
            DailyQuiz(
                dateKey = "2027-01-02",
                targetBand = TargetBand.BAND_7_5,
                questions = legacyQuestions,
                translationPrompt = samplePrompt(),
                translationAnswer = "Draft",
                translationEvaluation =
                    sampleEval(
                        verdict = TranslationVerdict.NEEDS_WORK,
                        weakFocusAreas = emptyList(),
                    ),
                selfChecked = false,
                generationModelId = "gemini-3-flash-preview",
                createdAt = 2_000L,
                completedAt = 2_500L,
            )

        val legacySummary = WeaknessTrendCalculator.calculateDailyResult(legacyQuiz, listOf(perfectFirst, legacyQuiz))

        assertEquals(2, legacySummary.weaknesses.size)
        assertEquals(SkillPillar.VOCABULARY, legacySummary.weaknesses[0].pillar)
        assertNull(legacySummary.weaknesses[0].focusArea)
        assertEquals("Vocabulary", legacySummary.weaknesses[0].label)
        assertEquals(SkillPillar.TRANSLATION, legacySummary.weaknesses[1].pillar)
        assertNull(legacySummary.weaknesses[1].focusArea)
        assertEquals("Translation", legacySummary.weaknesses[1].label)
    }

    @Test
    fun trendReportHandlesEmptyAndSingleCompletedQuizAndExcludesIncompleteQuizzes() {
        val emptyReport = WeaknessTrendCalculator.calculateTrend(emptyList(), TrendWindow.RECENT_7)
        assertEquals(0, emptyReport.totalCompletedCount)
        assertEquals(0, emptyReport.windowCompletedCount)
        assertNull(emptyReport.averageMcqAccuracyPercent)
        assertTrue(emptyReport.dailyPoints.isEmpty())
        assertTrue(emptyReport.priorityWeaknesses.isEmpty())
        assertTrue(emptyReport.hasInsufficientSamplesForPriority)
        assertEquals(5, emptyReport.pillarTrends.size)
        assertTrue(emptyReport.pillarTrends.all { it.direction == TrendDirection.INSUFFICIENT_DATA })

        val incompleteToday =
            DailyQuiz(
                dateKey = "2027-01-02",
                targetBand = TargetBand.BAND_7_5,
                questions = listOf(mcq(0, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, correct = false)),
                translationPrompt = samplePrompt(),
                generationModelId = "gemini-3-flash-preview",
                createdAt = 2_000L,
                completedAt = null,
            )
        val completedDay1 =
            completedQuiz(
                dateKey = "2027-01-01",
                correctCount = 9,
                verdict = null,
                selfChecked = true,
            )

        val report =
            WeaknessTrendCalculator.calculateTrend(
                listOf(completedDay1, incompleteToday),
                TrendWindow.RECENT_7,
            )

        assertEquals(1, report.totalCompletedCount)
        assertEquals(1, report.windowCompletedCount)
        assertEquals(listOf("2027-01-01"), report.dailyPoints.map { it.dateKey })
        assertEquals(90, report.averageMcqAccuracyPercent)
        val translationPillar = report.pillarTrends.first { it.pillar == SkillPillar.TRANSLATION }
        assertEquals(0, translationPillar.sampleCount)
        assertNull(translationPillar.accuracyPercent)
    }

    @Test
    fun trendReportComputesPillarDeltasPriorityWeaknessesAndSampleThresholds() {
        // 4 completed quizzes chronologically:
        // Earlier half (days 1-2): Grammar 1/2 each (50%), Reading 2/2 each (100%), Translation NEEDS_WORK then CLOSE (0% pass)
        // Recent half (days 3-4): Grammar 2/2 each (100% -> +50% IMPROVING), Reading 1/2 each (50% -> -50% DECLINING), Translation PASS x2 (100% -> +100% IMPROVING)
        // Also Vocabulary has 1 single miss on WORD_FORMATION (sampleCount=1 < 2 threshold -> excluded from priorityWeaknesses)
        // while Paraphrasing has SYNONYM_PRECISION 1/4 (25%) -> top priority weakness!
        val day1 =
            customCompletedQuiz(
                dateKey = "2027-01-01",
                questions =
                    listOf(
                        mcq(0, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, true),
                        mcq(1, QuestionCategory.VOCABULARY, FocusArea.WORD_FORMATION, false),
                        mcq(2, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, false),
                        mcq(3, QuestionCategory.GRAMMAR, FocusArea.TENSE_AND_ASPECT, true),
                        mcq(4, QuestionCategory.PARAPHRASING, FocusArea.SYNONYM_PRECISION, false),
                        mcq(5, QuestionCategory.PARAPHRASING, FocusArea.REGISTER_AND_TONE, true),
                        mcq(6, QuestionCategory.READING, FocusArea.INFERENCE_AND_ATTITUDE, true),
                        mcq(7, QuestionCategory.READING, FocusArea.DETAIL_AND_EVIDENCE, true),
                    ),
                eval = sampleEval(TranslationVerdict.NEEDS_WORK, listOf(FocusArea.CORE_MEANING_ACCURACY)),
            )
        val day2 =
            customCompletedQuiz(
                dateKey = "2027-01-02",
                questions =
                    listOf(
                        mcq(0, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, true),
                        mcq(1, QuestionCategory.VOCABULARY, FocusArea.CONTEXT_NUANCE, true),
                        mcq(2, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, false),
                        mcq(3, QuestionCategory.GRAMMAR, FocusArea.TENSE_AND_ASPECT, true),
                        mcq(4, QuestionCategory.PARAPHRASING, FocusArea.SYNONYM_PRECISION, false),
                        mcq(5, QuestionCategory.PARAPHRASING, FocusArea.REGISTER_AND_TONE, true),
                        mcq(6, QuestionCategory.READING, FocusArea.INFERENCE_AND_ATTITUDE, true),
                        mcq(7, QuestionCategory.READING, FocusArea.DETAIL_AND_EVIDENCE, true),
                    ),
                eval = sampleEval(TranslationVerdict.CLOSE, listOf(FocusArea.CORE_MEANING_ACCURACY)),
            )
        val day3 =
            customCompletedQuiz(
                dateKey = "2027-01-03",
                questions =
                    listOf(
                        mcq(0, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, true),
                        mcq(1, QuestionCategory.VOCABULARY, FocusArea.CONTEXT_NUANCE, true),
                        mcq(2, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, true),
                        mcq(3, QuestionCategory.GRAMMAR, FocusArea.TENSE_AND_ASPECT, true),
                        mcq(4, QuestionCategory.PARAPHRASING, FocusArea.SYNONYM_PRECISION, false),
                        mcq(5, QuestionCategory.PARAPHRASING, FocusArea.REGISTER_AND_TONE, true),
                        mcq(6, QuestionCategory.READING, FocusArea.INFERENCE_AND_ATTITUDE, false),
                        mcq(7, QuestionCategory.READING, FocusArea.DETAIL_AND_EVIDENCE, true),
                    ),
                eval = sampleEval(TranslationVerdict.PASS, emptyList()),
            )
        val day4 =
            customCompletedQuiz(
                dateKey = "2027-01-04",
                questions =
                    listOf(
                        mcq(0, QuestionCategory.VOCABULARY, FocusArea.ACADEMIC_COLLOCATIONS, true),
                        mcq(1, QuestionCategory.VOCABULARY, FocusArea.CONTEXT_NUANCE, true),
                        mcq(2, QuestionCategory.GRAMMAR, FocusArea.COMPLEX_CLAUSES, true),
                        mcq(3, QuestionCategory.GRAMMAR, FocusArea.TENSE_AND_ASPECT, true),
                        mcq(4, QuestionCategory.PARAPHRASING, FocusArea.SYNONYM_PRECISION, true),
                        mcq(5, QuestionCategory.PARAPHRASING, FocusArea.REGISTER_AND_TONE, true),
                        mcq(6, QuestionCategory.READING, FocusArea.INFERENCE_AND_ATTITUDE, false),
                        mcq(7, QuestionCategory.READING, FocusArea.DETAIL_AND_EVIDENCE, true),
                    ),
                eval = sampleEval(TranslationVerdict.PASS, emptyList()),
            )

        val report = WeaknessTrendCalculator.calculateTrend(listOf(day4, day1, day3, day2), TrendWindow.RECENT_7)

        assertEquals(
            listOf("2027-01-01", "2027-01-02", "2027-01-03", "2027-01-04"),
            report.dailyPoints.map { it.dateKey },
        )

        val grammar = report.pillarTrends.first { it.pillar == SkillPillar.GRAMMAR }
        assertEquals(75, grammar.accuracyPercent)
        assertEquals(50, grammar.recentDeltaPercent)
        assertEquals(TrendDirection.IMPROVING, grammar.direction)

        val reading = report.pillarTrends.first { it.pillar == SkillPillar.READING }
        assertEquals(75, reading.accuracyPercent)
        assertEquals(-50, reading.recentDeltaPercent)
        assertEquals(TrendDirection.DECLINING, reading.direction)

        val translation = report.pillarTrends.first { it.pillar == SkillPillar.TRANSLATION }
        assertEquals(50, translation.accuracyPercent)
        assertEquals(100, translation.recentDeltaPercent)
        assertEquals(TrendDirection.IMPROVING, translation.direction)

        // Priority weaknesses (< 75% and sample >= threshold):
        // SYNONYM_PRECISION: 1/4 = 25% (missed 3) -> #1
        // COMPLEX_CLAUSES: 2/4 = 50% (missed 2)
        // INFERENCE_AND_ATTITUDE: 2/4 = 50% (missed 2)
        // CORE_MEANING_ACCURACY: 2/4 = 50% (missed 2)
        // WORD_FORMATION (0/1) MUST NOT appear because sampleCount == 1 < 2
        assertFalse(report.hasInsufficientSamplesForPriority)
        assertEquals(FocusArea.SYNONYM_PRECISION, report.priorityWeaknesses.first().focusArea)
        assertEquals(25, report.priorityWeaknesses.first().accuracyPercent)
        assertTrue(report.priorityWeaknesses.none { it.focusArea == FocusArea.WORD_FORMATION })
        assertTrue(report.priorityWeaknesses.any { it.focusArea == FocusArea.CORE_MEANING_ACCURACY })
    }

    @Test
    fun trendWindowSlicesRecentSevenThirtyAndAllCompletedQuizzes() {
        val quizzes =
            (1..35).map { dayOffset ->
                val dateKey =
                    java.time.LocalDate
                        .of(2026, 11, 1)
                        .plusDays(dayOffset.toLong())
                        .toString()
                completedQuiz(dateKey = dateKey, correctCount = 8, verdict = TranslationVerdict.PASS)
            }

        val r7 = WeaknessTrendCalculator.calculateTrend(quizzes, TrendWindow.RECENT_7)
        val r30 = WeaknessTrendCalculator.calculateTrend(quizzes, TrendWindow.RECENT_30)
        val rAll = WeaknessTrendCalculator.calculateTrend(quizzes, TrendWindow.ALL)

        assertEquals(35, r7.totalCompletedCount)
        assertEquals(7, r7.windowCompletedCount)
        assertEquals(7, r7.dailyPoints.size)
        assertEquals(quizzes.takeLast(7).map { it.dateKey }, r7.dailyPoints.map { it.dateKey })

        assertEquals(30, r30.windowCompletedCount)
        assertEquals(30, r30.dailyPoints.size)

        assertEquals(35, rAll.windowCompletedCount)
        assertEquals(35, rAll.dailyPoints.size)
    }

    @Test
    fun legacyQuizzesFallbackToCategoryAndTranslationOverallWeaknessesAndRowLabels() {
        val legacyDay1 =
            customCompletedQuiz(
                dateKey = "2027-01-01",
                questions =
                    listOf(
                        mcq(0, QuestionCategory.GRAMMAR, focusArea = null, correct = false),
                        mcq(1, QuestionCategory.GRAMMAR, focusArea = null, correct = false),
                        mcq(2, QuestionCategory.VOCABULARY, focusArea = null, correct = true),
                        mcq(3, QuestionCategory.VOCABULARY, focusArea = null, correct = true),
                    ),
                eval = sampleEval(TranslationVerdict.NEEDS_WORK, weakFocusAreas = emptyList()),
            )
        val report = WeaknessTrendCalculator.calculateTrend(listOf(legacyDay1), TrendWindow.ALL)

        assertFalse(report.hasInsufficientSamplesForPriority)
        assertEquals(2, report.priorityWeaknesses.size)
        assertTrue(report.priorityWeaknesses.any { it.pillar == SkillPillar.GRAMMAR && it.focusArea == null })
        assertTrue(report.priorityWeaknesses.any { it.pillar == SkillPillar.TRANSLATION && it.focusArea == null })
        assertEquals(listOf("Grammar", "Translation"), WeaknessTrendCalculator.primaryWeaknessLabelsForQuiz(legacyDay1))
    }

    @Test
    fun passTranslationWithMinorWeakFocusAreasIsExcludedFromPriorityWeaknesses() {
        val passWithMinorNote =
            completedQuiz(
                dateKey = "2027-01-05",
                correctCount = 10,
                verdict = null,
            ).copy(
                translationEvaluation =
                    sampleEval(
                        verdict = TranslationVerdict.PASS,
                        weakFocusAreas = listOf(FocusArea.NATURAL_ACADEMIC_PHRASING),
                    ),
            )

        val daily = WeaknessTrendCalculator.calculateDailyResult(passWithMinorNote, listOf(passWithMinorNote))
        val trend = WeaknessTrendCalculator.calculateTrend(listOf(passWithMinorNote), TrendWindow.RECENT_7)

        assertTrue(daily.isPerfectScore)
        assertFalse(daily.hasWeaknesses)
        assertEquals(100, trend.pillarTrends.first { it.pillar == SkillPillar.TRANSLATION }.accuracyPercent)
        assertTrue(
            "Expected no priority weaknesses for a PASS translation, got ${trend.priorityWeaknesses}",
            trend.priorityWeaknesses.isEmpty(),
        )
    }

    private fun mcq(
        index: Int,
        category: QuestionCategory,
        focusArea: FocusArea?,
        correct: Boolean,
    ): McqQuestion =
        McqQuestion(
            index = index,
            category = category,
            focusArea = focusArea,
            passage = if (category == QuestionCategory.READING) "Passage." else null,
            stem = "Stem $index",
            options = listOf("A", "B", "C", "D"),
            correctOptionIndex = 0,
            explanationZh = "解析 $index",
            selectedOptionIndex = if (correct) 0 else 1,
        )

    private fun samplePrompt(): TranslationPrompt =
        TranslationPrompt(
            chinesePrompt = "測試中文題目。",
            referenceTranslations = listOf("Sample reference."),
            keyHints = listOf("sample"),
        )

    private fun sampleEval(
        verdict: TranslationVerdict,
        weakFocusAreas: List<FocusArea> = emptyList(),
    ): TranslationEvaluation =
        TranslationEvaluation(
            verdict = verdict,
            feedbackZh = "回饋",
            tipsZh = listOf("建議"),
            referenceTranslations = listOf("Sample reference."),
            evaluatedAt = 1_000L,
            modelId = "gemini-3.5-flash-lite",
            weakFocusAreas = weakFocusAreas,
        )

    private fun customCompletedQuiz(
        dateKey: String,
        questions: List<McqQuestion>,
        eval: TranslationEvaluation?,
        selfChecked: Boolean = false,
    ): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.BAND_7_5,
            questions = questions,
            translationPrompt = samplePrompt(),
            translationAnswer = "Draft",
            translationEvaluation = eval,
            selfChecked = selfChecked,
            generationModelId = "gemini-3-flash-preview",
            createdAt = 1_000L,
            completedAt = 1_500L,
        )

    private fun completedQuiz(
        dateKey: String,
        correctCount: Int,
        verdict: TranslationVerdict?,
        selfChecked: Boolean = false,
    ): DailyQuiz {
        val categories = QuestionCategory.entries
        val questions =
            (0 until 10).map { idx ->
                val cat = categories[idx % categories.size]
                val focus = FocusArea.entriesForCategory(cat).first()
                mcq(index = idx, category = cat, focusArea = focus, correct = idx < correctCount)
            }
        return customCompletedQuiz(
            dateKey = dateKey,
            questions = questions,
            eval = verdict?.let { sampleEval(it) },
            selfChecked = selfChecked,
        )
    }
}
