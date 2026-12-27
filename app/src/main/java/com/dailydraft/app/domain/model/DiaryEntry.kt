package com.dailydraft.app.domain.model

data class DiaryEntry(
    val id: Long = 0L,
    val body: String,
    val wordCount: Int,
    val reviewStatus: ReviewStatus = ReviewStatus.DRAFT,
    val pendingReviewDepth: ReviewDepth? = null,
    val createdAt: Long,
    val updatedAt: Long,
)
