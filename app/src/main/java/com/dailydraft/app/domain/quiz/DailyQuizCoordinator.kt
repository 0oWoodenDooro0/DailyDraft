package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock

sealed interface DailyQuizLoadResult {
    data class Ready(
        val quiz: DailyQuiz,
    ) : DailyQuizLoadResult

    data object MissingApiKey : DailyQuizLoadResult

    data class AlreadyCompleted(
        val quiz: DailyQuiz,
    ) : DailyQuizLoadResult

    data class Error(
        val error: QuizAiError,
    ) : DailyQuizLoadResult
}

sealed interface TranslationSubmitResult {
    data class Success(
        val quiz: DailyQuiz,
    ) : TranslationSubmitResult

    data object BlankInput : TranslationSubmitResult

    data object MissingApiKey : TranslationSubmitResult

    data object QuizNotFound : TranslationSubmitResult

    data object QuizReplaced : TranslationSubmitResult

    data class Error(
        val error: QuizAiError,
    ) : TranslationSubmitResult
}

class DailyQuizCoordinator(
    private val dailyQuizRepository: DailyQuizRepository,
    private val categoryDifficultyCoordinator: CategoryDifficultyCoordinator,
    private val vocabularyBankCoordinator: VocabularyBankCoordinator,
    private val quizSettingsRepository: QuizSettingsRepository,
    private val apiKeyStore: ApiKeyStore,
    private val quizAiClient: QuizAiClient,
    private val transactionRunner: TransactionRunner,
    private val clock: Clock,
) {
    private val generationMutex = Mutex()

    fun todayDateKey(): String =
        clock
            .instant()
            .atZone(clock.zone)
            .toLocalDate()
            .toString()

    fun observeTodayQuiz(): Flow<DailyQuiz?> = dailyQuizRepository.observeByDate(todayDateKey())

    fun observeAllQuizzes(): Flow<List<DailyQuiz>> = dailyQuizRepository.observeAll()

    fun observeQuizByDate(dateKey: String): Flow<DailyQuiz?> = dailyQuizRepository.observeByDate(dateKey)

    fun hasApiKey(): Boolean = apiKeyStore.hasApiKey()

    suspend fun ensureTodayQuizLoaded(): DailyQuizLoadResult =
        generationMutex.withLock {
            categoryDifficultyCoordinator.ensureInitialized()
            val dateKey = todayDateKey()
            dailyQuizRepository.getByDate(dateKey)?.let { cached ->
                return@withLock DailyQuizLoadResult.Ready(cached)
            }
            generateAndSaveQuiz(dateKey = dateKey, rejectIfCompleted = false)
        }

    suspend fun regenerateTodayQuiz(): DailyQuizLoadResult =
        generationMutex.withLock {
            categoryDifficultyCoordinator.ensureInitialized()
            val dateKey = todayDateKey()
            val existing = dailyQuizRepository.getByDate(dateKey)
            if (existing != null && existing.isCompleted) {
                return@withLock DailyQuizLoadResult.AlreadyCompleted(existing)
            }
            generateAndSaveQuiz(dateKey = dateKey, rejectIfCompleted = true)
        }

    suspend fun answerMcq(
        dateKey: String,
        questionIndex: Int,
        selectedOptionIndex: Int,
    ): DailyQuiz? {
        if (selectedOptionIndex !in VALID_OPTION_RANGE) {
            return dailyQuizRepository.getByDate(dateKey)
        }
        return transactionRunner.runInTransaction {
            val quiz = dailyQuizRepository.getByDate(dateKey) ?: return@runInTransaction null
            val targetPosition = quiz.questions.indexOfFirst { it.index == questionIndex }
            if (targetPosition < 0) return@runInTransaction quiz

            val existingQuestion = quiz.questions[targetPosition]
            if (existingQuestion.isAnswered) return@runInTransaction quiz

            val updatedQuestions =
                quiz.questions.toMutableList().apply {
                    this[targetPosition] = existingQuestion.copy(selectedOptionIndex = selectedOptionIndex)
                }
            val updated = withAutoCompletedAt(quiz.copy(questions = updatedQuestions))
            dailyQuizRepository.upsert(updated)
            onQuizCompletedIfNeeded(previous = quiz, updated = updated)
            updated
        }
    }

    suspend fun updateTranslationDraft(
        dateKey: String,
        draft: String,
    ): DailyQuiz? =
        transactionRunner.runInTransaction {
            val quiz = dailyQuizRepository.getByDate(dateKey) ?: return@runInTransaction null
            val updated = quiz.copy(translationAnswer = draft)
            dailyQuizRepository.upsert(updated)
            updated
        }

    suspend fun submitTranslationForEvaluation(
        dateKey: String,
        userTranslation: String,
    ): TranslationSubmitResult {
        val trimmed = userTranslation.trim()
        if (trimmed.isEmpty()) {
            return TranslationSubmitResult.BlankInput
        }
        val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            return TranslationSubmitResult.MissingApiKey
        }

        val quizWithDraft =
            transactionRunner.runInTransaction {
                val existing = dailyQuizRepository.getByDate(dateKey) ?: return@runInTransaction null
                val drafted = existing.copy(translationAnswer = trimmed)
                dailyQuizRepository.upsert(drafted)
                drafted
            } ?: return TranslationSubmitResult.QuizNotFound

        val settings = quizSettingsRepository.getQuizSettings()
        val evalModelId = settings.translationEvaluatorModelId
        val evalResult =
            quizAiClient.evaluateTranslation(
                chinesePrompt = quizWithDraft.translationPrompt.chinesePrompt,
                userTranslation = trimmed,
                referenceTranslations = quizWithDraft.translationPrompt.referenceTranslations,
                targetBand = quizWithDraft.targetBand,
                modelId = evalModelId,
                apiKey = apiKey,
            )

        return when (evalResult) {
            is QuizAiResult.Failure -> {
                if (evalResult.error is QuizAiError.MissingApiKey) {
                    TranslationSubmitResult.MissingApiKey
                } else {
                    TranslationSubmitResult.Error(evalResult.error)
                }
            }

            is QuizAiResult.Success -> {
                val value = evalResult.value
                transactionRunner.runInTransaction {
                    val latest =
                        dailyQuizRepository.getByDate(dateKey)
                            ?: return@runInTransaction TranslationSubmitResult.QuizNotFound
                    if (latest.createdAt != quizWithDraft.createdAt ||
                        latest.translationPrompt != quizWithDraft.translationPrompt
                    ) {
                        return@runInTransaction TranslationSubmitResult.QuizReplaced
                    }
                    val evaluation =
                        TranslationEvaluation(
                            verdict = value.verdict,
                            feedbackZh = value.feedbackZh,
                            tipsZh = value.tipsZh,
                            referenceTranslations = value.referenceTranslations,
                            evaluatedAt = clock.millis(),
                            modelId = evalModelId,
                            weakFocusAreas = value.weakFocusAreas,
                        )
                    val updated = withAutoCompletedAt(latest.copy(translationEvaluation = evaluation))
                    dailyQuizRepository.upsert(updated)
                    onQuizCompletedIfNeeded(previous = latest, updated = updated)
                    TranslationSubmitResult.Success(updated)
                }
            }
        }
    }

    suspend fun revealSelfCheck(
        dateKey: String,
        currentDraft: String,
    ): DailyQuiz? =
        transactionRunner.runInTransaction {
            val quiz = dailyQuizRepository.getByDate(dateKey) ?: return@runInTransaction null
            val updated = withAutoCompletedAt(quiz.copy(translationAnswer = currentDraft, selfChecked = true))
            dailyQuizRepository.upsert(updated)
            onQuizCompletedIfNeeded(previous = quiz, updated = updated)
            updated
        }

    private suspend fun generateAndSaveQuiz(
        dateKey: String,
        rejectIfCompleted: Boolean,
    ): DailyQuizLoadResult {
        val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
        if (apiKey.isEmpty()) {
            return DailyQuizLoadResult.MissingApiKey
        }
        val settings = quizSettingsRepository.getQuizSettings()
        val modelId = settings.quizGeneratorModelId
        val allQuizzes = dailyQuizRepository.getAll()
        val difficultySnapshot = categoryDifficultyCoordinator.getSnapshot(allQuizzes)
        val weakFocusAreas =
            WeaknessTrendCalculator
                .calculateTrend(allQuizzes = allQuizzes, window = TrendWindow.RECENT_7)
                .priorityWeaknesses
                .mapNotNull { it.focusArea }
                .distinct()
        val targetVocabularyWords =
            vocabularyBankCoordinator
                .selectDueWordsForQuiz(limit = QuizGenerationContext.MAX_TARGET_VOCABULARY_WORDS)
                .map { it.displayWord }
        val generationContext =
            QuizGenerationContext(
                targetBand = settings.targetBand,
                categoryBands = QuestionCategory.entries.associateWith { difficultySnapshot.bandFor(it) },
                translationBand = difficultySnapshot.translationBand,
                weakFocusAreas = weakFocusAreas,
                targetVocabularyWords = targetVocabularyWords,
            )
        val result =
            quizAiClient.generateDailyQuiz(
                context = generationContext,
                modelId = modelId,
                apiKey = apiKey,
            )

        return when (result) {
            is QuizAiResult.Failure -> {
                if (result.error is QuizAiError.MissingApiKey) {
                    DailyQuizLoadResult.MissingApiKey
                } else {
                    DailyQuizLoadResult.Error(result.error)
                }
            }

            is QuizAiResult.Success -> {
                val generated = result.value
                val newQuiz =
                    DailyQuiz(
                        dateKey = dateKey,
                        targetBand = settings.targetBand,
                        questions = generated.questions,
                        translationPrompt = generated.translationPrompt,
                        generationModelId = modelId,
                        createdAt = clock.millis(),
                        categoryBands = difficultySnapshot.categoryBandValues(),
                        targetVocabularyWords = targetVocabularyWords,
                    )
                persistGeneratedQuiz(dateKey, newQuiz, rejectIfCompleted)
            }
        }
    }

    private suspend fun onQuizCompletedIfNeeded(
        previous: DailyQuiz,
        updated: DailyQuiz,
    ) {
        if (previous.completedAt != null || updated.completedAt == null) return
        categoryDifficultyCoordinator.updateOnCompletionIfNeeded(previous = previous, updated = updated)
        val bankedWords = vocabularyBankCoordinator.getAll().map { it.normalizedWord }.toSet()
        val outcomes = QuizVocabularyEncounterMatcher.collectEncounterOutcomes(updated, bankedWords)
        if (outcomes.isNotEmpty()) {
            vocabularyBankCoordinator.recordQuizEncounters(outcomes)
        }
    }

    private suspend fun persistGeneratedQuiz(
        dateKey: String,
        newQuiz: DailyQuiz,
        rejectIfCompleted: Boolean,
    ): DailyQuizLoadResult =
        transactionRunner.runInTransaction {
            if (rejectIfCompleted) {
                val current = dailyQuizRepository.getByDate(dateKey)
                if (current != null && current.isCompleted) {
                    return@runInTransaction DailyQuizLoadResult.AlreadyCompleted(current)
                }
            }
            dailyQuizRepository.upsert(newQuiz)
            DailyQuizLoadResult.Ready(newQuiz)
        }

    private fun withAutoCompletedAt(quiz: DailyQuiz): DailyQuiz =
        if (quiz.allMcqsAnswered && quiz.isTranslationDone && quiz.completedAt == null) {
            quiz.copy(completedAt = clock.millis())
        } else {
            quiz
        }

    private companion object {
        val VALID_OPTION_RANGE = 0 until QuizGenerationResponseParser.EXPECTED_OPTION_COUNT
    }
}
