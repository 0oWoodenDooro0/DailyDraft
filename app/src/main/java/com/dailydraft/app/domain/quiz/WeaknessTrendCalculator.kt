package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.CategoryDailyBreakdown
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DailyResultSummary
import com.dailydraft.app.domain.model.DailyTrendPoint
import com.dailydraft.app.domain.model.DailyWeaknessItem
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.PriorityWeakness
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.SkillPillar
import com.dailydraft.app.domain.model.SkillPillarTrend
import com.dailydraft.app.domain.model.TranslationVerdict
import com.dailydraft.app.domain.model.TrendDirection
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.model.WeaknessTrendReport
import kotlin.math.roundToInt

object WeaknessTrendCalculator {
    const val WEAKNESS_ACCURACY_THRESHOLD = 75
    const val MIN_MCQ_SAMPLE_COUNT = 2
    const val MIN_TRANSLATION_SAMPLE_COUNT = 1
    const val DELTA_SIGNIFICANCE_THRESHOLD = 5
    private const val RECENT_BASELINE_QUIZ_COUNT = 7
    private const val MAX_PRIORITY_WEAKNESSES = 5
    private const val PERCENT_MULTIPLIER = 100.0
    private const val CATEGORY_OVERALL_SUBTITLE = "Category overall"
    private const val TRANSLATION_OVERALL_SUBTITLE = "Translation overall"

    fun calculateDailyResult(
        targetQuiz: DailyQuiz,
        allQuizzes: List<DailyQuiz>,
    ): DailyResultSummary {
        val targetAccuracy = toPercentOrNull(targetQuiz.correctMcqCount, targetQuiz.answeredMcqCount)
        val priorCompleted =
            allQuizzes
                .asSequence()
                .filter { it.isCompleted && it.dateKey < targetQuiz.dateKey && it.answeredMcqCount > 0 }
                .distinctBy { it.dateKey }
                .sortedBy { it.dateKey }
                .toList()

        val deltaVsPrevious =
            if (targetAccuracy != null && priorCompleted.isNotEmpty()) {
                val previous = priorCompleted.last()
                val prevAccuracy = toPercentOrNull(previous.correctMcqCount, previous.answeredMcqCount)
                prevAccuracy?.let { targetAccuracy - it }
            } else {
                null
            }

        val deltaVsRecentAverage =
            if (targetAccuracy != null && priorCompleted.isNotEmpty()) {
                val recentAccuracies =
                    priorCompleted
                        .takeLast(RECENT_BASELINE_QUIZ_COUNT)
                        .mapNotNull { toPercentOrNull(it.correctMcqCount, it.answeredMcqCount) }
                if (recentAccuracies.isEmpty()) {
                    null
                } else {
                    targetAccuracy - recentAccuracies.average().roundToInt()
                }
            } else {
                null
            }

        val firstMissed =
            targetQuiz.questions
                .sortedBy { it.index }
                .firstOrNull { it.isAnswered && !it.isCorrect }
                ?.index

        return DailyResultSummary(
            dateKey = targetQuiz.dateKey,
            isCompleted = targetQuiz.isCompleted,
            correctMcqCount = targetQuiz.correctMcqCount,
            totalMcqCount = targetQuiz.questions.size,
            mcqAccuracyPercent = targetAccuracy,
            categoryBreakdowns = buildCategoryBreakdowns(targetQuiz.questions),
            translationVerdict = targetQuiz.translationEvaluation?.verdict,
            selfChecked = targetQuiz.selfChecked,
            weaknesses = extractDailyWeaknesses(targetQuiz),
            deltaVsPreviousPercent = deltaVsPrevious,
            deltaVsRecentAveragePercent = deltaVsRecentAverage,
            firstMissedQuestionIndex = firstMissed,
        )
    }

    fun primaryWeaknessLabelsForQuiz(
        quiz: DailyQuiz,
        limit: Int = 2,
    ): List<String> = extractDailyWeaknesses(quiz).take(limit).map { it.label }

