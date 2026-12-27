package com.dailydraft.app.domain.review

/**
 * Seam invoked immediately after a [com.dailydraft.app.domain.model.Review] snapshot
 * is persisted.
 */
fun interface ReviewSubmittedHook {
    suspend fun onReviewSubmitted(
        entryId: Long,
        reviewId: Long,
        reviewedTextSnapshot: String,
    )
}
