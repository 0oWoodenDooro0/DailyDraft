package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.BackupSummary
import com.dailydraft.app.domain.backup.RestoreOutcome
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.QuizSettings
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.review.ApiKeyRedactor

internal fun sanitizeSecret(
    message: String,
    secret: String,
): String = ApiKeyRedactor.redact(message, secret)

internal fun validateConnectionInputs(
    candidateKey: String,
    generatorModel: String,
    evaluatorModel: String,
): SettingsFeedback? {
    if (candidateKey.isEmpty()) {
        return SettingsFeedback(
            message = QuizAiError.MissingApiKey.userMessage,
            tone = FeedbackTone.ERROR,
        )
    }
    if (!QuizSettings.isValidModelId(generatorModel)) {
        return SettingsFeedback(
            message = "Generator model: ${QuizAiError.InvalidModel(generatorModel).userMessage}",
            tone = FeedbackTone.ERROR,
        )
    }
    if (!QuizSettings.isValidModelId(evaluatorModel)) {
        return SettingsFeedback(
            message = "Evaluator model: ${QuizAiError.InvalidModel(evaluatorModel).userMessage}",
            tone = FeedbackTone.ERROR,
        )
    }
    return null
}

internal suspend fun probeConfiguredModels(
    quizAiClient: QuizAiClient,
    apiKey: String,
    generatorModel: String,
    evaluatorModel: String,
): SettingsFeedback {
    val generatorResult = quizAiClient.testConnection(modelId = generatorModel, apiKey = apiKey)
    if (generatorResult is QuizAiResult.Failure) {
        return connectionFailureFeedback(
            label = "Generator",
            modelId = generatorModel,
            userMessage = generatorResult.error.userMessage,
            apiKey = apiKey,
        )
    }

    if (evaluatorModel == generatorModel) {
        return SettingsFeedback(
            message = "Connected to $generatorModel.",
            tone = FeedbackTone.SUCCESS,
        )
    }

    val evaluatorResult = quizAiClient.testConnection(modelId = evaluatorModel, apiKey = apiKey)
    return when (evaluatorResult) {
        is QuizAiResult.Failure -> {
            connectionFailureFeedback(
                label = "Evaluator",
                modelId = evaluatorModel,
                userMessage = evaluatorResult.error.userMessage,
                apiKey = apiKey,
            )
        }

        is QuizAiResult.Success -> {
            SettingsFeedback(
                message = "Connected: Generator $generatorModel, Evaluator $evaluatorModel.",
                tone = FeedbackTone.SUCCESS,
            )
        }
    }
}

internal fun exportSuccessFeedback(summary: BackupSummary): SettingsFeedback {
    val quizCount = summary.dailyQuizCount
    val quizLabel = if (quizCount == 1) "daily quiz" else "daily quizzes"
    val vocabCount = summary.vocabularyEntryCount
    val vocabLabel = if (vocabCount == 1) "vocabulary entry" else "vocabulary entries"
    return SettingsFeedback(
        message =
            "Exported $quizCount $quizLabel (${summary.completedQuizCount} completed) " +
                "and $vocabCount $vocabLabel. Your Gemini API key was excluded for safety.",
        tone = FeedbackTone.SUCCESS,
    )
}

internal fun restoreOutcomeFeedback(outcome: RestoreOutcome): SettingsFeedback =
    when (outcome) {
        is RestoreOutcome.Success -> {
            val quizCount = outcome.summary.dailyQuizCount
            val quizLabel = if (quizCount == 1) "daily quiz" else "daily quizzes"
            val vocabCount = outcome.summary.vocabularyEntryCount
            val vocabLabel = if (vocabCount == 1) "vocabulary entry" else "vocabulary entries"
            SettingsFeedback(
                message =
                    "Restored $quizCount $quizLabel (${outcome.summary.completedQuizCount} completed) " +
                        "and $vocabCount $vocabLabel. Your existing API key was kept unchanged.",
                tone = FeedbackTone.SUCCESS,
            )
        }

        is RestoreOutcome.InvalidBackup -> {
            SettingsFeedback(
                message = outcome.errorMessage,
                tone = FeedbackTone.ERROR,
            )
        }

        is RestoreOutcome.Failure -> {
            SettingsFeedback(
                message = outcome.errorMessage,
                tone = FeedbackTone.ERROR,
            )
        }
    }

private fun connectionFailureFeedback(
    label: String,
    modelId: String,
    userMessage: String,
    apiKey: String,
): SettingsFeedback =
    SettingsFeedback(
        message = "$label model ($modelId): ${sanitizeSecret(userMessage, apiKey)}",
        tone = FeedbackTone.ERROR,
    )
