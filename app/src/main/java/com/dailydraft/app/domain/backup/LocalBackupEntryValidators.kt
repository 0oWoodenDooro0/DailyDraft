package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.quiz.QuizGenerationResponseParser
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

internal object LocalBackupEntryValidators {
    private val validCategories = QuestionCategory.entries.map { it.name }.toSet()
    private val validMasteryStates = MasteryState.entries.map { it.name }.toSet()
    private val validLookupStatuses = LookupStatus.entries.map { it.name }.toSet()
    private val validDifficultyDeltas = DifficultyDelta.entries.map { it.name }.toSet()

    fun validateCategoryBandsJson(
        raw: String,
        dateKey: String,
        json: Json,
    ): String? {
        val obj =
            try {
                json.decodeFromString<JsonObject>(raw)
            } catch (_: SerializationException) {
                return "Daily quiz $dateKey has invalid categoryBandsJson."
            } catch (_: IllegalArgumentException) {
                return "Daily quiz $dateKey has invalid categoryBandsJson."
            }
        val invalidEntry =
            obj.entries.firstOrNull { (key, value) ->
                val band = (value as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull
                key !in validCategories || band == null || AdaptiveBand.fromNumericOrNull(band) == null
            }
        return invalidEntry?.let { (key, _) ->
            "Daily quiz $dateKey has invalid category band entry for '$key'."
        }
    }

    fun validateTargetVocabularyWordsJson(
        raw: String,
        dateKey: String,
        json: Json,
    ): String? {
        val array =
            try {
                json.decodeFromString<JsonArray>(raw)
            } catch (_: SerializationException) {
                return "Daily quiz $dateKey has invalid targetVocabularyWordsJson."
            } catch (_: IllegalArgumentException) {
                return "Daily quiz $dateKey has invalid targetVocabularyWordsJson."
            }
        val allValidStrings =
            array.all { element ->
                element is JsonPrimitive && element.isString && element.content.isNotBlank()
            }
        return if (allValidStrings) {
            null
        } else {
            "Daily quiz $dateKey has invalid targetVocabularyWordsJson."
        }
    }

    fun validateVocabularyEntries(
        entries: List<BackupVocabularyEntry>,
        isValidDateKey: (String) -> Boolean,
    ): String? {
        val seenWords = HashSet<String>(entries.size)
        return entries.firstNotNullOfOrNull { entry ->
            when {
                entry.normalizedWord.isBlank() ||
                    VocabularyWordNormalizer.normalizeKey(entry.normalizedWord) != entry.normalizedWord -> {
                    "Vocabulary entry has invalid normalizedWord: '${entry.normalizedWord}'."
                }

                !seenWords.add(entry.normalizedWord) -> {
                    "Duplicate vocabulary entry normalizedWord: '${entry.normalizedWord}'."
                }

                else -> {
                    validateSingleVocabularyEntry(entry, isValidDateKey)
                }
            }
        }
    }

    private fun validateSingleVocabularyEntry(
        entry: BackupVocabularyEntry,
        isValidDateKey: (String) -> Boolean,
    ): String? {
        val validIndexRange = 0 until QuizGenerationResponseParser.EXPECTED_QUESTION_COUNT
        val word = entry.normalizedWord
        return when {
            entry.displayWord.isBlank() -> {
                "Vocabulary entry '$word' has blank displayWord."
            }

            entry.sourceDateKey != null && !isValidDateKey(entry.sourceDateKey) -> {
                "Vocabulary entry '$word' has invalid sourceDateKey: '${entry.sourceDateKey}'."
            }

            entry.sourceQuestionIndex != null && entry.sourceQuestionIndex !in validIndexRange -> {
                "Vocabulary entry '$word' has invalid sourceQuestionIndex: ${entry.sourceQuestionIndex}."
            }

            entry.masteryState !in validMasteryStates -> {
                "Vocabulary entry '$word' has invalid masteryState: '${entry.masteryState}'."
            }

            entry.lookupStatus !in validLookupStatuses -> {
                "Vocabulary entry '$word' has invalid lookupStatus: '${entry.lookupStatus}'."
            }

            entry.intervalDays < 1 -> {
                "Vocabulary entry '$word' has invalid intervalDays: ${entry.intervalDays}."
            }

            !isValidDateKey(entry.nextReviewDate) -> {
                "Vocabulary entry '$word' has invalid nextReviewDate: '${entry.nextReviewDate}'."
            }

            else -> {
                validateVocabularyCountersAndTimestamps(entry)
            }
        }
    }

    private fun validateVocabularyCountersAndTimestamps(entry: BackupVocabularyEntry): String? {
        val word = entry.normalizedWord
        return when {
            entry.unfamiliarMarkCount < 0 -> {
                "Vocabulary entry '$word' has negative unfamiliarMarkCount."
            }

            entry.contextEncounterCount < 0 || entry.contextCorrectCount < 0 -> {
                "Vocabulary entry '$word' has negative context encounter counters."
            }

            entry.contextCorrectCount > entry.contextEncounterCount -> {
                "Vocabulary entry '$word' has contextCorrectCount exceeding contextEncounterCount."
            }

            entry.createdAt < 0L || entry.updatedAt < 0L -> {
                "Vocabulary entry '$word' has negative timestamp."
            }

            entry.lastReviewedAt != null && entry.lastReviewedAt < 0L -> {
                "Vocabulary entry '$word' has negative lastReviewedAt."
            }

            else -> {
                null
            }
        }
    }

    fun validateCategoryDifficulties(difficulties: List<BackupCategoryDifficulty>): String? {
        val seenCategories = HashSet<String>(difficulties.size)
        return difficulties.firstNotNullOfOrNull { entry ->
            when {
                entry.category !in validCategories -> {
                    "Category difficulty has invalid category: '${entry.category}'."
                }

                !seenCategories.add(entry.category) -> {
                    "Duplicate category difficulty entry: '${entry.category}'."
                }

                else -> {
                    validateSingleCategoryDifficulty(entry)
                }
            }
        }
    }

    private fun validateSingleCategoryDifficulty(entry: BackupCategoryDifficulty): String? =
        when {
            AdaptiveBand.fromTenthsOrNull(entry.currentBandTenths) == null -> {
                "Category difficulty '${entry.category}' has invalid band tenths: ${entry.currentBandTenths}."
            }

            entry.consecutiveHighScoreCount < 0 -> {
                "Category difficulty '${entry.category}' has negative consecutiveHighScoreCount."
            }

            entry.lastScorePercent != null && entry.lastScorePercent !in 0..MAX_SCORE_PERCENT -> {
                "Category difficulty '${entry.category}' has invalid lastScorePercent: ${entry.lastScorePercent}."
            }

            entry.lastDelta !in validDifficultyDeltas -> {
                "Category difficulty '${entry.category}' has invalid lastDelta: '${entry.lastDelta}'."
            }

            entry.updatedAt < 0L -> {
                "Category difficulty '${entry.category}' has negative updatedAt."
            }

            else -> {
                null
            }
        }

    private const val MAX_SCORE_PERCENT = 100
}
