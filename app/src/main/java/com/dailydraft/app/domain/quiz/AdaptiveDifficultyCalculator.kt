package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationVerdict
import kotlin.math.roundToInt

object AdaptiveDifficultyCalculator {
    const val STEP_DOWN_THRESHOLD_PERCENT = 60
    const val HIGH_SCORE_THRESHOLD_PERCENT = 80
    const val REQUIRED_HIGH_SCORE_STREAK = 2
    private const val PERCENT_MULTIPLIER = 100.0
    private const val NEEDS_WORK_ADJUSTMENT = -0.5

    fun initialStates(
        targetBand: TargetBand,
        updatedAt: Long = 0L,
    ): List<CategoryDifficulty> {
        val band = AdaptiveBand.fromTargetBand(targetBand)
        return QuestionCategory.entries.map { category ->
            CategoryDifficulty(
                category = category,
                currentBand = band,
                consecutiveHighScoreCount = 0,
                lastScorePercent = null,
                lastDelta = DifficultyDelta.HELD,
                updatedAt = updatedAt,
            )
        }
    }

    fun applyQuizCompletion(
        currentStates: List<CategoryDifficulty>,
        completedQuiz: DailyQuiz,
        targetBand: TargetBand,
        updatedAt: Long,
    ): List<CategoryDifficulty> {
        if (!completedQuiz.isCompleted) {
            return normalizeStates(currentStates, targetBand, updatedAt)
        }
        val ceiling = AdaptiveBand.fromTargetBand(targetBand)
        val byCategory = currentStates.associateBy { it.category }
        val vocabularyLocked =
            completedQuiz.questions.any { question ->
                question.category == QuestionCategory.VOCABULARY && question.unfamiliarWords.isNotEmpty()
            }

        return QuestionCategory.entries.map { category ->
            val current =
                byCategory[category]
                    ?: CategoryDifficulty(
                        category = category,
                        currentBand = ceiling,
                        updatedAt = updatedAt,
                    )
            val answered = completedQuiz.questions.filter { it.category == category && it.isAnswered }
            if (answered.isEmpty()) {
                return@map current
            }
            val correctCount = answered.count { it.isCorrect }
            val scorePercent = ((correctCount * PERCENT_MULTIPLIER) / answered.size).roundToInt()
            val isLocked = category == QuestionCategory.VOCABULARY && vocabularyLocked
            transitionCategory(
                current = current,
                scorePercent = scorePercent,
                ceiling = ceiling,
                isLocked = isLocked,
                updatedAt = updatedAt,
            )
        }
    }

    fun replayHistory(
        allQuizzes: List<DailyQuiz>,
        targetBand: TargetBand,
        updatedAt: Long = 0L,
    ): List<CategoryDifficulty> {
        val completed =
            allQuizzes
                .asSequence()
                .filter { it.isCompleted }
                .distinctBy { it.dateKey }
                .sortedWith(compareBy<DailyQuiz> { it.dateKey }.thenBy { it.completedAt ?: 0L })
                .toList()

        return completed.fold(initialStates(targetBand, updatedAt)) { acc, quiz ->
            applyQuizCompletion(
                currentStates = acc,
                completedQuiz = quiz,
                targetBand = targetBand,
                updatedAt = quiz.completedAt ?: updatedAt,
            )
        }
    }

    fun clampToTargetBand(
        currentStates: List<CategoryDifficulty>,
        newTargetBand: TargetBand,
        updatedAt: Long,
    ): List<CategoryDifficulty> {
        val ceiling = AdaptiveBand.fromTargetBand(newTargetBand)
        val byCategory = currentStates.associateBy { it.category }
        return QuestionCategory.entries.map { category ->
            val current =
                byCategory[category]
                    ?: return@map CategoryDifficulty(
                        category = category,
                        currentBand = ceiling,
                        updatedAt = updatedAt,
                    )
            val clamped = current.currentBand.clampTo(ceiling)
            if (clamped.tenths < current.currentBand.tenths) {
                current.copy(
                    currentBand = clamped,
                    consecutiveHighScoreCount = 0,
                    lastDelta = DifficultyDelta.HELD,
                    updatedAt = updatedAt,
                )
            } else {
                current
            }
        }
    }

    fun resetToTargetBand(
        targetBand: TargetBand,
        updatedAt: Long,
    ): List<CategoryDifficulty> = initialStates(targetBand = targetBand, updatedAt = updatedAt)

    fun revertVocabularyStepUpIfEligible(
        currentStates: List<CategoryDifficulty>,
        completedAtMillis: Long,
        updatedAt: Long,
    ): List<CategoryDifficulty>? {
        val vocabIndex = currentStates.indexOfFirst { it.category == QuestionCategory.VOCABULARY }
        if (vocabIndex < 0) return null
        val vocabState = currentStates[vocabIndex]
        if (vocabState.updatedAt < completedAtMillis) {
            return null
        }
        val canRevertStepUp =
            vocabState.lastDelta == DifficultyDelta.STEPPED_UP &&
                vocabState.currentBand != AdaptiveBand.BAND_5_0
        val canClearHighScoreStreak =
            vocabState.lastDelta == DifficultyDelta.HELD &&
                vocabState.consecutiveHighScoreCount > 0
        if (!canRevertStepUp && !canClearHighScoreStreak) {
            return null
        }
        val reverted =
            vocabState.copy(
                currentBand = if (canRevertStepUp) vocabState.currentBand.stepDown() else vocabState.currentBand,
                consecutiveHighScoreCount = 0,
                lastDelta = DifficultyDelta.HELD,
                updatedAt = updatedAt,
            )
        return currentStates.toMutableList().apply { this[vocabIndex] = reverted }
    }

