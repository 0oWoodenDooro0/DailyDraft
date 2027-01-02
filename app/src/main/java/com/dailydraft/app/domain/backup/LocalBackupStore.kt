package com.dailydraft.app.domain.backup

data class BackupDatabaseSnapshot(
    val dailyQuizzes: List<BackupDailyQuiz>,
    val vocabularyEntries: List<BackupVocabularyEntry> = emptyList(),
    val categoryDifficulties: List<BackupCategoryDifficulty> = emptyList(),
)

interface LocalBackupStore {
    suspend fun readSnapshot(): BackupDatabaseSnapshot

    /**
     * Atomically replaces all `daily_quizzes`, `vocabulary_entries`, and `category_difficulty` rows
     * with [document]'s contents inside a single transaction.
     */
    suspend fun replaceAll(document: LocalBackupDocument)
}
