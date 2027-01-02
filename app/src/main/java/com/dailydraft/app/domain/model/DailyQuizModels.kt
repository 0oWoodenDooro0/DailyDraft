package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class TargetBand(
    val label: String,
    val numericValue: Double,
) {
    BAND_6_5(label = "Band 6.5", numericValue = 6.5),
    BAND_7_5(label = "Band 7.5", numericValue = 7.5),
    BAND_8_0(label = "Band 8.0", numericValue = 8.0),
    ;

    companion object {
        fun fromNameOrNull(raw: String?): TargetBand? =
            raw?.trim()?.let { candidate ->
                entries.firstOrNull { it.name == candidate }
            }
    }
}

@Serializable
enum class QuestionCategory {
    VOCABULARY,
    GRAMMAR,
    PARAPHRASING,
    READING,
}

@Serializable
data class McqKeyVocabulary(
    val word: String,
    val partOfSpeech: String,
    val meaningZh: String,
    val collocationOrExample: String = "",
)

@Serializable
data class McqQuestion(
    val index: Int,
    val category: QuestionCategory,
    val focusArea: FocusArea? = null,
    val passage: String? = null,
    val stem: String,
    val options: List<String>,
    val correctOptionIndex: Int,
    val explanationZh: String,
    val selectedOptionIndex: Int? = null,
    val keyVocabulary: List<McqKeyVocabulary> = emptyList(),
    val unfamiliarWords: List<String> = emptyList(),
) {
    val isAnswered: Boolean
        get() = selectedOptionIndex != null

    val isCorrect: Boolean
        get() = selectedOptionIndex != null && selectedOptionIndex == correctOptionIndex
}

@Serializable
data class TranslationPrompt(
    val chinesePrompt: String,
    val referenceTranslations: List<String>,
    val keyHints: List<String> = emptyList(),
)

@Serializable
enum class TranslationVerdict {
    PASS,
    CLOSE,
    NEEDS_WORK,
}

@Serializable
data class TranslationEvaluation(
    val verdict: TranslationVerdict,
    val feedbackZh: String,
    val tipsZh: List<String>,
    val referenceTranslations: List<String>,
    val evaluatedAt: Long,
    val modelId: String,
    val weakFocusAreas: List<FocusArea> = emptyList(),
)

@Serializable
data class DailyQuiz(
    val dateKey: String,
    val targetBand: TargetBand,
    val questions: List<McqQuestion>,
    val translationPrompt: TranslationPrompt,
    val translationAnswer: String = "",
    val translationEvaluation: TranslationEvaluation? = null,
    val selfChecked: Boolean = false,
    val generationModelId: String,
    val createdAt: Long,
    val completedAt: Long? = null,
    val categoryBands: Map<QuestionCategory, Double> = emptyMap(),
    val targetVocabularyWords: List<String> = emptyList(),
) {
    val isCompleted: Boolean
        get() = completedAt != null

    val answeredMcqCount: Int
        get() = questions.count { it.isAnswered }

    val correctMcqCount: Int
        get() = questions.count { it.isCorrect }

    val allMcqsAnswered: Boolean
        get() = questions.isNotEmpty() && questions.all { it.isAnswered }

    val isTranslationDone: Boolean
        get() = translationEvaluation != null || selfChecked
}
