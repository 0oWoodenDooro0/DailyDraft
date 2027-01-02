package com.dailydraft.app.domain.model

sealed interface QuizAiError {
    val isTransient: Boolean
    val userMessage: String

    data object MissingApiKey : QuizAiError {
        override val isTransient: Boolean = false
        override val userMessage: String = "Gemini API key is not configured. Add one in Settings."
    }

    data object InvalidApiKey : QuizAiError {
        override val isTransient: Boolean = false
        override val userMessage: String = "Gemini API key was rejected. Check your key in Settings."
    }

    data class InvalidModel(
        val modelId: String,
    ) : QuizAiError {
        override val isTransient: Boolean = false
        override val userMessage: String =
            if (modelId.isBlank()) {
                "Model ID cannot be blank. Check your model settings."
            } else {
                "Model '$modelId' was not found or is invalid. Check your model settings."
            }
    }

    data object QuotaExceeded : QuizAiError {
        override val isTransient: Boolean = true
        override val userMessage: String = "Gemini API quota or rate limit exceeded. Please try again later."
    }

    data object ServiceUnavailable : QuizAiError {
        override val isTransient: Boolean = true
        override val userMessage: String = "Gemini service is temporarily unavailable. Please try again later."
    }

    data object NetworkTimeout : QuizAiError {
        override val isTransient: Boolean = true
        override val userMessage: String = "Request to Gemini timed out. Please try again."
    }

    data object Offline : QuizAiError {
        override val isTransient: Boolean = true
        override val userMessage: String = "No internet connection. Please check your network and try again."
    }

    data class InvalidResponse(
        val detail: String,
    ) : QuizAiError {
        override val isTransient: Boolean = false
        override val userMessage: String = "Received an unexpected response format from Gemini: $detail"
    }

    data class UnknownError(
        val httpCode: Int? = null,
        val detail: String,
        val transient: Boolean = false,
    ) : QuizAiError {
        override val isTransient: Boolean = transient
        override val userMessage: String =
            if (httpCode != null) {
                "Gemini request failed (HTTP $httpCode): $detail"
            } else {
                "Gemini request failed: $detail"
            }
    }
}
