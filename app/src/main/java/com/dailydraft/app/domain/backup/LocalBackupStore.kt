package com.dailydraft.app.domain.backup

data class BackupDatabaseSnapshot(
    val dailyQuizzes: List<BackupDailyQuiz>,
)

interface LocalBackupStore {
    suspend fun readSnapshot(): BackupDatabaseSnapshot

    /**
     * Atomically replaces all `daily_quizzes` rows with [document]'s contents inside a single transaction.
     */
    suspend fun replaceAll(document: LocalBackupDocument)
}
