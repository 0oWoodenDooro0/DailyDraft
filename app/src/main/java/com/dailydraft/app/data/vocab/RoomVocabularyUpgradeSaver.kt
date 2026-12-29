package com.dailydraft.app.data.vocab

import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.VocabularySaveResult
import com.dailydraft.app.domain.review.VocabularyUpgradeSaver
import java.time.Clock
import javax.inject.Inject

class RoomVocabularyUpgradeSaver
    @Inject
    constructor(
        private val vocabularyRepository: VocabularyRepository,
        private val clock: Clock,
    ) : VocabularyUpgradeSaver {
        override suspend fun saveUpgrade(
            upgrade: VocabularyUpgrade,
            sourceEntryId: Long,
            sourceReviewId: Long,
        ): VocabularySaveResult =
            vocabularyRepository.saveUpgrade(
                upgrade = upgrade,
                sourceEntryId = sourceEntryId,
                sourceReviewId = sourceReviewId,
                createdAt = clock.millis(),
            )
    }
