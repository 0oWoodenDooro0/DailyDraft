package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.mapper.VocabularyEntryEntityMapper.toDomain
import com.dailydraft.app.data.local.mapper.VocabularyEntryEntityMapper.toEntity
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.repository.VocabularyRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RoomVocabularyRepository
    @Inject
    constructor(
        private val vocabularyDao: VocabularyDao,
    ) : VocabularyRepository {
        override fun observeAll(): Flow<List<VocabularyEntry>> =
            vocabularyDao.observeAllOrderByUpdatedDesc().map { entities -> entities.map { it.toDomain() } }

        override suspend fun getAll(): List<VocabularyEntry> =
            vocabularyDao.getAllOrderByUpdatedDesc().map { it.toDomain() }

        override suspend fun getByNormalizedWord(normalizedWord: String): VocabularyEntry? =
            vocabularyDao.getByNormalizedWord(normalizedWord)?.toDomain()

        override suspend fun upsert(entry: VocabularyEntry) {
            vocabularyDao.upsert(entry.toEntity())
        }

        override suspend fun upsertAll(entries: List<VocabularyEntry>) {
            vocabularyDao.upsertAll(entries.map { it.toEntity() })
        }

        override suspend fun deleteByNormalizedWord(normalizedWord: String) {
            vocabularyDao.deleteByNormalizedWord(normalizedWord)
        }

        override suspend fun deleteAll() {
            vocabularyDao.deleteAll()
        }
    }
