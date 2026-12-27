package com.dailydraft.app.di

import com.dailydraft.app.data.logging.AndroidDegradedEventLogger
import com.dailydraft.app.data.work.WorkManagerPendingReviewScheduler
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.NoOpReviewSubmittedHook
import com.dailydraft.app.domain.review.PendingReviewScheduler
import com.dailydraft.app.domain.review.ReviewSubmittedHook
import com.dailydraft.app.domain.review.StubVocabularyUpgradeSaver
import com.dailydraft.app.domain.review.VocabularyUpgradeSaver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Bindings for review lifecycle, offline queue scheduling, degraded-event logging,
 * and Ticket #5 extension seams ([ReviewSubmittedHook] and [VocabularyUpgradeSaver]).
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class ReviewModule {

    @Binds
    @Singleton
    abstract fun bindDegradedEventLogger(impl: AndroidDegradedEventLogger): DegradedEventLogger

    @Binds
    @Singleton
    abstract fun bindPendingReviewScheduler(
        impl: WorkManagerPendingReviewScheduler,
    ): PendingReviewScheduler

    @Binds
    @Singleton
    abstract fun bindReviewSubmittedHook(
        impl: NoOpReviewSubmittedHook,
    ): ReviewSubmittedHook

    @Binds
    @Singleton
    abstract fun bindVocabularyUpgradeSaver(
        impl: StubVocabularyUpgradeSaver,
    ): VocabularyUpgradeSaver
}
