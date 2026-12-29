package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.Review
import kotlinx.coroutines.flow.Flow

interface ReviewRepository {
    fun observeAllReviews(): Flow<List<Review>>

    fun observeReviewsForEntry(entryId: Long): Flow<List<Review>>

    suspend fun getReviewsForEntry(entryId: Long): List<Review>

    suspend fun getReview(reviewId: Long): Review?

    suspend fun getLatestReviewForEntry(entryId: Long): Review?

    suspend fun saveReview(review: Review): Review
}
