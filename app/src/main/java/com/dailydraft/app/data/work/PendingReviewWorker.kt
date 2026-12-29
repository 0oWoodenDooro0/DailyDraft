package com.dailydraft.app.data.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.review.ReviewCoordinator
import com.dailydraft.app.domain.review.ReviewSubmissionResult
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class PendingReviewWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val journalRepository: JournalRepository,
        private val reviewCoordinator: ReviewCoordinator,
    ) : CoroutineWorker(appContext, workerParams) {
        override suspend fun doWork(): Result {
            val pendingEntries = journalRepository.getEntriesByStatus(ReviewStatus.PENDING_REVIEW)
            if (pendingEntries.isEmpty()) {
                return Result.success()
            }

            var hasTransientFailure = false
            for (entry in pendingEntries) {
                val outcome =
                    reviewCoordinator.retryPendingReview(
                        entryId = entry.id,
                        scheduleOnTransientFailure = false,
                    )
                when (outcome) {
                    is ReviewSubmissionResult.Success,
                    is ReviewSubmissionResult.Failed,
                    is ReviewSubmissionResult.Rejected,
                    -> {
                        Unit
                    }

                    is ReviewSubmissionResult.Queued -> {
                        hasTransientFailure = true
                    }
                }
            }

            return if (hasTransientFailure) Result.retry() else Result.success()
        }

        companion object {
            const val UNIQUE_WORK_NAME: String = "pending_review_sync"
        }
    }
