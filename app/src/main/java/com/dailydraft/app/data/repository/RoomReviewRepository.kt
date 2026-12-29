package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.mapper.EntityMappers.toDomain
import com.dailydraft.app.data.local.mapper.EntityMappers.toEntity
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.repository.ReviewRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RoomReviewRepository
    @Inject
    constructor(
        private val reviewDao: ReviewDao,
    ) : ReviewRepository {
        override fun observeAllReviews(): Flow<List<Review>> =
            reviewDao.observeAllReviews().map { entities -> entities.map { it.toDomain() } }

        override fun observeReviewsForEntry(entryId: Long): Flow<List<Review>> =
            reviewDao.observeReviewsForEntry(entryId).map { entities -> entities.map { it.toDomain() } }

        override suspend fun getReviewsForEntry(entryId: Long): List<Review> =
            reviewDao.getReviewsForEntry(entryId).map { it.toDomain() }

        override suspend fun getReview(reviewId: Long): Review? = reviewDao.getReviewById(reviewId)?.toDomain()

        override suspend fun getLatestReviewForEntry(entryId: Long): Review? =
            reviewDao.getLatestReviewForEntry(entryId)?.toDomain()

        override suspend fun saveReview(review: Review): Review {
            val id = reviewDao.insertReview(review.toEntity())
            return review.copy(id = id)
        }
    }
