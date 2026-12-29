package com.dailydraft.app.data.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.dailydraft.app.domain.review.PendingReviewScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject

class WorkManagerPendingReviewScheduler
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : PendingReviewScheduler {
        override fun schedulePendingReview(entryId: Long) {
            val constraints =
                Constraints
                    .Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()

            val request =
                OneTimeWorkRequestBuilder<PendingReviewWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        BACKOFF_DELAY_SECONDS,
                        TimeUnit.SECONDS,
                    ).build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                PendingReviewWorker.UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request,
            )
        }

        companion object {
            private const val BACKOFF_DELAY_SECONDS: Long = 30L
        }
    }
