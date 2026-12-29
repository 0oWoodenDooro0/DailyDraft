package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.digest.MistakePattern
import com.dailydraft.app.domain.model.GrammarCorrection
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.ReminderSettings
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewSettings
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyUpgrade
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

object LocalBackupValidator {
    private val json =
        Json {
            encodeDefaults = true
            prettyPrint = true
            ignoreUnknownKeys = true
            isLenient = false
            allowSpecialFloatingPointValues = false
        }

    private val validReviewStatuses = ReviewStatus.entries.map { it.name }.toSet()
    private val validReviewDepths = ReviewDepth.entries.map { it.name }.toSet()
    private val validMasteryStages = MasteryStage.entries.map { it.name }.toSet()

    fun encode(document: LocalBackupDocument): String = json.encodeToString(document)

    fun parseAndValidate(jsonText: String): BackupParseResult {
        if (jsonText.isBlank()) {
            return BackupParseResult.Invalid("Backup file is empty.")
        }

        val document =
            try {
                json.decodeFromString<LocalBackupDocument>(jsonText)
            } catch (_: SerializationException) {
                return BackupParseResult.Invalid("Backup file is not valid DailyDraft JSON.")
            } catch (_: IllegalArgumentException) {
                return BackupParseResult.Invalid("Backup file is malformed or has an unsupported structure.")
            }

        return when (val validation = validate(document)) {
            is BackupValidationResult.Valid -> BackupParseResult.Valid(document, validation.summary)
            is BackupValidationResult.Invalid -> BackupParseResult.Invalid(validation.reason)
        }
    }

    fun validate(document: LocalBackupDocument): BackupValidationResult {
        if (document.schemaVersion != LocalBackupDocument.CURRENT_SCHEMA_VERSION) {
            return invalid(
                "Unsupported backup schema version: ${document.schemaVersion}. Expected ${LocalBackupDocument.CURRENT_SCHEMA_VERSION}.",
            )
        }

        validateSettings(document.settings)?.let { return invalid(it) }

        val entryIds = HashSet<Long>(document.diaryEntries.size)
        for (entry in document.diaryEntries) {
            if (entry.id <= 0L) return invalid("Diary entry has non-positive ID: ${entry.id}.")
            if (!entryIds.add(entry.id)) return invalid("Duplicate diary entry ID: ${entry.id}.")
            if (entry.wordCount < 0) return invalid("Diary entry ${entry.id} has negative word count.")
            if (entry.reviewStatus !in validReviewStatuses) {
                return invalid("Diary entry ${entry.id} has invalid reviewStatus: '${entry.reviewStatus}'.")
            }
            if (entry.pendingReviewDepth != null && entry.pendingReviewDepth !in validReviewDepths) {
                return invalid("Diary entry ${entry.id} has invalid pendingReviewDepth: '${entry.pendingReviewDepth}'.")
            }
        }

        val reviewEntryById = HashMap<Long, Long>(document.reviews.size)
        for (review in document.reviews) {
            if (review.id <= 0L) return invalid("Review has non-positive ID: ${review.id}.")
            if (reviewEntryById.containsKey(review.id)) return invalid("Duplicate review ID: ${review.id}.")
            if (review.entryId !in entryIds) {
                return invalid("Review ${review.id} references missing diary entry ID: ${review.entryId}.")
            }
            if (review.depth !in validReviewDepths) {
                return invalid("Review ${review.id} has invalid depth: '${review.depth}'.")
            }
            if (!ReviewSettings.isValidModelId(review.modelId)) {
                return invalid("Review ${review.id} has invalid modelId.")
            }
            if (!isValidBandScore(review.grammarBand)) {
                return invalid("Review ${review.id} has invalid grammarBand: ${review.grammarBand}.")
            }
            if (!isValidBandScore(review.lexicalBand)) {
                return invalid("Review ${review.id} has invalid lexicalBand: ${review.lexicalBand}.")
            }
            if (!isValidCorrectionsJson(review.correctionsJson)) {
                return invalid("Review ${review.id} has malformed correctionsJson.")
            }
            if (!isValidVocabularyUpgradesJson(review.vocabularyUpgradesJson)) {
                return invalid("Review ${review.id} has malformed vocabularyUpgradesJson.")
            }
            reviewEntryById[review.id] = review.entryId
        }

        val vocabIds = HashSet<Long>(document.vocabularyItems.size)
        val normalizedExpressions = HashSet<String>(document.vocabularyItems.size)
        for (item in document.vocabularyItems) {
            if (item.id <= 0L) return invalid("Vocabulary item has non-positive ID: ${item.id}.")
            if (!vocabIds.add(item.id)) return invalid("Duplicate vocabulary item ID: ${item.id}.")
            if (!normalizedExpressions.add(item.normalizedExpression)) {
                return invalid("Duplicate vocabulary normalizedExpression: '${item.normalizedExpression}'.")
            }
            if (item.stage !in validMasteryStages) {
                return invalid("Vocabulary item ${item.id} has invalid stage: '${item.stage}'.")
            }
            if (item.practiceCount < 0) {
                return invalid("Vocabulary item ${item.id} has negative practiceCount.")
            }
            val sourceEntryId = item.sourceEntryId
            if (sourceEntryId != null && sourceEntryId !in entryIds) {
                return invalid("Vocabulary item ${item.id} references missing sourceEntryId: $sourceEntryId.")
            }
            val sourceReviewId = item.sourceReviewId
            if (sourceReviewId != null) {
                val reviewEntryId =
                    reviewEntryById[sourceReviewId]
                        ?: return invalid(
                            "Vocabulary item ${item.id} references missing sourceReviewId: $sourceReviewId.",
                        )
                if (sourceEntryId != null && reviewEntryId != sourceEntryId) {
                    return invalid(
                        "Vocabulary item ${item.id} sourceReviewId $sourceReviewId belongs to entry $reviewEntryId, not $sourceEntryId.",
                    )
                }
            }
        }

        val usageKeys = HashSet<Pair<Long, Long>>(document.vocabularyUsages.size)
        for (usage in document.vocabularyUsages) {
            if (usage.vocabItemId !in vocabIds) {
                return invalid("Vocabulary usage references missing vocabItemId: ${usage.vocabItemId}.")
            }
            if (usage.entryId !in entryIds) {
                return invalid("Vocabulary usage references missing entryId: ${usage.entryId}.")
            }
            if (!usageKeys.add(usage.vocabItemId to usage.entryId)) {
                return invalid("Duplicate vocabulary usage for (${usage.vocabItemId}, ${usage.entryId}).")
            }
        }

        val digestIds = HashSet<Long>(document.weeklyDigests.size)
        for (digest in document.weeklyDigests) {
            if (digest.id <= 0L) return invalid("Weekly digest has non-positive ID: ${digest.id}.")
            if (!digestIds.add(digest.id)) return invalid("Duplicate weekly digest ID: ${digest.id}.")
            if (digest.sourceEntryCount < 0) {
                return invalid("Weekly digest ${digest.id} has negative sourceEntryCount.")
            }
            if (digest.sourceCorrectionCount < 0) {
                return invalid("Weekly digest ${digest.id} has negative sourceCorrectionCount.")
            }
            if (digest.windowEndMillis < digest.windowStartMillis) {
                return invalid("Weekly digest ${digest.id} has windowEndMillis before windowStartMillis.")
            }
            if (!isValidPatternsJson(digest.patternsJson)) {
                return invalid("Weekly digest ${digest.id} has malformed patternsJson.")
            }
        }

        return BackupValidationResult.Valid(
            BackupSummary(
                entryCount = document.diaryEntries.size,
                reviewCount = document.reviews.size,
                vocabularyCount = document.vocabularyItems.size,
                weeklyDigestCount = document.weeklyDigests.size,
                exportedAtMillis = document.exportedAtMillis,
            ),
        )
    }

