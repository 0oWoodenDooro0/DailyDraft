package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.VocabularyEntry
import kotlinx.coroutines.flow.Flow

interface VocabularyRepository {
    fun observeAll(): Flow<List<VocabularyEntry>>

    suspend fun getAll(): List<VocabularyEntry>

    suspend fun getByNormalizedWord(normalizedWord: String): VocabularyEntry?

    suspend fun upsert(entry: VocabularyEntry)

    suspend fun upsertAll(entries: List<VocabularyEntry>)

    suspend fun deleteByNormalizedWord(normalizedWord: String)

    suspend fun deleteAll()
}
