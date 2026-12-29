package com.dailydraft.app.data.repository

import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.dao.VocabularyUsageDao
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity
import com.dailydraft.app.data.local.mapper.EntityMappers.toDomain
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.review.VocabularySaveResult
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class RoomVocabularyRepository
    @Inject
    constructor(
        private val vocabularyDao: VocabularyDao,
        private val vocabularyUsageDao: VocabularyUsageDao,
        private val transactionRunner: TransactionRunner,
    ) : VocabularyRepository {
        override fun observeItems(stage: MasteryStage?): Flow<List<VocabularyItem>> {
            val source =
                if (stage == null) {
                    vocabularyDao.observeAllItems()
                } else {
                    vocabularyDao.observeItemsByStage(stage)
                }
            return source.map { entities -> entities.map { it.toDomain() } }
        }

        override suspend fun getAllItems(): List<VocabularyItem> =
            vocabularyDao.getAllItemsOrderedByPractice().map { it.toDomain() }

        override suspend fun getItem(id: Long): VocabularyItem? = vocabularyDao.getItemById(id)?.toDomain()

        override suspend fun getItemByNormalizedExpression(expression: String): VocabularyItem? {
            val normalized = ExpressionNormalizer.normalize(expression)
            if (normalized.isEmpty()) return null
            return vocabularyDao.getItemByNormalizedExpression(normalized)?.toDomain()
        }

        override suspend fun saveUpgrade(
            upgrade: VocabularyUpgrade,
            sourceEntryId: Long?,
            sourceReviewId: Long?,
            createdAt: Long,
        ): VocabularySaveResult {
            val display = ExpressionNormalizer.display(upgrade.expression)
            val normalized = ExpressionNormalizer.normalize(upgrade.expression)
            if (normalized.isEmpty()) {
                return VocabularySaveResult.Failed("Expression cannot be blank.")
            }

            val existing = vocabularyDao.getItemByNormalizedExpression(normalized)
            if (existing != null) {
                return VocabularySaveResult.AlreadySaved(existing.id)
            }

            val insertedId =
                vocabularyDao.insertItemIgnore(
                    VocabularyItemEntity(
                        expression = display,
                        normalizedExpression = normalized,
                        explanation = upgrade.explanation.trim(),
                        exampleSentence = upgrade.exampleSentence.trim(),
                        sourceEntryId = sourceEntryId,
                        sourceReviewId = sourceReviewId,
                        stage = MasteryStage.NEW,
                        practiceCount = 0,
                        lastPracticedAt = null,
                        createdAt = createdAt,
                    ),
                )
            if (insertedId == -1L) {
                val concurrent = vocabularyDao.getItemByNormalizedExpression(normalized)
                return if (concurrent != null) {
                    VocabularySaveResult.AlreadySaved(concurrent.id)
                } else {
                    VocabularySaveResult.Failed("Could not save vocabulary item.")
                }
            }
            return VocabularySaveResult.Saved(insertedId)
        }

        override suspend fun updateStage(
            id: Long,
            stage: MasteryStage,
        ) {
            vocabularyDao.updateStage(id = id, stage = stage)
        }

        override suspend fun deleteItem(id: Long) {
            vocabularyDao.deleteItemById(id)
        }

        override suspend fun recordUsageIfFirstForEntry(
            vocabItemId: Long,
            entryId: Long,
            detectedAt: Long,
        ): Boolean =
            transactionRunner.runInTransaction {
                val rowId =
                    vocabularyUsageDao.insertUsageIgnore(
                        VocabularyUsageEntity(
                            vocabItemId = vocabItemId,
                            entryId = entryId,
                            detectedAt = detectedAt,
                        ),
                    )
                if (rowId == -1L) return@runInTransaction false
                vocabularyDao.recordPracticeAndPromoteIfNew(id = vocabItemId, practicedAt = detectedAt)
                true
            }
    }
