package com.dailydraft.app.domain.backup

import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.Review

data class BackupDatabaseSnapshot(
    val diaryEntries: List<BackupDiaryEntry>,
    val reviews: List<BackupReview>,
    val vocabularyItems: List<BackupVocabularyItem>,
    val vocabularyUsages: List<BackupVocabularyUsage>,
    val weeklyDigests: List<BackupWeeklyDigest>,
)

interface LocalBackupStore {
    suspend fun readSnapshot(): BackupDatabaseSnapshot

    /**
     * Atomically replaces all five Room tables with [document]'s contents inside a single transaction.
     */
    suspend fun replaceAll(document: LocalBackupDocument)

    suspend fun readEntriesAndReviews(): Pair<List<DiaryEntry>, List<Review>>
}
