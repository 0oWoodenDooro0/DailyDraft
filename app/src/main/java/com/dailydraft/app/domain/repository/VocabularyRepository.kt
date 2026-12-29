package com.dailydraft.app.domain.repository

import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.review.VocabularySaveResult
import kotlinx.coroutines.flow.Flow

interface VocabularyRepository {
    fun observeItems(stage: MasteryStage? = null): Flow<List<VocabularyItem>>

    suspend fun getAllItems(): List<VocabularyItem>

    suspend fun getItem(id: Long): VocabularyItem?

    suspend fun getItemByNormalizedExpression(expression: String): VocabularyItem?

    suspend fun saveUpgrade(
        upgrade: VocabularyUpgrade,
        sourceEntryId: Long?,
        sourceReviewId: Long?,
        createdAt: Long,
    ): VocabularySaveResult

    suspend fun updateStage(
        id: Long,
        stage: MasteryStage,
    )

    suspend fun deleteItem(id: Long)

    suspend fun recordUsageIfFirstForEntry(
        vocabItemId: Long,
        entryId: Long,
        detectedAt: Long,
    ): Boolean
}
