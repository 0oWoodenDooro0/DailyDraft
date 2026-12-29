package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.data.local.mapper.EntityMappers.toDomain
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.text.TodayDraftSelector
import com.dailydraft.app.domain.text.WordCounter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.ZoneId
import javax.inject.Inject

class RoomJournalRepository
    @Inject
    constructor(
        private val diaryEntryDao: DiaryEntryDao,
    ) : JournalRepository {
        override fun observeEntries(): Flow<List<DiaryEntry>> =
            diaryEntryDao.observeAllEntries().map { entities -> entities.map { it.toDomain() } }

        override fun observeEntry(entryId: Long): Flow<DiaryEntry?> =
            diaryEntryDao.observeEntryById(entryId).map { it?.toDomain() }

        override suspend fun getEntry(entryId: Long): DiaryEntry? = diaryEntryDao.getEntryById(entryId)?.toDomain()

        override suspend fun getEntriesByStatus(status: ReviewStatus): List<DiaryEntry> =
            diaryEntryDao.getEntriesByStatus(status).map { it.toDomain() }

        override suspend fun getTodayLatestDraft(
            nowMillis: Long,
            zoneId: ZoneId,
        ): DiaryEntry? {
            val (startOfDayMillis, endOfDayMillis) = TodayDraftSelector.dayBounds(nowMillis, zoneId)
            return diaryEntryDao
                .getLatestDraftInRange(
                    status = ReviewStatus.DRAFT,
                    startOfDayMillis = startOfDayMillis,
                    endOfDayMillis = endOfDayMillis,
                )?.toDomain()
        }

        override suspend fun saveDraft(
            entryId: Long?,
            body: String,
            nowMillis: Long,
        ): DiaryEntry? {
            if (entryId == null) {
                return createEntry(body = body, nowMillis = nowMillis)
            }
            val existing = diaryEntryDao.getEntryById(entryId) ?: return createEntry(body = body, nowMillis = nowMillis)
            if (existing.body == body) {
                return existing.toDomain()
            }
            val wordCount = WordCounter.count(body)
            val rowsUpdated =
                diaryEntryDao.updateDraftBody(
                    id = entryId,
                    body = body,
                    wordCount = wordCount,
                    updatedAt = nowMillis,
                )
            if (rowsUpdated == 0) {
                return createEntry(body = body, nowMillis = nowMillis)
            }
            return diaryEntryDao.getEntryById(entryId)?.toDomain()
        }

        override suspend fun createEntry(
            body: String,
            nowMillis: Long,
        ): DiaryEntry? {
            if (WordCounter.isBlankDraft(body)) {
                return null
            }
            val entity =
                DiaryEntryEntity(
                    body = body,
                    wordCount = WordCounter.count(body),
                    reviewStatus = ReviewStatus.DRAFT,
                    pendingReviewDepth = null,
                    createdAt = nowMillis,
                    updatedAt = nowMillis,
                )
            val newId = diaryEntryDao.insertEntry(entity)
            return entity.copy(id = newId).toDomain()
        }

        override suspend fun updateReviewStatus(
            entryId: Long,
            status: ReviewStatus,
            pendingDepth: ReviewDepth?,
            updatedAt: Long,
        ) {
            diaryEntryDao.updateReviewStatus(
                entryId = entryId,
                status = status,
                pendingDepth = pendingDepth,
                updatedAt = updatedAt,
            )
        }

        override suspend fun deleteEntry(entryId: Long) {
            diaryEntryDao.deleteEntryById(entryId)
        }
    }
