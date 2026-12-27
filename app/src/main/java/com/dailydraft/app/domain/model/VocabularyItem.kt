package com.dailydraft.app.domain.model

data class VocabularyItem(
    val id: Long = 0L,
    val expression: String,
    val normalizedExpression: String,
    val explanation: String,
    val exampleSentence: String,
    val sourceEntryId: Long? = null,
    val sourceReviewId: Long? = null,
    val stage: MasteryStage = MasteryStage.NEW,
    val practiceCount: Int = 0,
    val lastPracticedAt: Long? = null,
    val createdAt: Long,
)
