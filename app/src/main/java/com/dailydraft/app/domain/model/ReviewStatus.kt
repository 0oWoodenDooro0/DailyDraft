package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ReviewStatus {
    DRAFT,
    PENDING_REVIEW,
    REVIEWED,
    REVIEW_FAILED,
}
