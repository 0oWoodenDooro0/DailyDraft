package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationPrompt
import com.dailydraft.app.domain.model.TranslationVerdict

sealed interface QuizAiResult<out T> {
    data class Success<T>(
        val value: T,
    ) : QuizAiResult<T>

    data class Failure(
        val error: QuizAiError,
    ) : QuizAiResult<Nothing>
}

data class GeneratedDailyQuiz(
    val questions: List<McqQuestion>,
    val translationPrompt: TranslationPrompt,
)

data class TranslationEvaluationResult(
    val verdict: TranslationVerdict,
    val feedbackZh: String,
    val tipsZh: List<String>,
    val referenceTranslations: List<String>,
    val weakFocusAreas: List<FocusArea> = emptyList(),
)

interface QuizAiClient {
    suspend fun generateDailyQuiz(
        targetBand: TargetBand,
        modelId: String,
        apiKey: String,
    ): QuizAiResult<GeneratedDailyQuiz>

    suspend fun evaluateTranslation(
        chinesePrompt: String,
        userTranslation: String,
        referenceTranslations: List<String>,
        targetBand: TargetBand,
        modelId: String,
        apiKey: String,
    ): QuizAiResult<TranslationEvaluationResult>

    suspend fun testConnection(
        modelId: String,
        apiKey: String,
    ): QuizAiResult<Unit>
}
