package com.dailydraft.app.data.backup

import com.dailydraft.app.data.local.dao.CategoryDifficultyDao
import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.entity.CategoryDifficultyEntity
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.data.local.entity.VocabularyEntryEntity
import com.dailydraft.app.data.local.mapper.CategoryDifficultyEntityMapper.toEntity
import com.dailydraft.app.data.local.mapper.DailyQuizEntityMapper.toDomain
import com.dailydraft.app.domain.backup.BackupCategoryDifficulty
import com.dailydraft.app.domain.backup.BackupDailyQuiz
import com.dailydraft.app.domain.backup.BackupDatabaseSnapshot
import com.dailydraft.app.domain.backup.BackupVocabularyEntry
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupStore
import com.dailydraft.app.domain.model.QuestionCategory
import com.dailydraft.app.domain.model.TargetBand
import com.dailydraft.app.domain.quiz.AdaptiveDifficultyCalculator
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class RoomLocalBackupStore
    @Inject
    constructor(
        private val dailyQuizDao: DailyQuizDao,
        private val vocabularyDao: VocabularyDao,
        private val categoryDifficultyDao: CategoryDifficultyDao,
        private val transactionRunner: TransactionRunner,
        private val degradedEventLogger: DegradedEventLogger,
    ) : LocalBackupStore {
        // Intentional DB fault-isolation boundary: CancellationException and original exceptions
        // propagate (rolling back Room transactions), while logging a non-secret DEGRADED event.
        @Suppress("TooGenericExceptionCaught")
        override suspend fun readSnapshot(): BackupDatabaseSnapshot =
            try {
                transactionRunner.runInTransaction {
                    val quizzes = dailyQuizDao.getAllOrderByDateDesc().map { it.toBackup() }
                    val vocabularyEntries = vocabularyDao.getAllOrderByUpdatedDesc().map { it.toBackup() }
                    val categoryDifficulties = categoryDifficultyDao.getAll().map { it.toBackup() }
                    BackupDatabaseSnapshot(
                        dailyQuizzes = quizzes,
                        vocabularyEntries = vocabularyEntries,
                        categoryDifficulties = categoryDifficulties,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=\"DEGRADED\" event=\"backup_store_read_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                )
                throw e
            }

        // Intentional DB fault-isolation boundary: CancellationException and original exceptions
        // propagate (rolling back Room transactions), while logging a non-secret DEGRADED event.
        @Suppress("TooGenericExceptionCaught")
        override suspend fun replaceAll(document: LocalBackupDocument) {
            val quizEntities = document.dailyQuizzes.map { it.toEntity() }
            val isLegacyV2 = document.schemaVersion == LocalBackupDocument.LEGACY_V2_SCHEMA_VERSION
            val vocabEntities =
                if (isLegacyV2) emptyList() else document.vocabularyEntries.map { it.toEntity() }
            try {
                transactionRunner.runInTransaction {
                    dailyQuizDao.deleteAll()
                    vocabularyDao.deleteAll()
                    categoryDifficultyDao.deleteAll()
                    if (quizEntities.isNotEmpty()) {
                        dailyQuizDao.insertAllAbort(quizEntities)
                    }
                    if (vocabEntities.isNotEmpty()) {
                        vocabularyDao.insertAllAbort(vocabEntities)
                    }
                    val difficultyEntities = resolveCategoryDifficultyEntities(document, quizEntities, isLegacyV2)
                    if (difficultyEntities.isNotEmpty()) {
                        categoryDifficultyDao.insertAllAbort(difficultyEntities)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                degradedEventLogger.warn(
                    LOG_TAG,
                    "status=\"DEGRADED\" event=\"backup_store_replace_failed\" cause=\"${e::class.simpleName ?: "UnknownException"}\"",
                )
                throw e
            }
        }

        private fun resolveCategoryDifficultyEntities(
            document: LocalBackupDocument,
            quizEntities: List<DailyQuizEntity>,
            isLegacyV2: Boolean,
        ): List<CategoryDifficultyEntity> {
            val targetBand = TargetBand.valueOf(document.quizSettings.targetBand)
            if (isLegacyV2) {
                return AdaptiveDifficultyCalculator
                    .replayHistory(
                        allQuizzes = quizEntities.map { it.toDomain() },
                        targetBand = targetBand,
                        updatedAt = document.exportedAtMillis,
                    ).map { it.toEntity() }
            }

            val provided = document.categoryDifficulties.map { it.toEntity() }
            val providedCategories = provided.map { it.category }.toSet()
            val needsPartialSeed =
                provided.isNotEmpty() && providedCategories.size < QuestionCategory.entries.size
            val needsEmptySeed =
                provided.isEmpty() && quizEntities.any { it.completedAt != null }
            return if (needsPartialSeed || needsEmptySeed) {
                val seededByCategory =
                    AdaptiveDifficultyCalculator
                        .replayHistory(
                            allQuizzes = quizEntities.map { it.toDomain() },
                            targetBand = targetBand,
                            updatedAt = document.exportedAtMillis,
                        ).associateBy { it.category.name }
                val missing =
                    QuestionCategory.entries
                        .filter { it.name !in providedCategories }
                        .mapNotNull { category -> seededByCategory[category.name]?.toEntity() }
                provided + missing
            } else {
                provided
            }
        }

        private fun DailyQuizEntity.toBackup(): BackupDailyQuiz =
            BackupDailyQuiz(
                dateKey = dateKey,
                targetBand = targetBand,
                questionsJson = questionsJson,
                translationPromptJson = translationPromptJson,
                translationAnswer = translationAnswer,
                translationEvaluationJson = translationEvaluationJson,
                selfChecked = selfChecked,
                generationModelId = generationModelId,
                createdAt = createdAt,
                completedAt = completedAt,
                categoryBandsJson = categoryBandsJson,
                targetVocabularyWordsJson = targetVocabularyWordsJson,
            )

        private fun BackupDailyQuiz.toEntity(): DailyQuizEntity =
            DailyQuizEntity(
                dateKey = dateKey,
                targetBand = targetBand,
                questionsJson = questionsJson,
                translationPromptJson = translationPromptJson,
                translationAnswer = translationAnswer,
                translationEvaluationJson = translationEvaluationJson,
                selfChecked = selfChecked,
                generationModelId = generationModelId,
                createdAt = createdAt,
                completedAt = completedAt,
                categoryBandsJson = categoryBandsJson,
                targetVocabularyWordsJson = targetVocabularyWordsJson,
            )

        private fun VocabularyEntryEntity.toBackup(): BackupVocabularyEntry =
            BackupVocabularyEntry(
                normalizedWord = normalizedWord,
                displayWord = displayWord,
                partOfSpeech = partOfSpeech,
                meaningZh = meaningZh,
                collocationOrExample = collocationOrExample,
                sourceDateKey = sourceDateKey,
                sourceQuestionIndex = sourceQuestionIndex,
                sourceContextSentence = sourceContextSentence,
                masteryState = masteryState,
                lookupStatus = lookupStatus,
                intervalDays = intervalDays,
                nextReviewDate = nextReviewDate,
                unfamiliarMarkCount = unfamiliarMarkCount,
                contextEncounterCount = contextEncounterCount,
                contextCorrectCount = contextCorrectCount,
                createdAt = createdAt,
                updatedAt = updatedAt,
                lastReviewedAt = lastReviewedAt,
            )

        private fun BackupVocabularyEntry.toEntity(): VocabularyEntryEntity =
            VocabularyEntryEntity(
                normalizedWord = normalizedWord,
                displayWord = displayWord,
                partOfSpeech = partOfSpeech,
                meaningZh = meaningZh,
                collocationOrExample = collocationOrExample,
                sourceDateKey = sourceDateKey,
                sourceQuestionIndex = sourceQuestionIndex,
                sourceContextSentence = sourceContextSentence,
                masteryState = masteryState,
                lookupStatus = lookupStatus,
                intervalDays = intervalDays,
                nextReviewDate = nextReviewDate,
                unfamiliarMarkCount = unfamiliarMarkCount,
                contextEncounterCount = contextEncounterCount,
                contextCorrectCount = contextCorrectCount,
                createdAt = createdAt,
                updatedAt = updatedAt,
                lastReviewedAt = lastReviewedAt,
            )

        private fun CategoryDifficultyEntity.toBackup(): BackupCategoryDifficulty =
            BackupCategoryDifficulty(
                category = category,
                currentBandTenths = currentBandTenths,
                consecutiveHighScoreCount = consecutiveHighScoreCount,
                lastScorePercent = lastScorePercent,
                lastDelta = lastDelta,
                updatedAt = updatedAt,
            )

        private fun BackupCategoryDifficulty.toEntity(): CategoryDifficultyEntity =
            CategoryDifficultyEntity(
                category = category,
                currentBandTenths = currentBandTenths,
                consecutiveHighScoreCount = consecutiveHighScoreCount,
                lastScorePercent = lastScorePercent,
                lastDelta = lastDelta,
                updatedAt = updatedAt,
            )

        companion object {
            private const val LOG_TAG = "RoomLocalBackupStore"
        }
    }
