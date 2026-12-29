package com.dailydraft.app.data.local.mapper

import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.data.local.entity.ReviewEntity
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.VocabularyUpgrade
import kotlinx.serialization.json.Json

object EntityMappers {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun DiaryEntryEntity.toDomain(): DiaryEntry =
        DiaryEntry(
            id = id,
            body = body,
            wordCount = wordCount,
            reviewStatus = reviewStatus,
            pendingReviewDepth = pendingReviewDepth,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    fun DiaryEntry.toEntity(): DiaryEntryEntity =
        DiaryEntryEntity(
            id = id,
            body = body,
            wordCount = wordCount,
            reviewStatus = reviewStatus,
            pendingReviewDepth = pendingReviewDepth,
            createdAt = createdAt,
            updatedAt = updatedAt,
        )

    fun ReviewEntity.toDomain(): Review =
        Review(
            id = id,
            entryId = entryId,
            reviewedTextSnapshot = reviewedTextSnapshot,
            depth = depth,
            modelId = modelId,
            grammarBand = grammarBand,
            lexicalBand = lexicalBand,
            corrections = json.decodeFromString<List<GrammarCorrection>>(correctionsJson),
            vocabularyUpgrades = json.decodeFromString<List<VocabularyUpgrade>>(vocabularyUpgradesJson),
            naturalRewrite = naturalRewrite,
            dailyFocus = dailyFocus,
            createdAt = createdAt,
        )

    fun Review.toEntity(): ReviewEntity =
        ReviewEntity(
            id = id,
            entryId = entryId,
            reviewedTextSnapshot = reviewedTextSnapshot,
            depth = depth,
            modelId = modelId,
            grammarBand = grammarBand,
            lexicalBand = lexicalBand,
            correctionsJson = json.encodeToString(corrections),
            vocabularyUpgradesJson = json.encodeToString(vocabularyUpgrades),
            naturalRewrite = naturalRewrite,
            dailyFocus = dailyFocus,
            createdAt = createdAt,
        )

    fun VocabularyItemEntity.toDomain(): VocabularyItem =
        VocabularyItem(
            id = id,
            expression = expression,
            normalizedExpression = normalizedExpression,
            explanation = explanation,
            exampleSentence = exampleSentence,
            sourceEntryId = sourceEntryId,
            sourceReviewId = sourceReviewId,
            stage = stage,
            practiceCount = practiceCount,
            lastPracticedAt = lastPracticedAt,
            createdAt = createdAt,
        )

    fun VocabularyItem.toEntity(): VocabularyItemEntity =
        VocabularyItemEntity(
            id = id,
            expression = expression,
            normalizedExpression = normalizedExpression,
            explanation = explanation,
            exampleSentence = exampleSentence,
            sourceEntryId = sourceEntryId,
            sourceReviewId = sourceReviewId,
            stage = stage,
            practiceCount = practiceCount,
            lastPracticedAt = lastPracticedAt,
            createdAt = createdAt,
        )
}
