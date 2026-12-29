package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewAiError
import com.dailydraft.app.domain.model.ReviewAiResult
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.text.WordCounter
import kotlinx.coroutines.CancellationException
import java.time.Clock
import javax.inject.Inject

sealed interface ReviewSubmissionResult {
    data class Success(
        val review: Review,
    ) : ReviewSubmissionResult

    data class Queued(
        val entryId: Long,
        val depth: ReviewDepth,
        val error: ReviewAiError,
    ) : ReviewSubmissionResult

    data class Failed(
        val entryId: Long,
        val depth: ReviewDepth,
        val error: ReviewAiError,
    ) : ReviewSubmissionResult

    data class Rejected(
        val reason: String,
    ) : ReviewSubmissionResult
}

class ReviewCoordinator
    @Inject
    constructor(
        private val journalRepository: JournalRepository,
        private val reviewRepository: ReviewRepository,
        private val reviewAiClient: ReviewAiClient,
        private val pendingReviewScheduler: PendingReviewScheduler,
        private val reviewSubmittedHook: ReviewSubmittedHook,
        private val transactionRunner: TransactionRunner,
        private val degradedEventLogger: DegradedEventLogger,
        private val clock: Clock,
    ) {
        suspend fun submitReview(
            entryId: Long,
            depth: ReviewDepth,
            scheduleOnTransientFailure: Boolean = true,
        ): ReviewSubmissionResult {
            val entry =
                journalRepository.getEntry(entryId)
                    ?: return ReviewSubmissionResult.Rejected("Diary entry not found.")
            if (WordCounter.isBlankDraft(entry.body)) {
                return ReviewSubmissionResult.Rejected("Cannot request a review for a blank entry.")
            }

            val snapshot = entry.body
            return when (val aiResult = reviewAiClient.reviewEntry(snapshot, depth)) {
                is ReviewAiResult.Success -> {
                    val now = clock.millis()
                    val payload = aiResult.payload
                    val savedReview =
                        transactionRunner.runInTransaction {
                            val persisted =
                                reviewRepository.saveReview(
                                    Review(
                                        entryId = entryId,
                                        reviewedTextSnapshot = snapshot,
                                        depth = depth,
                                        modelId = payload.modelId,
                                        grammarBand = payload.grammarBand,
                                        lexicalBand = payload.lexicalBand,
                                        corrections = payload.corrections,
                                        vocabularyUpgrades = payload.vocabularyUpgrades,
                                        naturalRewrite = payload.naturalRewrite,
                                        dailyFocus = payload.dailyFocus,
                                        createdAt = now,
                                    ),
                                )
                            journalRepository.updateReviewStatus(
                                entryId = entryId,
                                status = ReviewStatus.REVIEWED,
                                pendingDepth = null,
                                updatedAt = now,
                            )
                            persisted
                        }
                    notifyReviewSubmittedHook(
                        entryId = entryId,
                        reviewId = savedReview.id,
                        snapshot = snapshot,
                    )
                    ReviewSubmissionResult.Success(savedReview)
                }

                is ReviewAiResult.Failure -> {
                    val error = aiResult.error
                    val now = clock.millis()
                    if (error.isTransient) {
                        journalRepository.updateReviewStatus(
                            entryId = entryId,
                            status = ReviewStatus.PENDING_REVIEW,
                            pendingDepth = depth,
                            updatedAt = now,
                        )
                        if (scheduleOnTransientFailure) {
                            pendingReviewScheduler.schedulePendingReview(entryId)
                        }
                        ReviewSubmissionResult.Queued(entryId = entryId, depth = depth, error = error)
                    } else {
                        journalRepository.updateReviewStatus(
                            entryId = entryId,
                            status = ReviewStatus.REVIEW_FAILED,
                            pendingDepth = depth,
                            updatedAt = now,
                        )
                        ReviewSubmissionResult.Failed(entryId = entryId, depth = depth, error = error)
                    }
                }
            }
        }

        // Intentional post-commit hook fault-isolation boundary: CancellationException is rethrown and
        // fatal Errors propagate, while hook failures log a non-secret DEGRADED event without failing the review.
        @Suppress("TooGenericExceptionCaught")
        private suspend fun notifyReviewSubmittedHook(
            entryId: Long,
            reviewId: Long,
            snapshot: String,
        ) {
            try {
                reviewSubmittedHook.onReviewSubmitted(
                    entryId = entryId,
                    reviewId = reviewId,
                    reviewedTextSnapshot = snapshot,
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                degradedEventLogger.warn(
                    TAG,
                    "status=\"DEGRADED\" component=\"ReviewCoordinator\" cause=\"REVIEW_SUBMITTED_HOOK_FAILED\" entryId=$entryId reviewId=$reviewId errorType=\"${e::class.simpleName}\"",
                )
            }
        }

        suspend fun retryPendingReview(
            entryId: Long,
            scheduleOnTransientFailure: Boolean = true,
        ): ReviewSubmissionResult {
            val entry =
                journalRepository.getEntry(entryId)
                    ?: return ReviewSubmissionResult.Rejected("Diary entry not found.")
            val depth = entry.pendingReviewDepth ?: ReviewDepth.STANDARD
            return submitReview(
                entryId = entryId,
                depth = depth,
                scheduleOnTransientFailure = scheduleOnTransientFailure,
            )
        }

        companion object {
            const val TAG: String = "DailyDraft"
        }
    }
