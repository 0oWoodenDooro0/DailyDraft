package com.dailydraft.app.data.local.mapper

import com.dailydraft.app.data.local.entity.VocabularyEntryEntity
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.VocabularyEntry

object VocabularyEntryEntityMapper {
    fun VocabularyEntryEntity.toDomain(): VocabularyEntry =
        VocabularyEntry(
            normalizedWord = normalizedWord,
            displayWord = displayWord,
            partOfSpeech = partOfSpeech,
            meaningZh = meaningZh,
            collocationOrExample = collocationOrExample,
            sourceDateKey = sourceDateKey,
            sourceQuestionIndex = sourceQuestionIndex,
            sourceContextSentence = sourceContextSentence,
            masteryState = MasteryState.valueOf(masteryState),
            lookupStatus = LookupStatus.valueOf(lookupStatus),
            intervalDays = intervalDays.coerceAtLeast(1),
            nextReviewDate = nextReviewDate,
            unfamiliarMarkCount = unfamiliarMarkCount.coerceAtLeast(0),
            contextEncounterCount = contextEncounterCount.coerceAtLeast(0),
            contextCorrectCount = contextCorrectCount.coerceAtLeast(0),
            createdAt = createdAt,
            updatedAt = updatedAt,
            lastReviewedAt = lastReviewedAt,
        )

    fun VocabularyEntry.toEntity(): VocabularyEntryEntity =
        VocabularyEntryEntity(
            normalizedWord = normalizedWord,
            displayWord = displayWord,
            partOfSpeech = partOfSpeech,
            meaningZh = meaningZh,
            collocationOrExample = collocationOrExample,
            sourceDateKey = sourceDateKey,
            sourceQuestionIndex = sourceQuestionIndex,
            sourceContextSentence = sourceContextSentence,
            masteryState = masteryState.name,
            lookupStatus = lookupStatus.name,
            intervalDays = intervalDays.coerceAtLeast(1),
            nextReviewDate = nextReviewDate,
            unfamiliarMarkCount = unfamiliarMarkCount.coerceAtLeast(0),
            contextEncounterCount = contextEncounterCount.coerceAtLeast(0),
            contextCorrectCount = contextCorrectCount.coerceAtLeast(0),
            createdAt = createdAt,
            updatedAt = updatedAt,
            lastReviewedAt = lastReviewedAt,
        )
}
