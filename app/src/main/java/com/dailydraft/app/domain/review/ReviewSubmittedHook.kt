package com.dailydraft.app.domain.review

import javax.inject.Inject

/**
 * Seam invoked immediately after a [com.dailydraft.app.domain.model.Review] snapshot
 * is persisted. Ticket #5 binds an implementation that runs inflection-aware
 * vocabulary usage detection against [reviewedTextSnapshot].
 */
interface ReviewSubmittedHook {
    suspend fun onReviewSubmitted(
        entryId: Long,
        reviewId: Long,
        reviewedTextSnapshot: String,
    )
}

class NoOpReviewSubmittedHook @Inject constructor() : ReviewSubmittedHook {
    override suspend fun onReviewSubmitted(
        entryId: Long,
        reviewId: Long,
        reviewedTextSnapshot: String,
    ) = Unit
}
