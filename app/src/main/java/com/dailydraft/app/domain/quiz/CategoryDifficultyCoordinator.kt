package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Clock

class CategoryDifficultyCoordinator(
    private val dailyQuizRepository: DailyQuizRepository,
    private val categoryDifficultyRepository: CategoryDifficultyRepository,
    private val quizSettingsRepository: QuizSettingsRepository,
    private val transactionRunner: TransactionRunner,
    private val clock: Clock,
) {
    fun observeAll(): Flow<List<CategoryDifficulty>> = categoryDifficultyRepository.observeAll()

    fun observeSnapshot(): Flow<CategoryDifficultySnapshot> =
        combine(
            categoryDifficultyRepository.observeAll(),
            dailyQuizRepository.observeAll(),
            quizSettingsRepository.observeQuizSettings(),
        ) { difficulties, quizzes, settings ->
            AdaptiveDifficultyCalculator.buildSnapshot(
                states = difficulties,
                allQuizzes = quizzes,
                targetBand = settings.targetBand,
            )
        }

    suspend fun getSnapshot(allQuizzes: List<DailyQuiz>? = null): CategoryDifficultySnapshot {
        val difficulties = categoryDifficultyRepository.getAll()
        val quizzes = allQuizzes ?: dailyQuizRepository.getAll()
        val targetBand = quizSettingsRepository.getQuizSettings().targetBand
        return AdaptiveDifficultyCalculator.buildSnapshot(
            states = difficulties,
            allQuizzes = quizzes,
            targetBand = targetBand,
        )
    }

    suspend fun ensureInitialized(): List<CategoryDifficulty> =
        transactionRunner.runInTransaction {
            ensureInitializedLocked(quizSettingsRepository.getQuizSettings().targetBand)
        }

    suspend fun clampToTargetBand(newTargetBand: TargetBand): List<CategoryDifficulty> =
        transactionRunner.runInTransaction {
            val base = ensureInitializedLocked(newTargetBand)
            val clamped =
                AdaptiveDifficultyCalculator.clampToTargetBand(
                    currentStates = base,
                    newTargetBand = newTargetBand,
                    updatedAt = clock.millis(),
                )
            categoryDifficultyRepository.upsertAll(clamped)
            clamped
        }

    suspend fun resetToTargetBand(targetBand: TargetBand): List<CategoryDifficulty> =
        transactionRunner.runInTransaction {
            val reset =
                AdaptiveDifficultyCalculator.resetToTargetBand(
                    targetBand = targetBand,
                    updatedAt = clock.millis(),
                )
            categoryDifficultyRepository.upsertAll(reset)
            reset
        }

    suspend fun updateOnCompletionIfNeeded(
        previous: DailyQuiz,
        updated: DailyQuiz,
    ) {
        val completedAtMillis = updated.completedAt
        if (previous.completedAt != null || completedAtMillis == null) return
        val existing = categoryDifficultyRepository.getAll()
        val targetBand = quizSettingsRepository.getQuizSettings().targetBand
        val baseStates =
            if (existing.isEmpty()) {
                val priorQuizzes =
                    dailyQuizRepository
                        .getAll()
                        .filter { it.dateKey != updated.dateKey && it.isCompleted }
                AdaptiveDifficultyCalculator.replayHistory(
                    allQuizzes = priorQuizzes,
                    targetBand = targetBand,
                    updatedAt = completedAtMillis,
                )
            } else {
                existing
            }
        val nextStates =
            AdaptiveDifficultyCalculator.applyQuizCompletion(
                currentStates = baseStates,
                completedQuiz = updated,
                targetBand = targetBand,
                updatedAt = completedAtMillis,
            )
        categoryDifficultyRepository.upsertAll(nextStates)
    }

    suspend fun revertVocabularyStepUpForQuizIfNeeded(
        quiz: DailyQuiz,
        questionCategory: QuestionCategory,
        todayDateKey: String,
    ) {
        val completedAt = quiz.completedAt ?: return
        if (questionCategory != QuestionCategory.VOCABULARY || quiz.dateKey != todayDateKey) return
        val existing = categoryDifficultyRepository.getAll()
        if (existing.isEmpty()) return
        val reverted =
            AdaptiveDifficultyCalculator.revertVocabularyStepUpIfEligible(
                currentStates = existing,
                completedAtMillis = completedAt,
                updatedAt = clock.millis(),
            ) ?: return
        categoryDifficultyRepository.upsertAll(reverted)
    }

    private suspend fun ensureInitializedLocked(targetBand: TargetBand): List<CategoryDifficulty> {
        val existing = categoryDifficultyRepository.getAll()
        if (existing.isNotEmpty()) {
            return existing
        }
        val seeded =
            AdaptiveDifficultyCalculator.replayHistory(
                allQuizzes = dailyQuizRepository.getAll(),
                targetBand = targetBand,
                updatedAt = clock.millis(),
            )
        categoryDifficultyRepository.upsertAll(seeded)
        return seeded
    }
}
