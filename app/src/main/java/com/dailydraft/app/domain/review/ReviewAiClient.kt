package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.ConnectionTestResult
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth

interface ReviewAiClient {
    suspend fun reviewEntry(
        textSnapshot: String,
        depth: ReviewDepth,
    ): ReviewAiResult

    suspend fun testConnection(
        apiKey: String,
        modelId: String,
    ): ConnectionTestResult
}
