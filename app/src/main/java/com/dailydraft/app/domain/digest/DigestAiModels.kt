package com.dailydraft.app.domain.digest

import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.ReviewAiError

data class DigestAiPayload(
    val modelId: String,
    val patterns: List<MistakePattern>,
)

sealed interface DigestAiResult {
    data class Success(
        val payload: DigestAiPayload,
    ) : DigestAiResult

    data class Failure(
        val error: ReviewAiError,
    ) : DigestAiResult
}

interface DigestAiClient {
    suspend fun generateDigest(
        corrections: List<GrammarCorrection>,
        windowStartMillis: Long,
        windowEndMillis: Long,
    ): DigestAiResult
}
