package com.dailydraft.app.domain.quiz

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.FocusArea
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.QuestionCategory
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

data class QuizGenerationContext(
    val targetBand: TargetBand,
    val categoryBands: Map<QuestionCategory, AdaptiveBand> =
        QuestionCategory.entries.associateWith { AdaptiveBand.fromTargetBand(targetBand) },
    val translationBand: AdaptiveBand = AdaptiveBand.fromTargetBand(targetBand),
    val weakFocusAreas: List<FocusArea> = emptyList(),
    val targetVocabularyWords: List<String> = emptyList(),
) {
    companion object {
        const val MAX_TARGET_VOCABULARY_WORDS = 5
    }
}

data class VocabularyLookupItem(
    val word: String,
    val partOfSpeech: String,
    val meaningZh: String,
    val collocationOrExample: String = "",
)

interface QuizAiClient {
    suspend fun generateDailyQuiz(
        context: QuizGenerationContext,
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

    suspend fun lookupVocabularyWords(
        words: List<String>,
        targetBand: TargetBand,
        modelId: String,
        apiKey: String,
    ): QuizAiResult<List<VocabularyLookupItem>>

    suspend fun testConnection(
        modelId: String,
        apiKey: String,
    ): QuizAiResult<Unit>
}
