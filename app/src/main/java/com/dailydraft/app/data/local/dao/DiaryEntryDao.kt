package com.dailydraft.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DiaryEntryDao {

    @Query("SELECT * FROM diary_entries ORDER BY created_at DESC, id DESC")
    fun observeAllEntries(): Flow<List<DiaryEntryEntity>>

    @Query("SELECT * FROM diary_entries WHERE id = :entryId")
    fun observeEntryById(entryId: Long): Flow<DiaryEntryEntity?>

    @Query("SELECT * FROM diary_entries WHERE id = :entryId")
    suspend fun getEntryById(entryId: Long): DiaryEntryEntity?

    @Query("SELECT * FROM diary_entries ORDER BY created_at ASC, id ASC")
    suspend fun getAllEntries(): List<DiaryEntryEntity>

    @Query("SELECT * FROM diary_entries WHERE review_status = :status ORDER BY updated_at ASC, id ASC")
    suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntryEntity>

    @Query(
        """
        SELECT * FROM diary_entries
        WHERE review_status = :status
          AND created_at >= :startOfDayMillis
          AND created_at < :endOfDayMillis
        ORDER BY updated_at DESC, id DESC
        LIMIT 1
        """,
    )
    suspend fun getLatestDraftInRange(
        status: ReviewStatus = ReviewStatus.DRAFT,
        startOfDayMillis: Long,
        endOfDayMillis: Long,
    ): DiaryEntryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntry(entry: DiaryEntryEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEntries(entries: List<DiaryEntryEntity>)

    @Query(
        """
        UPDATE diary_entries
        SET body = :body,
            word_count = :wordCount,
            updated_at = :updatedAt
        WHERE id = :id
        """,
    )
    suspend fun updateDraftBody(
        id: Long,
        body: String,
        wordCount: Int,
        updatedAt: Long,
    ): Int

    @Query(
        """
        UPDATE diary_entries
        SET review_status = :status,
            pending_review_depth = :pendingDepth,
            updated_at = :updatedAt
        WHERE id = :entryId
        """,
    )
    suspend fun updateReviewStatus(
        entryId: Long,
        status: ReviewStatus,
        pendingDepth: ReviewDepth?,
        updatedAt: Long,
    )

    @Query("DELETE FROM diary_entries WHERE id = :entryId")
    suspend fun deleteEntryById(entryId: Long)

    @Query("DELETE FROM diary_entries")
    suspend fun deleteAllEntries()
}
