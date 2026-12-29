package com.dailydraft.app.data.vocab

import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.ReviewSubmittedHook
import com.dailydraft.app.domain.vocab.VocabularyUsageDetector
import java.time.Clock
import javax.inject.Inject

class VocabularyUsageReviewHook
    @Inject
    constructor(
        private val vocabularyRepository: VocabularyRepository,
        private val clock: Clock,
    ) : ReviewSubmittedHook {
        override suspend fun onReviewSubmitted(
            entryId: Long,
            reviewId: Long,
            reviewedTextSnapshot: String,
        ) {
            val items = vocabularyRepository.getAllItems()
            val matched = VocabularyUsageDetector.detectUsedItems(reviewedTextSnapshot, items)
            if (matched.isEmpty()) return
            val detectedAt = clock.millis()
            for (item in matched) {
                vocabularyRepository.recordUsageIfFirstForEntry(
                    vocabItemId = item.id,
                    entryId = entryId,
                    detectedAt = detectedAt,
                )
            }
        }
    }
