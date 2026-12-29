package com.dailydraft.app.ui.settings

import com.dailydraft.app.domain.backup.RestoreOutcome
import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.review.ApiKeyRedactor
import com.dailydraft.app.domain.review.ReviewAiClient

internal fun sanitizeSecret(
    message: String,
    secret: String,
): String = ApiKeyRedactor.redact(message, secret)

internal fun validateConnectionInputs(
    candidateKey: String,
    standardModel: String,
    deeperModel: String,
): SettingsFeedback? {
    if (candidateKey.isEmpty()) {
        return SettingsFeedback(
            message = ReviewAiError.MissingApiKey.userMessage,
            tone = FeedbackTone.ERROR,
        )
    }
    if (!ReviewSettings.isValidModelId(standardModel)) {
        return SettingsFeedback(
            message = "Standard model: ${ReviewAiError.InvalidModel(standardModel).userMessage}",
            tone = FeedbackTone.ERROR,
        )
    }
    if (!ReviewSettings.isValidModelId(deeperModel)) {
        return SettingsFeedback(
            message = "Deeper model: ${ReviewAiError.InvalidModel(deeperModel).userMessage}",
            tone = FeedbackTone.ERROR,
        )
    }
    return null
}

internal suspend fun probeConfiguredModels(
    reviewAiClient: ReviewAiClient,
    apiKey: String,
    standardModel: String,
    deeperModel: String,
): SettingsFeedback {
    val standardSuccess =
        when (val standardResult = reviewAiClient.testConnection(apiKey, standardModel)) {
            is ConnectionTestResult.Failure -> {
                return connectionFailureFeedback(
                    label = "Standard",
                    modelId = standardModel,
                    userMessage = standardResult.error.userMessage,
                    apiKey = apiKey,
                )
            }

            is ConnectionTestResult.Success -> {
                standardResult
            }
        }

    if (deeperModel == standardModel) {
        return SettingsFeedback(
            message = "Connected to ${standardSuccess.modelId} (${standardSuccess.latencyMs} ms).",
            tone = FeedbackTone.SUCCESS,
        )
    }

    return when (val deeperResult = reviewAiClient.testConnection(apiKey, deeperModel)) {
        is ConnectionTestResult.Failure -> {
            connectionFailureFeedback(
                label = "Deeper",
                modelId = deeperModel,
                userMessage = deeperResult.error.userMessage,
                apiKey = apiKey,
            )
        }

        is ConnectionTestResult.Success -> {
            SettingsFeedback(
                message =
                    "Connected: Standard ${standardSuccess.modelId} " +
                        "(${standardSuccess.latencyMs} ms), " +
                        "Deeper ${deeperResult.modelId} (${deeperResult.latencyMs} ms).",
                tone = FeedbackTone.SUCCESS,
            )
        }
    }
}

internal fun restoreOutcomeFeedback(outcome: RestoreOutcome): SettingsFeedback =
    when (outcome) {
        is RestoreOutcome.Success -> {
            SettingsFeedback(
                message =
                    "Restored ${outcome.summary.entryCount} entries, " +
                        "${outcome.summary.reviewCount} reviews, " +
                        "${outcome.summary.vocabularyCount} vocabulary items, and " +
                        "${outcome.summary.weeklyDigestCount} weekly digests. " +
                        "Your existing API key was kept unchanged.",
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
