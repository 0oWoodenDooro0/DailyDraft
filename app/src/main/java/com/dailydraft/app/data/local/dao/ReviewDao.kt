package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.ReviewEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReviewDao {

    @Query("SELECT * FROM reviews ORDER BY created_at DESC, id DESC")
    fun observeAllReviews(): Flow<List<ReviewEntity>>

    @Query("SELECT * FROM reviews ORDER BY created_at ASC, id ASC")
    suspend fun getAllReviews(): List<ReviewEntity>

    @Query("SELECT * FROM reviews WHERE entry_id = :entryId ORDER BY created_at DESC, id DESC")
    fun observeReviewsForEntry(entryId: Long): Flow<List<ReviewEntity>>

    @Query("SELECT * FROM reviews WHERE entry_id = :entryId ORDER BY created_at DESC, id DESC")
    suspend fun getReviewsForEntry(entryId: Long): List<ReviewEntity>

    @Query("SELECT * FROM reviews WHERE id = :reviewId")
    suspend fun getReviewById(reviewId: Long): ReviewEntity?

    @Query("SELECT * FROM reviews WHERE entry_id = :entryId ORDER BY created_at DESC, id DESC LIMIT 1")
    suspend fun getLatestReviewForEntry(entryId: Long): ReviewEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReview(review: ReviewEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertReviews(reviews: List<ReviewEntity>)

    @Query("DELETE FROM reviews WHERE id = :reviewId")
    suspend fun deleteReviewById(reviewId: Long)

    @Query("DELETE FROM reviews")
    suspend fun deleteAllReviews()
}
