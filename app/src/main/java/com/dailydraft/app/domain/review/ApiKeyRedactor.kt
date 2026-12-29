package com.dailydraft.app.domain.review

object ApiKeyRedactor {
    const val REDACTED_PLACEHOLDER: String = "[REDACTED]"

    fun redact(
        message: String,
        apiKey: String,
    ): String =
        if (apiKey.isNotEmpty()) {
            message.replace(apiKey, REDACTED_PLACEHOLDER)
        } else {
            message
        }
}