    internal fun isValidBandScore(value: Double): Boolean =
        value.isFinite() && value in 1.0..9.0 && ((value * 2.0) % 1.0 == 0.0)

    private fun validateSettings(settings: BackupSettings): String? {
        if (!ReviewSettings.isValidModelId(settings.standardModelId)) {
            return "Invalid standardModelId in backup settings."
        }
        if (!ReviewSettings.isValidModelId(settings.deeperModelId)) {
            return "Invalid deeperModelId in backup settings."
        }
        if (!ReminderSettings.isValidTime(settings.reminderHour, settings.reminderMinute)) {
            return "Invalid reminder time in backup settings."
        }
        return null
    }

    private fun isValidCorrectionsJson(raw: String): Boolean =
        try {
            json.decodeFromString<List<GrammarCorrection>>(raw)
            true
        } catch (_: SerializationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

    private fun isValidVocabularyUpgradesJson(raw: String): Boolean =
        try {
            json.decodeFromString<List<VocabularyUpgrade>>(raw)
            true
        } catch (_: SerializationException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

    private fun isValidPatternsJson(raw: String): Boolean {
        val patterns =
            try {
                json.decodeFromString<List<MistakePattern>>(raw)
            } catch (_: SerializationException) {
                return false
            } catch (_: IllegalArgumentException) {
                return false
            }
        return patterns.all { pattern ->
            pattern.title.isNotBlank() &&
                pattern.category.isNotBlank() &&
                pattern.summary.isNotBlank() &&
                pattern.occurrenceCount >= 1 &&
                pattern.practiceSentences.all { sentence ->
                    sentence.prompt.isNotBlank() &&
                        sentence.suggestedCorrection.isNotBlank() &&
                        sentence.focusNote.isNotBlank()
                }
        }
    }

    private fun invalid(reason: String): BackupValidationResult.Invalid = BackupValidationResult.Invalid(reason)
}
