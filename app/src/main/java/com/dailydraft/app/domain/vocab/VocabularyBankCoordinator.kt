package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.quiz.QuizAiResult
import com.dailydraft.app.domain.quiz.VocabularyLookupItem
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.flow.Flow
import java.time.Clock
import java.time.LocalDate

sealed interface VocabularyWriteResult {
    data class Saved(
        val entry: VocabularyEntry,
        val wasExisting: Boolean,
    ) : VocabularyWriteResult

    data object InvalidWord : VocabularyWriteResult

    data class DuplicateWord(
        val existing: VocabularyEntry,
    ) : VocabularyWriteResult
}

sealed interface VocabularyEnrichmentResult {
    data class Completed(
        val requestedCount: Int,
        val enrichedCount: Int,
        val remainingPendingCount: Int,
    ) : VocabularyEnrichmentResult

    data object NothingPending : VocabularyEnrichmentResult

    data object MissingApiKey : VocabularyEnrichmentResult

    data class Failed(
        val error: QuizAiError,
    ) : VocabularyEnrichmentResult
}

class VocabularyBankCoordinator(
    private val vocabularyRepository: VocabularyRepository,
    private val transactionRunner: TransactionRunner,
    private val quizAiClient: QuizAiClient,
    private val quizSettingsRepository: QuizSettingsRepository,
    private val apiKeyStore: ApiKeyStore,
    private val degradedEventLogger: DegradedEventLogger,
    private val clock: Clock,
) {
    fun todayDate(): LocalDate = clock.instant().atZone(clock.zone).toLocalDate()

    fun todayDateKey(): String = todayDate().toString()

    fun observeAll(): Flow<List<VocabularyEntry>> = vocabularyRepository.observeAll()

    suspend fun getAll(): List<VocabularyEntry> = vocabularyRepository.getAll()

    suspend fun markWordUnfamiliar(input: VocabularyCaptureInput): VocabularyWriteResult {
        val normalized = VocabularyWordNormalizer.normalize(input.word) ?: return VocabularyWriteResult.InvalidWord
        return transactionRunner.runInTransaction {
            val existing = vocabularyRepository.getByNormalizedWord(normalized.normalizedKey)
            val saved =
                VocabularyReviewScheduler.markUnfamiliar(
                    existing = existing,
                    normalized = normalized,
                    input = input,
                    today = todayDate(),
                    nowMillis = clock.millis(),
                )
            vocabularyRepository.upsert(saved)
            VocabularyWriteResult.Saved(entry = saved, wasExisting = existing != null)
        }
    }

    suspend fun saveManualEntry(
        input: VocabularyCaptureInput,
        editingNormalizedWord: String? = null,
    ): VocabularyWriteResult {
        val normalized = VocabularyWordNormalizer.normalize(input.word) ?: return VocabularyWriteResult.InvalidWord
        if (editingNormalizedWord != null) {
            return transactionRunner.runInTransaction {
                saveEditedEntry(
                    editingNormalizedWord = editingNormalizedWord,
                    normalized = normalized,
                    input = input,
                )
            }
        }

        val initialResult =
            transactionRunner.runInTransaction {
                val existing = vocabularyRepository.getByNormalizedWord(normalized.normalizedKey)
                val saved =
                    VocabularyReviewScheduler.markUnfamiliar(
                        existing = existing,
                        normalized = normalized,
                        input = input,
                        today = todayDate(),
                        nowMillis = clock.millis(),
                    )
                vocabularyRepository.upsert(saved)
                VocabularyWriteResult.Saved(entry = saved, wasExisting = existing != null)
            }

        val finalEntry =
            if (initialResult.entry.lookupStatus == LookupStatus.PENDING) {
                tryAutoLookup(initialResult.entry)
            } else {
                initialResult.entry
            }
        return initialResult.copy(entry = finalEntry)
    }

    suspend fun enrichPendingLookups(targetNormalizedWords: Set<String>? = null): VocabularyEnrichmentResult {
        val pending =
            vocabularyRepository.getAll().filter { entry ->
                entry.lookupStatus == LookupStatus.PENDING &&
                    (targetNormalizedWords == null || entry.normalizedWord in targetNormalizedWords)
            }
        if (pending.isEmpty()) return VocabularyEnrichmentResult.NothingPending

        val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
        if (apiKey.isEmpty()) return VocabularyEnrichmentResult.MissingApiKey

        val settings = quizSettingsRepository.getQuizSettings()
        val lookupResult =
            quizAiClient.lookupVocabularyWords(
                words = pending.map { it.displayWord },
                targetBand = settings.targetBand,
                modelId = settings.translationEvaluatorModelId,
                apiKey = apiKey,
            )

        return when (lookupResult) {
            is QuizAiResult.Failure -> {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"vocab_batch_enrich_failed\" " +
                        "count=\"${pending.size}\" cause=\"${lookupResult.error::class.simpleName}\"",
                )
                if (lookupResult.error is QuizAiError.MissingApiKey) {
                    VocabularyEnrichmentResult.MissingApiKey
                } else {
                    VocabularyEnrichmentResult.Failed(lookupResult.error)
                }
            }

            is QuizAiResult.Success -> {
                val itemsByKey =
                    lookupResult.value
                        .mapNotNull { item ->
                            val key = VocabularyWordNormalizer.normalizeKey(item.word) ?: return@mapNotNull null
                            if (item.meaningZh.isBlank()) return@mapNotNull null
                            key to item
                        }.toMap()
                val enrichedCount = applyBatchEnrichment(pending.map { it.normalizedWord }, itemsByKey)
                val remainingPendingCount =
                    vocabularyRepository.getAll().count { it.lookupStatus == LookupStatus.PENDING }
                if (enrichedCount < pending.size) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"vocab_batch_enrich_partial\" " +
                            "requested=\"${pending.size}\" enriched=\"$enrichedCount\" " +
                            "remaining=\"$remainingPendingCount\"",
                    )
                }
                VocabularyEnrichmentResult.Completed(
                    requestedCount = pending.size,
                    enrichedCount = enrichedCount,
                    remainingPendingCount = remainingPendingCount,
                )
            }
        }
    }

    suspend fun deleteEntry(normalizedWord: String) {
        val key = VocabularyWordNormalizer.normalizeKey(normalizedWord) ?: normalizedWord.trim().lowercase()
        vocabularyRepository.deleteByNormalizedWord(key)
    }

    suspend fun submitFlashcardReview(
        normalizedWord: String,
        rating: FlashcardRating,
    ): VocabularyEntry? {
        val key = VocabularyWordNormalizer.normalizeKey(normalizedWord) ?: return null
        return transactionRunner.runInTransaction {
            val existing = vocabularyRepository.getByNormalizedWord(key) ?: return@runInTransaction null
            val updated =
                VocabularyReviewScheduler.applyRating(
                    entry = existing,
                    rating = rating,
                    today = todayDate(),
                    nowMillis = clock.millis(),
                )
            vocabularyRepository.upsert(updated)
            updated
        }
    }

    suspend fun selectDueWordsForQuiz(
        limit: Int = VocabularyReviewScheduler.DEFAULT_QUIZ_WORD_LIMIT,
    ): List<VocabularyEntry> =
        VocabularyReviewScheduler.selectDueWordsForQuiz(
            entries = vocabularyRepository.getAll(),
            todayDateKey = todayDateKey(),
            limit = limit,
        )

    suspend fun recordQuizEncounters(outcomesByWord: Map<String, Boolean>) {
        if (outcomesByWord.isEmpty()) return
        val normalizedOutcomes =
            outcomesByWord.entries.mapNotNull { (rawWord, answeredCorrectly) ->
                val key = VocabularyWordNormalizer.normalizeKey(rawWord) ?: return@mapNotNull null
                key to answeredCorrectly
            }
        if (normalizedOutcomes.isEmpty()) return
        val nowMillis = clock.millis()
        transactionRunner.runInTransaction {
            val updatedByKey = linkedMapOf<String, VocabularyEntry>()
            normalizedOutcomes.forEach { (key, answeredCorrectly) ->
                val current =
                    updatedByKey[key]
                        ?: vocabularyRepository.getByNormalizedWord(key)
                        ?: return@forEach
                updatedByKey[key] =
                    VocabularyReviewScheduler.recordContextEncounter(
                        entry = current,
                        answeredCorrectly = answeredCorrectly,
                        nowMillis = nowMillis,
                    )
            }
            if (updatedByKey.isNotEmpty()) {
                vocabularyRepository.upsertAll(updatedByKey.values.toList())
            }
        }
    }

    private suspend fun saveEditedEntry(
        editingNormalizedWord: String,
        normalized: NormalizedVocabularyWord,
        input: VocabularyCaptureInput,
    ): VocabularyWriteResult {
        val existing =
            vocabularyRepository.getByNormalizedWord(editingNormalizedWord)
                ?: return VocabularyWriteResult.InvalidWord
        val targetChanged = normalized.normalizedKey != existing.normalizedWord
        if (targetChanged) {
            val conflict = vocabularyRepository.getByNormalizedWord(normalized.normalizedKey)
            if (conflict != null) {
                return VocabularyWriteResult.DuplicateWord(existing = conflict)
            }
        }
        val trimmedMeaning = input.meaningZh.trim()
        val updated =
            existing.copy(
                normalizedWord = normalized.normalizedKey,
                displayWord = normalized.displayWord,
                partOfSpeech = input.partOfSpeech.trim(),
                meaningZh = trimmedMeaning,
                collocationOrExample = input.collocationOrExample.trim(),
                sourceContextSentence = input.sourceContextSentence?.trim()?.takeIf { it.isNotEmpty() },
                lookupStatus = if (trimmedMeaning.isNotEmpty()) LookupStatus.READY else LookupStatus.PENDING,
                updatedAt = clock.millis(),
            )
        vocabularyRepository.upsert(updated)
        if (targetChanged) {
            vocabularyRepository.deleteByNormalizedWord(existing.normalizedWord)
        }
        return VocabularyWriteResult.Saved(entry = updated, wasExisting = true)
    }

    private suspend fun tryAutoLookup(entry: VocabularyEntry): VocabularyEntry {
        val apiKey = apiKeyStore.getApiKey()?.trim().orEmpty()
        if (apiKey.isEmpty()) return entry

        val settings = quizSettingsRepository.getQuizSettings()
        val result =
            quizAiClient.lookupVocabularyWords(
                words = listOf(entry.displayWord),
                targetBand = settings.targetBand,
                modelId = settings.translationEvaluatorModelId,
                apiKey = apiKey,
            )
        val matched =
            when (result) {
                is QuizAiResult.Failure -> {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"vocab_auto_lookup_failed\" " +
                            "cause=\"${result.error::class.simpleName}\"",
                    )
                    return entry
                }

                is QuizAiResult.Success -> {
                    result.value.firstOrNull {
                        VocabularyWordNormalizer.normalizeKey(it.word) == entry.normalizedWord &&
                            it.meaningZh.isNotBlank()
                    }
                }
            }
        if (matched == null) {
            degradedEventLogger.warn(
                LOG_TAG,
                "status=\"DEGRADED\" component=\"$LOG_TAG\" event=\"vocab_auto_lookup_missing_match\"",
            )
            return entry
        }
        return transactionRunner.runInTransaction {
            val current =
                vocabularyRepository.getByNormalizedWord(entry.normalizedWord) ?: return@runInTransaction entry
            if (current.lookupStatus != LookupStatus.PENDING) return@runInTransaction current
            val updated = applyLookupItem(current, matched, clock.millis())
            vocabularyRepository.upsert(updated)
            updated
        }
    }

    private suspend fun applyBatchEnrichment(
        pendingKeys: List<String>,
        itemsByKey: Map<String, VocabularyLookupItem>,
    ): Int {
        if (itemsByKey.isEmpty()) return 0
        val nowMillis = clock.millis()
        return transactionRunner.runInTransaction {
            val toUpsert = ArrayList<VocabularyEntry>()
            pendingKeys.forEach { key ->
                val matched = itemsByKey[key] ?: return@forEach
                val current = vocabularyRepository.getByNormalizedWord(key) ?: return@forEach
                if (current.lookupStatus != LookupStatus.PENDING) return@forEach
                toUpsert.add(applyLookupItem(current, matched, nowMillis))
            }
            if (toUpsert.isNotEmpty()) {
                vocabularyRepository.upsertAll(toUpsert)
            }
            toUpsert.size
        }
    }

    private fun applyLookupItem(
        entry: VocabularyEntry,
        item: VocabularyLookupItem,
        updatedAt: Long,
    ): VocabularyEntry =
        entry.copy(
            partOfSpeech = entry.partOfSpeech.ifBlank { item.partOfSpeech.trim() },
            meaningZh = item.meaningZh.trim(),
            collocationOrExample = entry.collocationOrExample.ifBlank { item.collocationOrExample.trim() },
            lookupStatus = LookupStatus.READY,
            updatedAt = updatedAt,
        )

    private companion object {
        const val LOG_TAG = "VocabularyBankCoordinator"
    }
}
