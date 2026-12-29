package com.dailydraft.app.data.backup

import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.dao.VocabularyUsageDao
import com.dailydraft.app.data.local.dao.WeeklyDigestDao
import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.data.local.entity.ReviewEntity
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity
import com.dailydraft.app.data.local.entity.WeeklyMistakeDigestEntity
import com.dailydraft.app.data.local.mapper.EntityMappers.toDomain
import com.dailydraft.app.domain.backup.BackupDatabaseSnapshot
import com.dailydraft.app.domain.backup.BackupDiaryEntry
import com.dailydraft.app.domain.backup.BackupReview
import com.dailydraft.app.domain.backup.BackupVocabularyItem
import com.dailydraft.app.domain.backup.BackupVocabularyUsage
import com.dailydraft.app.domain.backup.BackupWeeklyDigest
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupStore
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.review.TransactionRunner
import javax.inject.Inject

class RoomLocalBackupStore
    @Inject
    constructor(
        private val diaryEntryDao: DiaryEntryDao,
        private val reviewDao: ReviewDao,
        private val vocabularyDao: VocabularyDao,
        private val vocabularyUsageDao: VocabularyUsageDao,
        private val weeklyDigestDao: WeeklyDigestDao,
        private val transactionRunner: TransactionRunner,
    ) : LocalBackupStore {
        override suspend fun readSnapshot(): BackupDatabaseSnapshot =
            transactionRunner.runInTransaction {
                val entries = diaryEntryDao.getAllEntries().map { it.toBackup() }
                val reviews = reviewDao.getAllReviews().map { it.toBackup() }
                val vocabItems = vocabularyDao.getAllItems().map { it.toBackup() }
                val vocabUsages = vocabularyUsageDao.getAllUsages().map { it.toBackup() }
                val weeklyDigests =
                    weeklyDigestDao
                        .getAllDigests()
                        .sortedWith(compareBy<WeeklyMistakeDigestEntity> { it.createdAt }.thenBy { it.id })
                        .map { it.toBackup() }
                BackupDatabaseSnapshot(
                    diaryEntries = entries,
                    reviews = reviews,
                    vocabularyItems = vocabItems,
                    vocabularyUsages = vocabUsages,
                    weeklyDigests = weeklyDigests,
                )
            }

        override suspend fun replaceAll(document: LocalBackupDocument) {
            val entries = document.diaryEntries.map { it.toEntity() }
            val reviews = document.reviews.map { it.toEntity() }
            val vocabItems = document.vocabularyItems.map { it.toEntity() }
            val vocabUsages = document.vocabularyUsages.map { it.toEntity() }
            val digests = document.weeklyDigests.map { it.toEntity() }

            transactionRunner.runInTransaction {
                // Delete child tables before parent tables so SQLite FK constraints remain satisfied.
                vocabularyUsageDao.deleteAllUsages()
                vocabularyDao.deleteAllItems()
                reviewDao.deleteAllReviews()
                weeklyDigestDao.deleteAllDigests()
                diaryEntryDao.deleteAllEntries()

                // Insert parent tables before child tables so every FK target exists.
                if (entries.isNotEmpty()) diaryEntryDao.insertEntries(entries)
                if (reviews.isNotEmpty()) reviewDao.insertReviews(reviews)
                if (vocabItems.isNotEmpty()) vocabularyDao.insertItems(vocabItems)
                if (vocabUsages.isNotEmpty()) vocabularyUsageDao.insertUsages(vocabUsages)
                if (digests.isNotEmpty()) weeklyDigestDao.insertDigests(digests)
            }
        }

        override suspend fun readEntriesAndReviews(): Pair<List<DiaryEntry>, List<Review>> {
            val entries = diaryEntryDao.getAllEntries().map { it.toDomain() }
            val reviews = reviewDao.getAllReviews().map { it.toDomain() }
            return entries to reviews
        }

        private fun DiaryEntryEntity.toBackup() =
            BackupDiaryEntry(
                id = id,
                body = body,
                wordCount = wordCount,
                reviewStatus = reviewStatus.name,
                pendingReviewDepth = pendingReviewDepth?.name,
                createdAt = createdAt,
                updatedAt = updatedAt,
            )

        private fun BackupDiaryEntry.toEntity() =
            DiaryEntryEntity(
                id = id,
                body = body,
                wordCount = wordCount,
                reviewStatus = ReviewStatus.valueOf(reviewStatus),
                pendingReviewDepth = pendingReviewDepth?.let(ReviewDepth::valueOf),
                createdAt = createdAt,
                updatedAt = updatedAt,
            )

        private fun ReviewEntity.toBackup() =
            BackupReview(
                id = id,
                entryId = entryId,
                reviewedTextSnapshot = reviewedTextSnapshot,
                depth = depth.name,
                modelId = modelId,
                grammarBand = grammarBand,
                lexicalBand = lexicalBand,
                correctionsJson = correctionsJson,
                vocabularyUpgradesJson = vocabularyUpgradesJson,
                naturalRewrite = naturalRewrite,
                dailyFocus = dailyFocus,
                createdAt = createdAt,
            )

        private fun BackupReview.toEntity() =
            ReviewEntity(
                id = id,
                entryId = entryId,
                reviewedTextSnapshot = reviewedTextSnapshot,
                depth = ReviewDepth.valueOf(depth),
                modelId = modelId,
                grammarBand = grammarBand,
                lexicalBand = lexicalBand,
                correctionsJson = correctionsJson,
                vocabularyUpgradesJson = vocabularyUpgradesJson,
                naturalRewrite = naturalRewrite,
                dailyFocus = dailyFocus,
                createdAt = createdAt,
            )

        private fun VocabularyItemEntity.toBackup() =
            BackupVocabularyItem(
                id = id,
                expression = expression,
                normalizedExpression = normalizedExpression,
                explanation = explanation,
                exampleSentence = exampleSentence,
                sourceEntryId = sourceEntryId,
                sourceReviewId = sourceReviewId,
                stage = stage.name,
                practiceCount = practiceCount,
                lastPracticedAt = lastPracticedAt,
                createdAt = createdAt,
            )

        private fun BackupVocabularyItem.toEntity() =
            VocabularyItemEntity(
                id = id,
                expression = expression,
                normalizedExpression = normalizedExpression,
                explanation = explanation,
                exampleSentence = exampleSentence,
                sourceEntryId = sourceEntryId,
                sourceReviewId = sourceReviewId,
                stage = MasteryStage.valueOf(stage),
                practiceCount = practiceCount,
                lastPracticedAt = lastPracticedAt,
                createdAt = createdAt,
            )

        private fun VocabularyUsageEntity.toBackup() =
            BackupVocabularyUsage(
                vocabItemId = vocabItemId,
                entryId = entryId,
                detectedAt = detectedAt,
            )

        private fun BackupVocabularyUsage.toEntity() =
            VocabularyUsageEntity(
                vocabItemId = vocabItemId,
                entryId = entryId,
                detectedAt = detectedAt,
            )

        private fun WeeklyMistakeDigestEntity.toBackup() =
            BackupWeeklyDigest(
                id = id,
                windowStartMillis = windowStartMillis,
                windowEndMillis = windowEndMillis,
                sourceEntryCount = sourceEntryCount,
                sourceCorrectionCount = sourceCorrectionCount,
                isAiGenerated = isAiGenerated,
                modelId = modelId,
                patternsJson = patternsJson,
                createdAt = createdAt,
            )

        private fun BackupWeeklyDigest.toEntity() =
            WeeklyMistakeDigestEntity(
                id = id,
                windowStartMillis = windowStartMillis,
                windowEndMillis = windowEndMillis,
                sourceEntryCount = sourceEntryCount,
                sourceCorrectionCount = sourceCorrectionCount,
                isAiGenerated = isAiGenerated,
                modelId = modelId,
                patternsJson = patternsJson,
                createdAt = createdAt,
            )
    }
