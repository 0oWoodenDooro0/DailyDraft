package com.dailydraft.app.ui.review

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.review.ResolvedGrammarCorrection

data class ReviewUiState(
    val entryId: Long = 0L,
    val entry: DiaryEntry? = null,
    val reviews: List<Review> = emptyList(),
    val selectedReviewId: Long? = null,
    val resolvedCorrections: List<ResolvedGrammarCorrection> = emptyList(),
    val selectedCorrectionIndex: Int? = null,
    val selectedDepth: ReviewDepth = ReviewDepth.STANDARD,
    val savedUpgradeExpressions: Set<String> = emptySet(),
    val isLoading: Boolean = true,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
) {
    val selectedReview: Review?
        get() = reviews.firstOrNull { it.id == selectedReviewId } ?: reviews.firstOrNull()

    val isEarlierDraft: Boolean
        get() {
            val review = selectedReview ?: return false
            val currentEntry = entry ?: return false
            return review.reviewedTextSnapshot != currentEntry.body
        }
}
