package com.dailydraft.app.domain.vocab

import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.repository.VocabularyRepository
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

class VocabularyBankCoordinator(
    private val vocabularyRepository: VocabularyRepository,
    private val transactionRunner: TransactionRunner,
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
        return transactionRunner.runInTransaction {
            if (editingNormalizedWord != null) {
                saveEditedEntry(
                    editingNormalizedWord = editingNormalizedWord,
                    normalized = normalized,
                    input = input,
                )
            } else {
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
}
