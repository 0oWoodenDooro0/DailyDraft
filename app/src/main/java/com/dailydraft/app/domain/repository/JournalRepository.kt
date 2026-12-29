package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import kotlinx.coroutines.flow.Flow
import java.time.ZoneId

interface JournalRepository {
    fun observeEntries(): Flow<List<DiaryEntry>>

    fun observeEntry(entryId: Long): Flow<DiaryEntry?>

    suspend fun getEntry(entryId: Long): DiaryEntry?

    suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry>

    suspend fun getTodayLatestDraft(
        nowMillis: Long,
        zoneId: ZoneId,
    ): DiaryEntry?

    suspend fun saveDraft(
        entryId: Long?,
        body: String,
        nowMillis: Long,
    ): DiaryEntry?

    suspend fun createEntry(
        body: String,
        nowMillis: Long,
    ): DiaryEntry?

    suspend fun updateReviewStatus(
        entryId: Long,
        status: ReviewStatus,
        pendingDepth: ReviewDepth?,
        updatedAt: Long,
    )

    suspend fun deleteEntry(entryId: Long)
}
