package com.dailydraft.app.domain.review

import com.dailydraft.app.domain.model.VocabularyUpgrade
import java.util.Locale
import javax.inject.Inject

sealed interface VocabularySaveResult {
    data class Saved(val itemId: Long) : VocabularySaveResult
    data class AlreadySaved(val itemId: Long) : VocabularySaveResult
    data class Failed(val reason: String) : VocabularySaveResult
}

/**
 * Seam for saving a [VocabularyUpgrade] from a [com.dailydraft.app.domain.model.Review]
 * into the local Vocabulary Bank. Ticket #5 replaces [StubVocabularyUpgradeSaver]
 * with a Room-backed implementation.
 */
interface VocabularyUpgradeSaver {
    suspend fun saveUpgrade(
        upgrade: VocabularyUpgrade,
        sourceEntryId: Long,
        sourceReviewId: Long,
    ): VocabularySaveResult
}

class StubVocabularyUpgradeSaver @Inject constructor() : VocabularyUpgradeSaver {
    private val savedByNormalized = mutableMapOf<String, Long>()
    private var nextId = 1L

    override suspend fun saveUpgrade(
        upgrade: VocabularyUpgrade,
        sourceEntryId: Long,
        sourceReviewId: Long,
    ): VocabularySaveResult {
        val normalized = upgrade.expression.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) {
            return VocabularySaveResult.Failed("Expression cannot be blank.")
        }
        val existingId = savedByNormalized[normalized]
        if (existingId != null) {
            return VocabularySaveResult.AlreadySaved(existingId)
        }
        val id = nextId++
        savedByNormalized[normalized] = id
        return VocabularySaveResult.Saved(id)
    }
}
