package com.dailydraft.app.data.local.mapper

import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.model.TranslationEvaluation
import com.dailydraft.app.domain.model.TranslationPrompt
import kotlinx.serialization.json.Json

object DailyQuizEntityMapper {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun DailyQuizEntity.toDomain(): DailyQuiz =
        DailyQuiz(
            dateKey = dateKey,
            targetBand = TargetBand.valueOf(targetBand),
            questions = json.decodeFromString<List<McqQuestion>>(questionsJson),
            translationPrompt = json.decodeFromString<TranslationPrompt>(translationPromptJson),
            translationAnswer = translationAnswer,
            translationEvaluation =
                translationEvaluationJson?.let { raw ->
                    json.decodeFromString<TranslationEvaluation>(raw)
                },
            selfChecked = selfChecked,
            generationModelId = generationModelId,
            createdAt = createdAt,
            completedAt = completedAt,
            categoryBands = json.decodeFromString(categoryBandsJson),
            targetVocabularyWords = json.decodeFromString(targetVocabularyWordsJson),
        )

    fun DailyQuiz.toEntity(): DailyQuizEntity =
        DailyQuizEntity(
            dateKey = dateKey,
            targetBand = targetBand.name,
            questionsJson = json.encodeToString(questions),
            translationPromptJson = json.encodeToString(translationPrompt),
            translationAnswer = translationAnswer,
            translationEvaluationJson =
                translationEvaluation?.let { evaluation ->
                    json.encodeToString(evaluation)
                },
            selfChecked = selfChecked,
            generationModelId = generationModelId,
            createdAt = createdAt,
            completedAt = completedAt,
            categoryBandsJson = json.encodeToString(categoryBands),
            targetVocabularyWordsJson = json.encodeToString(targetVocabularyWords),
        )
}
