package com.dailydraft.app.di

import com.dailydraft.app.data.logging.AndroidDegradedEventLogger
import com.dailydraft.app.data.vocab.RoomVocabularyUpgradeSaver
import com.dailydraft.app.data.vocab.VocabularyUsageReviewHook
import com.dailydraft.app.data.work.WorkManagerPendingReviewScheduler
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.PendingReviewScheduler
import com.dailydraft.app.domain.review.ReviewSubmittedHook
import com.dailydraft.app.domain.review.VocabularyUpgradeSaver
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Bindings for review lifecycle, offline queue scheduling, degraded-event logging,
 * vocabulary upgrade saving, and usage detection hooks.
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
        impl: VocabularyUsageReviewHook,
    ): ReviewSubmittedHook

    @Binds
    @Singleton
    abstract fun bindVocabularyUpgradeSaver(
        impl: RoomVocabularyUpgradeSaver,
    ): VocabularyUpgradeSaver
}
