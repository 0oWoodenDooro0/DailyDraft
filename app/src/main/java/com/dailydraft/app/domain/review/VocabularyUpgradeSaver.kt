package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.VocabularyUpgrade

sealed interface VocabularySaveResult {
    data class Saved(
        val itemId: Long,
    ) : VocabularySaveResult

    data class AlreadySaved(
        val itemId: Long,
    ) : VocabularySaveResult

    data class Failed(
        val reason: String,
    ) : VocabularySaveResult
}

/**
 * Seam for saving a [VocabularyUpgrade] from a [com.dailydraft.app.domain.model.Review]
 * into the local Vocabulary Bank.
 */
interface VocabularyUpgradeSaver {
    suspend fun saveUpgrade(
        upgrade: VocabularyUpgrade,
        sourceEntryId: Long,
        sourceReviewId: Long,
    ): VocabularySaveResult
}