    fun deriveTranslationBand(
        categoryDifficulties: List<CategoryDifficulty>,
        latestEvaluatedVerdict: TranslationVerdict?,
        targetBand: TargetBand,
    ): AdaptiveBand {
        val ceiling = AdaptiveBand.fromTargetBand(targetBand)
        val byCategory = categoryDifficulties.associateBy { it.category }
        val mean =
            QuestionCategory.entries
                .map { category -> byCategory[category]?.currentBand?.numericValue ?: ceiling.numericValue }
                .average()
        val adjustment =
            when (latestEvaluatedVerdict) {
                TranslationVerdict.NEEDS_WORK -> NEEDS_WORK_ADJUSTMENT

                TranslationVerdict.CLOSE,
                TranslationVerdict.PASS,
                null,
                -> 0.0
            }
        return AdaptiveBand.nearestHalfBand(mean + adjustment, ceiling = ceiling)
    }

    fun latestEvaluatedTranslationVerdict(allQuizzes: List<DailyQuiz>): TranslationVerdict? =
        allQuizzes
            .asSequence()
            .filter { it.translationEvaluation != null }
            .sortedWith(
                compareByDescending<DailyQuiz> { it.dateKey }
                    .thenByDescending { it.translationEvaluation?.evaluatedAt ?: 0L },
            ).firstOrNull()
            ?.translationEvaluation
            ?.verdict

    fun buildSnapshot(
        states: List<CategoryDifficulty>,
        allQuizzes: List<DailyQuiz>,
        targetBand: TargetBand,
    ): CategoryDifficultySnapshot {
        val normalized = normalizeStates(states, targetBand, updatedAt = 0L)
        val latestVerdict = latestEvaluatedTranslationVerdict(allQuizzes)
        return CategoryDifficultySnapshot(
            categories = normalized.associateBy { it.category },
            targetBand = targetBand,
            translationBand =
                deriveTranslationBand(
                    categoryDifficulties = normalized,
                    latestEvaluatedVerdict = latestVerdict,
                    targetBand = targetBand,
                ),
        )
    }

    private fun normalizeStates(
        states: List<CategoryDifficulty>,
        targetBand: TargetBand,
        updatedAt: Long,
    ): List<CategoryDifficulty> {
        val ceiling = AdaptiveBand.fromTargetBand(targetBand)
        val byCategory = states.associateBy { it.category }
        return QuestionCategory.entries.map { category ->
            byCategory[category] ?: CategoryDifficulty(
                category = category,
                currentBand = ceiling,
                updatedAt = updatedAt,
            )
        }
    }

    private fun transitionCategory(
        current: CategoryDifficulty,
        scorePercent: Int,
        ceiling: AdaptiveBand,
        isLocked: Boolean,
        updatedAt: Long,
    ): CategoryDifficulty {
        val clampedCurrent = current.currentBand.clampTo(ceiling)
        return when {
            scorePercent < STEP_DOWN_THRESHOLD_PERCENT -> {
                val steppedDown = clampedCurrent.stepDown()
                val delta =
                    if (steppedDown.tenths < current.currentBand.tenths) {
                        DifficultyDelta.STEPPED_DOWN
                    } else {
                        DifficultyDelta.HELD
                    }
                CategoryDifficulty(
                    category = current.category,
                    currentBand = steppedDown,
                    consecutiveHighScoreCount = 0,
                    lastScorePercent = scorePercent,
                    lastDelta = delta,
                    updatedAt = updatedAt,
                )
            }

            scorePercent < HIGH_SCORE_THRESHOLD_PERCENT || isLocked -> {
                CategoryDifficulty(
                    category = current.category,
                    currentBand = clampedCurrent,
                    consecutiveHighScoreCount = 0,
                    lastScorePercent = scorePercent,
                    lastDelta = DifficultyDelta.HELD,
                    updatedAt = updatedAt,
                )
            }

            else -> {
                val nextStreak = current.consecutiveHighScoreCount + 1
                if (nextStreak >= REQUIRED_HIGH_SCORE_STREAK) {
                    val steppedUp = clampedCurrent.stepUp(ceiling)
                    val delta =
                        if (steppedUp.tenths > clampedCurrent.tenths) {
                            DifficultyDelta.STEPPED_UP
                        } else {
                            DifficultyDelta.HELD
                        }
                    CategoryDifficulty(
                        category = current.category,
                        currentBand = steppedUp,
                        consecutiveHighScoreCount = 0,
                        lastScorePercent = scorePercent,
                        lastDelta = delta,
                        updatedAt = updatedAt,
                    )
                } else {
                    CategoryDifficulty(
                        category = current.category,
                        currentBand = clampedCurrent,
                        consecutiveHighScoreCount = nextStreak,
                        lastScorePercent = scorePercent,
                        lastDelta = DifficultyDelta.HELD,
                        updatedAt = updatedAt,
                    )
                }
            }
        }
    }
}