    fun calculateTrend(
        allQuizzes: List<DailyQuiz>,
        window: TrendWindow,
    ): WeaknessTrendReport {
        val completed =
            allQuizzes
                .filter { it.isCompleted }
                .distinctBy { it.dateKey }
                .sortedBy { it.dateKey }
        val windowQuizzes = window.maxQuizzes?.let { completed.takeLast(it) } ?: completed

        val dailyPoints =
            windowQuizzes.map { quiz ->
                val dayWeaknesses = extractDailyWeaknesses(quiz)
                DailyTrendPoint(
                    dateKey = quiz.dateKey,
                    mcqAccuracyPercent = toPercentOrNull(quiz.correctMcqCount, quiz.answeredMcqCount) ?: 0,
                    correctMcqCount = quiz.correctMcqCount,
                    totalMcqCount = quiz.questions.size,
                    translationVerdict = quiz.translationEvaluation?.verdict,
                    selfChecked = quiz.selfChecked,
                    primaryWeaknessLabel = dayWeaknesses.firstOrNull()?.label,
                    weaknessCount = dayWeaknesses.size,
                )
            }

        val totalAnswered = windowQuizzes.sumOf { it.answeredMcqCount }
        val totalCorrect = windowQuizzes.sumOf { it.correctMcqCount }
        val pillarTrends = buildPillarTrends(windowQuizzes)
        val priorityWeaknesses = buildPriorityWeaknesses(windowQuizzes)
        val hasEnoughSamples =
            pillarTrends.any { trend ->
                val minRequired =
                    if (trend.pillar == SkillPillar.TRANSLATION) {
                        MIN_TRANSLATION_SAMPLE_COUNT
                    } else {
                        MIN_MCQ_SAMPLE_COUNT
                    }
                trend.sampleCount >= minRequired
            }

        return WeaknessTrendReport(
            window = window,
            totalCompletedCount = completed.size,
            windowCompletedCount = windowQuizzes.size,
            averageMcqAccuracyPercent = toPercentOrNull(totalCorrect, totalAnswered),
            dailyPoints = dailyPoints,
            pillarTrends = pillarTrends,
            priorityWeaknesses = priorityWeaknesses,
            hasInsufficientSamplesForPriority = priorityWeaknesses.isEmpty() && !hasEnoughSamples,
        )
    }

    private fun buildCategoryBreakdowns(questions: List<McqQuestion>): List<CategoryDailyBreakdown> =
        QuestionCategory.entries.mapNotNull { category ->
            val inCategory = questions.filter { it.category == category }
            if (inCategory.isEmpty()) return@mapNotNull null
            val answered = inCategory.filter { it.isAnswered }
            val correct = answered.count { it.isCorrect }
            CategoryDailyBreakdown(
                category = category,
                totalCount = inCategory.size,
                correctCount = correct,
                accuracyPercent = toPercentOrNull(correct, answered.size),
            )
        }

    private fun extractDailyWeaknesses(quiz: DailyQuiz): List<DailyWeaknessItem> {
        val items = ArrayList<DailyWeaknessItem>()
        val answered = quiz.questions.filter { it.isAnswered }
        val missed = answered.filter { !it.isCorrect }

        missed
            .mapNotNull { question -> question.focusArea?.let { focusArea -> focusArea to question } }
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
            .forEach { (focusArea, missedList) ->
                val totalInFocus = answered.count { it.focusArea == focusArea }
                items.add(
                    DailyWeaknessItem(
                        pillar = focusArea.pillar,
                        focusArea = focusArea,
                        label = focusArea.displayLabel,
                        missedCount = missedList.size,
                        totalCount = totalInFocus,
                        reinforcementTipZh = focusArea.reinforcementTipZh,
                    ),
                )
            }

        missed
            .filter { it.focusArea == null }
            .groupBy { it.category }
            .forEach { (category, missedList) ->
                val pillar = SkillPillar.fromCategory(category)
                val totalUntaggedInCat = answered.count { it.category == category && it.focusArea == null }
                items.add(
                    DailyWeaknessItem(
                        pillar = pillar,
                        focusArea = null,
                        label = pillar.displayLabel,
                        missedCount = missedList.size,
                        totalCount = totalUntaggedInCat,
                        reinforcementTipZh = pillar.reinforcementTipZh,
                    ),
                )
            }

        val eval = quiz.translationEvaluation
        if (eval != null && eval.verdict != TranslationVerdict.PASS) {
            if (eval.weakFocusAreas.isNotEmpty()) {
                eval.weakFocusAreas.forEach { focusArea ->
                    items.add(
                        DailyWeaknessItem(
                            pillar = SkillPillar.TRANSLATION,
                            focusArea = focusArea,
                            label = focusArea.displayLabel,
                            missedCount = 1,
                            totalCount = 1,
                            reinforcementTipZh = focusArea.reinforcementTipZh,
                        ),
                    )
                }
            } else {
                items.add(
                    DailyWeaknessItem(
                        pillar = SkillPillar.TRANSLATION,
                        focusArea = null,
                        label = SkillPillar.TRANSLATION.displayLabel,
                        missedCount = 1,
                        totalCount = 1,
                        reinforcementTipZh = SkillPillar.TRANSLATION.reinforcementTipZh,
                    ),
                )
            }
        }

        return items.sortedWith(
            compareByDescending<DailyWeaknessItem> { it.missedCount }
                .thenBy { it.pillar.ordinal }
                .thenBy { it.focusArea?.ordinal ?: -1 },
        )
    }

