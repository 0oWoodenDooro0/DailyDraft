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
        val scope = ValidationScope()
        val validationError =
            if (document.schemaVersion != LocalBackupDocument.CURRENT_SCHEMA_VERSION) {
                "Unsupported backup schema version: ${document.schemaVersion}. Expected ${LocalBackupDocument.CURRENT_SCHEMA_VERSION}."
            } else {
                validateSettings(document.settings)
                    ?: validateDiaryEntries(document.diaryEntries, scope)
                    ?: validateReviews(document.reviews, scope)
                    ?: validateVocabulary(document.vocabularyItems, document.vocabularyUsages, scope)
                    ?: validateWeeklyDigests(document.weeklyDigests)
            }
        if (validationError != null) {
            return BackupValidationResult.Invalid(validationError)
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

    private fun validateDiaryEntries(
        entries: List<BackupDiaryEntry>,
        scope: ValidationScope,
    ): String? =
        entries.firstNotNullOfOrNull { entry ->
            when {
                entry.id <= 0L -> {
                    "Diary entry has non-positive ID: ${entry.id}."
                }

                !scope.entryIds.add(entry.id) -> {
                    "Duplicate diary entry ID: ${entry.id}."
                }

                entry.wordCount < 0 -> {
                    "Diary entry ${entry.id} has negative word count."
                }

                entry.reviewStatus !in validReviewStatuses -> {
                    "Diary entry ${entry.id} has invalid reviewStatus: '${entry.reviewStatus}'."
                }

                entry.pendingReviewDepth != null && entry.pendingReviewDepth !in validReviewDepths -> {
                    "Diary entry ${entry.id} has invalid pendingReviewDepth: '${entry.pendingReviewDepth}'."
                }

                else -> {
                    null
                }
            }
        }

    private fun validateReviews(
        reviews: List<BackupReview>,
        scope: ValidationScope,
    ): String? =
        reviews.firstNotNullOfOrNull { review ->
            when {
                review.id <= 0L -> {
                    "Review has non-positive ID: ${review.id}."
                }

                scope.reviewEntryById.containsKey(review.id) -> {
                    "Duplicate review ID: ${review.id}."
                }

                review.entryId !in scope.entryIds -> {
                    "Review ${review.id} references missing diary entry ID: ${review.entryId}."
                }

                review.depth !in validReviewDepths -> {
                    "Review ${review.id} has invalid depth: '${review.depth}'."
                }

                !ReviewSettings.isValidModelId(review.modelId) -> {
                    "Review ${review.id} has invalid modelId."
                }

                !isValidBandScore(review.grammarBand) -> {
                    "Review ${review.id} has invalid grammarBand: ${review.grammarBand}."
                }

                !isValidBandScore(review.lexicalBand) -> {
                    "Review ${review.id} has invalid lexicalBand: ${review.lexicalBand}."
                }

                !isValidListJson<GrammarCorrection>(review.correctionsJson) -> {
                    "Review ${review.id} has malformed correctionsJson."
                }

                !isValidListJson<VocabularyUpgrade>(review.vocabularyUpgradesJson) -> {
                    "Review ${review.id} has malformed vocabularyUpgradesJson."
                }

                else -> {
                    scope.reviewEntryById[review.id] = review.entryId
                    null
                }
            }
        }

    private fun validateVocabulary(
        items: List<BackupVocabularyItem>,
        usages: List<BackupVocabularyUsage>,
        scope: ValidationScope,
    ): String? {
        val itemError =
            items.firstNotNullOfOrNull { item ->
                if (item.id <= 0L) {
                    "Vocabulary item has non-positive ID: ${item.id}."
                } else if (!scope.vocabIds.add(item.id)) {
                    "Duplicate vocabulary item ID: ${item.id}."
                } else if (!scope.normalizedExpressions.add(item.normalizedExpression)) {
                    "Duplicate vocabulary normalizedExpression: '${item.normalizedExpression}'."
                } else if (item.stage !in validMasteryStages) {
                    "Vocabulary item ${item.id} has invalid stage: '${item.stage}'."
                } else if (item.practiceCount < 0) {
                    "Vocabulary item ${item.id} has negative practiceCount."
                } else if (item.sourceEntryId != null && item.sourceEntryId !in scope.entryIds) {
                    "Vocabulary item ${item.id} references missing sourceEntryId: ${item.sourceEntryId}."
                } else {
                    vocabularySourceError(item, scope)
                }
            }
        if (itemError != null) {
            return itemError
        }
        val usageKeys = HashSet<Pair<Long, Long>>(usages.size)
        return usages.firstNotNullOfOrNull { usage ->
            when {
                usage.vocabItemId !in scope.vocabIds -> {
                    "Vocabulary usage references missing vocabItemId: ${usage.vocabItemId}."
                }

                usage.entryId !in scope.entryIds -> {
                    "Vocabulary usage references missing entryId: ${usage.entryId}."
                }

                !usageKeys.add(usage.vocabItemId to usage.entryId) -> {
                    "Duplicate vocabulary usage for (${usage.vocabItemId}, ${usage.entryId})."
                }

                else -> {
                    null
                }
            }
        }
    }

    private fun vocabularySourceError(
        item: BackupVocabularyItem,
        scope: ValidationScope,
    ): String? {
        val sourceReviewId = item.sourceReviewId ?: return null
        val reviewEntryId =
            scope.reviewEntryById[sourceReviewId]
                ?: return "Vocabulary item ${item.id} references missing sourceReviewId: $sourceReviewId."
        if (item.sourceEntryId != null && reviewEntryId != item.sourceEntryId) {
            return "Vocabulary item ${item.id} sourceReviewId $sourceReviewId belongs to entry $reviewEntryId, " +
                "not ${item.sourceEntryId}."
        }
        return null
    }

    private fun validateWeeklyDigests(digests: List<BackupWeeklyDigest>): String? {
        val digestIds = HashSet<Long>(digests.size)
        return digests.firstNotNullOfOrNull { digest ->
            when {
                digest.id <= 0L -> {
                    "Weekly digest has non-positive ID: ${digest.id}."
                }

                !digestIds.add(digest.id) -> {
                    "Duplicate weekly digest ID: ${digest.id}."
                }

                digest.sourceEntryCount < 0 -> {
                    "Weekly digest ${digest.id} has negative sourceEntryCount."
                }

                digest.sourceCorrectionCount < 0 -> {
                    "Weekly digest ${digest.id} has negative sourceCorrectionCount."
                }

                digest.windowEndMillis < digest.windowStartMillis -> {
                    "Weekly digest ${digest.id} has windowEndMillis before windowStartMillis."
                }

                !isValidPatternsJson(digest.patternsJson) -> {
                    "Weekly digest ${digest.id} has malformed patternsJson."
                }

                else -> {
                    null
                }
            }
        }
    }

    private inline fun <reified T> isValidListJson(raw: String): Boolean =
        try {
            json.decodeFromString<List<T>>(raw)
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

    private class ValidationScope {
        val entryIds = HashSet<Long>()
        val reviewEntryById = HashMap<Long, Long>()
        val vocabIds = HashSet<Long>()
        val normalizedExpressions = HashSet<String>()
    }
}
