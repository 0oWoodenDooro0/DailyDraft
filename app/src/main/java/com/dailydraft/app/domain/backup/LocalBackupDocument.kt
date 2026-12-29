package com.dailydraft.app.domain.backup

import kotlinx.serialization.Serializable

/**
 * Versioned, secret-free JSON representation of DailyDraft's local learning data (ADR-0004).
 *
 * The user's Gemini API key (`EncryptedApiKeyStore`) is strictly excluded from this model.
 */
@Serializable
data class LocalBackupDocument(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val diaryEntries: List<BackupDiaryEntry>,
    val reviews: List<BackupReview>,
    val vocabularyItems: List<BackupVocabularyItem>,
    val vocabularyUsages: List<BackupVocabularyUsage>,
    val weeklyDigests: List<BackupWeeklyDigest>,
    val settings: BackupSettings,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

@Serializable
data class BackupDiaryEntry(
    val id: Long,
    val body: String,
    val wordCount: Int,
    val reviewStatus: String,
    val pendingReviewDepth: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class BackupReview(
    val id: Long,
    val entryId: Long,
    val reviewedTextSnapshot: String,
    val depth: String,
    val modelId: String,
    val grammarBand: Double,
    val lexicalBand: Double,
    val correctionsJson: String,
    val vocabularyUpgradesJson: String,
    val naturalRewrite: String,
    val dailyFocus: String,
    val createdAt: Long,
)

@Serializable
data class BackupVocabularyItem(
    val id: Long,
    val expression: String,
    val normalizedExpression: String,
    val explanation: String,
    val exampleSentence: String,
    val sourceEntryId: Long? = null,
    val sourceReviewId: Long? = null,
    val stage: String,
    val practiceCount: Int,
    val lastPracticedAt: Long? = null,
    val createdAt: Long,
)

@Serializable
data class BackupVocabularyUsage(
    val vocabItemId: Long,
    val entryId: Long,
    val detectedAt: Long,
)

@Serializable
data class BackupWeeklyDigest(
    val id: Long,
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val sourceEntryCount: Int,
    val sourceCorrectionCount: Int,
    val isAiGenerated: Boolean,
    val modelId: String? = null,
    val patternsJson: String,
    val createdAt: Long,
)

@Serializable
data class BackupSettings(
    val standardModelId: String,
    val deeperModelId: String,
    val reminderEnabled: Boolean,
    val reminderHour: Int,
    val reminderMinute: Int,
)

data class BackupSummary(
    val entryCount: Int,
    val reviewCount: Int,
    val vocabularyCount: Int,
    val weeklyDigestCount: Int,
    val exportedAtMillis: Long,
)

sealed interface BackupValidationResult {
    data class Valid(
        val summary: BackupSummary,
    ) : BackupValidationResult

    data class Invalid(
        val reason: String,
    ) : BackupValidationResult
}

sealed interface BackupParseResult {
    data class Valid(
        val document: LocalBackupDocument,
        val summary: BackupSummary,
    ) : BackupParseResult

    data class Invalid(
        val errorMessage: String,
    ) : BackupParseResult
}

sealed interface RestoreOutcome {
    data class Success(
        val summary: BackupSummary,
    ) : RestoreOutcome

    data class InvalidBackup(
        val errorMessage: String,
    ) : RestoreOutcome

    data class Failure(
        val errorMessage: String,
    ) : RestoreOutcome
}