    private fun buildPillarTrends(windowQuizzes: List<DailyQuiz>): List<SkillPillarTrend> =
        SkillPillar.entries.map { pillar ->
            when (pillar) {
                SkillPillar.VOCABULARY -> buildMcqPillarTrend(windowQuizzes, pillar, QuestionCategory.VOCABULARY)
                SkillPillar.GRAMMAR -> buildMcqPillarTrend(windowQuizzes, pillar, QuestionCategory.GRAMMAR)
                SkillPillar.PARAPHRASING -> buildMcqPillarTrend(windowQuizzes, pillar, QuestionCategory.PARAPHRASING)
                SkillPillar.READING -> buildMcqPillarTrend(windowQuizzes, pillar, QuestionCategory.READING)
                SkillPillar.TRANSLATION -> buildTranslationPillarTrend(windowQuizzes)
            }
        }

    private fun buildMcqPillarTrend(
        windowQuizzes: List<DailyQuiz>,
        pillar: SkillPillar,
        category: QuestionCategory,
    ): SkillPillarTrend {
        val perQuizCounts =
            windowQuizzes.mapNotNull { quiz ->
                val answered = quiz.questions.filter { it.category == category && it.isAnswered }
                if (answered.isEmpty()) null else answered.count { it.isCorrect } to answered.size
            }
        val totalSuccess = perQuizCounts.sumOf { it.first }
        val totalSamples = perQuizCounts.sumOf { it.second }
        val (delta, direction) = computeSplitDelta(perQuizCounts)
        return SkillPillarTrend(
            pillar = pillar,
            sampleCount = totalSamples,
            successCount = totalSuccess,
            accuracyPercent = toPercentOrNull(totalSuccess, totalSamples),
            recentDeltaPercent = delta,
            direction = direction,
        )
    }

    private fun buildTranslationPillarTrend(windowQuizzes: List<DailyQuiz>): SkillPillarTrend {
        val perQuizCounts =
            windowQuizzes.mapNotNull { quiz ->
                val eval = quiz.translationEvaluation ?: return@mapNotNull null
                val passed = if (eval.verdict == TranslationVerdict.PASS) 1 else 0
                passed to 1
            }
        val totalSuccess = perQuizCounts.sumOf { it.first }
        val totalSamples = perQuizCounts.size
        val (delta, direction) = computeSplitDelta(perQuizCounts)
        return SkillPillarTrend(
            pillar = SkillPillar.TRANSLATION,
            sampleCount = totalSamples,
            successCount = totalSuccess,
            accuracyPercent = toPercentOrNull(totalSuccess, totalSamples),
            recentDeltaPercent = delta,
            direction = direction,
        )
    }

    private fun computeSplitDelta(perQuizCounts: List<Pair<Int, Int>>): Pair<Int?, TrendDirection> {
        if (perQuizCounts.size < 2) {
            return null to TrendDirection.INSUFFICIENT_DATA
        }
        val splitIndex = perQuizCounts.size / 2
        val earlier = perQuizCounts.subList(0, splitIndex)
        val recent = perQuizCounts.subList(splitIndex, perQuizCounts.size)
        val earlierPct = toPercentOrNull(earlier.sumOf { it.first }, earlier.sumOf { it.second })
        val recentPct = toPercentOrNull(recent.sumOf { it.first }, recent.sumOf { it.second })
        if (earlierPct == null || recentPct == null) {
            return null to TrendDirection.INSUFFICIENT_DATA
        }
        val delta = recentPct - earlierPct
        val direction =
            when {
                delta >= DELTA_SIGNIFICANCE_THRESHOLD -> TrendDirection.IMPROVING
                delta <= -DELTA_SIGNIFICANCE_THRESHOLD -> TrendDirection.DECLINING
                else -> TrendDirection.STEADY
            }
        return delta to direction
    }

    private fun buildPriorityWeaknesses(windowQuizzes: List<DailyQuiz>): List<PriorityWeakness> {
        val candidates = ArrayList<PriorityWeakness>()
        val allAnsweredMcqs = windowQuizzes.flatMap { it.questions }.filter { it.isAnswered }

        QuestionCategory.entries.forEach { category ->
            val pillar = SkillPillar.fromCategory(category)
            val focusCandidates = collectMcqFocusWeaknesses(allAnsweredMcqs, category, pillar)
            if (focusCandidates.isNotEmpty()) {
                candidates.addAll(focusCandidates)
            } else {
                collectCategoryFallbackWeakness(allAnsweredMcqs, category, pillar)?.let { candidates.add(it) }
            }
        }

        val evaluatedTranslations = windowQuizzes.mapNotNull { it.translationEvaluation }
        if (evaluatedTranslations.size >= MIN_TRANSLATION_SAMPLE_COUNT) {
            val translationFocusCandidates = collectTranslationFocusWeaknesses(evaluatedTranslations)
            if (translationFocusCandidates.isNotEmpty()) {
                candidates.addAll(translationFocusCandidates)
            } else {
                collectTranslationFallbackWeakness(evaluatedTranslations)?.let { candidates.add(it) }
            }
        }

        return candidates
            .sortedWith(
                compareBy<PriorityWeakness> { it.accuracyPercent }
                    .thenByDescending { it.missedCount }
                    .thenBy { it.pillar.ordinal }
                    .thenBy { it.focusArea?.ordinal ?: -1 },
            ).take(MAX_PRIORITY_WEAKNESSES)
    }

