package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MasteryState {
    UNFAMILIAR,
    LEARNING,
    MASTERED,
}

@Serializable
enum class LookupStatus {
    PENDING,
    READY,
}

@Serializable
enum class FlashcardRating {
    AGAIN,
    HARD,
    GOOD,
}

enum class VocabularyFilter {
    ALL,
    DUE,
    UNFAMILIAR,
    LEARNING,
    MASTERED,
    PENDING_LOOKUP,
}

@Serializable
data class VocabularyEntry(
    val normalizedWord: String,
    val displayWord: String,
    val partOfSpeech: String = "",
    val meaningZh: String = "",
    val collocationOrExample: String = "",
    val sourceDateKey: String? = null,
    val sourceQuestionIndex: Int? = null,
    val sourceContextSentence: String? = null,
    val masteryState: MasteryState = MasteryState.UNFAMILIAR,
    val lookupStatus: LookupStatus = LookupStatus.PENDING,
    val intervalDays: Int = 1,
    val nextReviewDate: String,
    val unfamiliarMarkCount: Int = 1,
    val contextEncounterCount: Int = 0,
    val contextCorrectCount: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val lastReviewedAt: Long? = null,
) {
    fun isDue(todayDateKey: String): Boolean = nextReviewDate <= todayDateKey
}

data class VocabularyCaptureInput(
    val word: String,
    val partOfSpeech: String = "",
    val meaningZh: String = "",
    val collocationOrExample: String = "",
    val sourceDateKey: String? = null,
    val sourceQuestionIndex: Int? = null,
    val sourceContextSentence: String? = null,
)

data class VocabularySummary(
    val totalCount: Int,
    val dueCount: Int,
    val pendingLookupCount: Int,
    val unfamiliarCount: Int,
    val learningCount: Int,
    val masteredCount: Int,
    val practiceCandidateCount: Int,
)
