package com.dailydraft.app.domain.review

interface PendingReviewScheduler {
    fun schedulePendingReview(entryId: Long)
}
