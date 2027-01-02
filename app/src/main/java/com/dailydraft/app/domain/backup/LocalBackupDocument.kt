package com.dailydraft.app.domain.backup

import kotlinx.serialization.Serializable

/**
 * Versioned, secret-free JSON representation of DailyDraft's Daily IELTS Quiz,
 * Vocabulary Bank, and Category Difficulty data (ADR-0004, ADR-0005, ADR-0007).
 *
 * The user's Gemini API key (`EncryptedApiKeyStore`) is strictly excluded from this model.
 */
@Serializable
data class LocalBackupDocument(
    val schemaVersion: Int,
    val exportedAtMillis: Long,
    val dailyQuizzes: List<BackupDailyQuiz>,
    val quizSettings: BackupQuizSettings,
    val reminderSettings: BackupReminderSettings,
    val vocabularyEntries: List<BackupVocabularyEntry> = emptyList(),
    val categoryDifficulties: List<BackupCategoryDifficulty> = emptyList(),
) {
    companion object {
        const val LEGACY_V2_SCHEMA_VERSION: Int = 2
        const val CURRENT_SCHEMA_VERSION: Int = 3
    }
}

@Serializable
data class BackupDailyQuiz(
    val dateKey: String,
    val targetBand: String,
    val questionsJson: String,
    val translationPromptJson: String,
    val translationAnswer: String = "",
    val translationEvaluationJson: String? = null,
    val selfChecked: Boolean = false,
    val generationModelId: String,
    val createdAt: Long,
    val completedAt: Long? = null,
    val categoryBandsJson: String = "{}",
    val targetVocabularyWordsJson: String = "[]",
)

@Serializable
data class BackupVocabularyEntry(
    val normalizedWord: String,
    val displayWord: String,
    val partOfSpeech: String = "",
    val meaningZh: String = "",
    val collocationOrExample: String = "",
    val sourceDateKey: String? = null,
    val sourceQuestionIndex: Int? = null,
    val sourceContextSentence: String? = null,
    val masteryState: String,
    val lookupStatus: String,
    val intervalDays: Int,
    val nextReviewDate: String,
    val unfamiliarMarkCount: Int,
    val contextEncounterCount: Int,
    val contextCorrectCount: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val lastReviewedAt: Long? = null,
)

@Serializable
data class BackupCategoryDifficulty(
    val category: String,
    val currentBandTenths: Int,
    val consecutiveHighScoreCount: Int = 0,
    val lastScorePercent: Int? = null,
    val lastDelta: String,
    val updatedAt: Long = 0L,
)

@Serializable
data class BackupQuizSettings(
    val targetBand: String,
    val quizGeneratorModelId: String,
    val translationEvaluatorModelId: String,
)

@Serializable
data class BackupReminderSettings(
    val enabled: Boolean,
    val hour: Int,
    val minute: Int,
)

data class BackupSummary(
    val dailyQuizCount: Int,
    val completedQuizCount: Int,
    val exportedAtMillis: Long,
    val vocabularyEntryCount: Int = 0,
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