    private fun collectMcqFocusWeaknesses(
        answeredMcqs: List<McqQuestion>,
        category: QuestionCategory,
        pillar: SkillPillar,
    ): List<PriorityWeakness> =
        FocusArea.entriesForCategory(category).mapNotNull { focusArea ->
            val inFocus = answeredMcqs.filter { it.focusArea == focusArea }
            if (inFocus.size < MIN_MCQ_SAMPLE_COUNT) return@mapNotNull null
            val correct = inFocus.count { it.isCorrect }
            val accuracy = toPercentOrNull(correct, inFocus.size) ?: return@mapNotNull null
            if (accuracy >= WEAKNESS_ACCURACY_THRESHOLD) return@mapNotNull null
            PriorityWeakness(
                pillar = pillar,
                focusArea = focusArea,
                title = focusArea.displayLabel,
                subtitle = pillar.displayLabel,
                accuracyPercent = accuracy,
                missedCount = inFocus.size - correct,
                totalCount = inFocus.size,
                reinforcementTipZh = focusArea.reinforcementTipZh,
            )
        }

    private fun collectCategoryFallbackWeakness(
        answeredMcqs: List<McqQuestion>,
        category: QuestionCategory,
        pillar: SkillPillar,
    ): PriorityWeakness? {
        val inCategory = answeredMcqs.filter { it.category == category }
        if (inCategory.size < MIN_MCQ_SAMPLE_COUNT) return null
        val correct = inCategory.count { it.isCorrect }
        val accuracy = toPercentOrNull(correct, inCategory.size) ?: return null
        if (accuracy >= WEAKNESS_ACCURACY_THRESHOLD) return null
        return PriorityWeakness(
            pillar = pillar,
            focusArea = null,
            title = pillar.displayLabel,
            subtitle = CATEGORY_OVERALL_SUBTITLE,
            accuracyPercent = accuracy,
            missedCount = inCategory.size - correct,
            totalCount = inCategory.size,
            reinforcementTipZh = pillar.reinforcementTipZh,
        )
    }

    private fun collectTranslationFocusWeaknesses(
        evaluations: List<com.dailydraft.app.domain.model.TranslationEvaluation>,
    ): List<PriorityWeakness> {
        val total = evaluations.size
        return FocusArea.translationEntries.mapNotNull { focusArea ->
            val missed =
                evaluations.count { eval ->
                    eval.verdict != TranslationVerdict.PASS && focusArea in eval.weakFocusAreas
                }
            if (missed <= 0) return@mapNotNull null
            val accuracy = toPercentOrNull(total - missed, total) ?: return@mapNotNull null
            if (accuracy >= WEAKNESS_ACCURACY_THRESHOLD) return@mapNotNull null
            PriorityWeakness(
                pillar = SkillPillar.TRANSLATION,
                focusArea = focusArea,
                title = focusArea.displayLabel,
                subtitle = SkillPillar.TRANSLATION.displayLabel,
                accuracyPercent = accuracy,
                missedCount = missed,
                totalCount = total,
                reinforcementTipZh = focusArea.reinforcementTipZh,
            )
        }
    }

    private fun collectTranslationFallbackWeakness(
        evaluations: List<com.dailydraft.app.domain.model.TranslationEvaluation>,
    ): PriorityWeakness? {
        val total = evaluations.size
        val passed = evaluations.count { it.verdict == TranslationVerdict.PASS }
        val accuracy = toPercentOrNull(passed, total) ?: return null
        if (accuracy >= WEAKNESS_ACCURACY_THRESHOLD) return null
        return PriorityWeakness(
            pillar = SkillPillar.TRANSLATION,
            focusArea = null,
            title = SkillPillar.TRANSLATION.displayLabel,
            subtitle = TRANSLATION_OVERALL_SUBTITLE,
            accuracyPercent = accuracy,
            missedCount = total - passed,
            totalCount = total,
            reinforcementTipZh = SkillPillar.TRANSLATION.reinforcementTipZh,
        )
    }

    private fun toPercentOrNull(
        numerator: Int,
        denominator: Int,
    ): Int? {
        if (denominator <= 0) return null
        return ((numerator * PERCENT_MULTIPLIER) / denominator).roundToInt()
    }
}
