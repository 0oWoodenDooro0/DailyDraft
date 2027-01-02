package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class QuizSettings(
    val targetBand: TargetBand = TargetBand.BAND_7_5,
    val quizGeneratorModelId: String = DEFAULT_QUIZ_GENERATOR_MODEL_ID,
    val translationEvaluatorModelId: String = DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID,
) {
    companion object {
        const val DEFAULT_QUIZ_GENERATOR_MODEL_ID = "gemini-3-flash-preview"
        const val DEFAULT_TRANSLATION_EVALUATOR_MODEL_ID = "gemini-3.5-flash-lite"

        fun isValidModelId(modelId: String): Boolean =
            modelId.isNotBlank() &&
                modelId.none { ch ->
                    ch.isWhitespace() || ch == '/' || ch == '?' || ch == '#' || ch == '\\' || ch.isISOControl()
                }
    }
}
