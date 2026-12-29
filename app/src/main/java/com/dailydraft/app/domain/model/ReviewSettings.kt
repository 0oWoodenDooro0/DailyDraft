package com.dailydraft.app.domain.model

data class ReviewSettings(
    val standardModelId: String = DEFAULT_STANDARD_MODEL_ID,
    val deeperModelId: String = DEFAULT_DEEPER_MODEL_ID,
) {
    fun modelIdFor(depth: ReviewDepth): String =
        when (depth) {
            ReviewDepth.STANDARD -> standardModelId
            ReviewDepth.DEEPER -> deeperModelId
        }

    companion object {
        const val DEFAULT_STANDARD_MODEL_ID = "gemini-3.5-flash-lite"
        const val DEFAULT_DEEPER_MODEL_ID = "gemini-3-flash-preview"

        fun isValidModelId(modelId: String): Boolean =
            modelId.isNotBlank() &&
                modelId.none { ch ->
                    ch.isWhitespace() || ch == '/' || ch == '?' || ch == '#' || ch == '\\' || ch.isISOControl()
                }
    }
}
