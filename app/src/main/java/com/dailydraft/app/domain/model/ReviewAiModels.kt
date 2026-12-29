package com.dailydraft.app.domain.model

data class ReviewAiPayload(
    val modelId: String,
    val grammarBand: Double,
    val lexicalBand: Double,
    val corrections: List<GrammarCorrection>,
    val vocabularyUpgrades: List<VocabularyUpgrade>,
    val naturalRewrite: String,
    val dailyFocus: String,
)

sealed class ReviewAiError(
    val isTransient: Boolean,
    val userMessage: String,
) {
    data object MissingApiKey : ReviewAiError(
        isTransient = false,
        userMessage = "Gemini API key is not configured. Add one in Settings.",
    )

    data object InvalidApiKey : ReviewAiError(
        isTransient = false,
        userMessage = "Gemini API key was rejected. Check your key in Settings.",
    )

    data class InvalidModel(
        val modelId: String,
    ) : ReviewAiError(
            isTransient = false,
            userMessage =
                if (modelId.isBlank()) {
                    "Model ID cannot be blank. Check your model settings."
                } else {
                    "Model '$modelId' was not found or is invalid. Check your model settings."
                },
        )

    data object QuotaExceeded : ReviewAiError(
        isTransient = true,
        userMessage = "Gemini API quota or rate limit exceeded. Please try again later.",
    )

    data object ServiceUnavailable : ReviewAiError(
        isTransient = true,
        userMessage = "Gemini service is temporarily unavailable. Please try again later.",
    )

    data object NetworkTimeout : ReviewAiError(
        isTransient = true,
        userMessage = "Request to Gemini timed out. Please try again.",
    )

    data object Offline : ReviewAiError(
        isTransient = true,
        userMessage = "No internet connection. Your entry can be reviewed once you are back online.",
    )

    data class MalformedResponse(
        val reason: String,
    ) : ReviewAiError(
            isTransient = false,
            userMessage = "Received an unexpected response format from Gemini: $reason",
        )

    data class UnknownError(
        val httpCode: Int? = null,
        val detail: String = "Unexpected error",
        val transient: Boolean = false,
    ) : ReviewAiError(
            isTransient = transient,
            userMessage =
                if (httpCode != null) {
                    "Gemini request failed (HTTP $httpCode): $detail"
                } else {
                    "Gemini request failed: $detail"
                },
        )
}

sealed interface ReviewAiResult {
    data class Success(
        val payload: ReviewAiPayload,
    ) : ReviewAiResult

    data class Failure(
        val error: ReviewAiError,
    ) : ReviewAiResult
}

sealed interface ConnectionTestResult {
    data class Success(
        val modelId: String,
        val latencyMs: Long,
    ) : ConnectionTestResult

    data class Failure(
        val error: ReviewAiError,
    ) : ConnectionTestResult
}
