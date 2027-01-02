package com.dailydraft.app.data.backup

import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.domain.backup.BackupDailyQuiz
import com.dailydraft.app.domain.backup.BackupDatabaseSnapshot
import com.dailydraft.app.domain.backup.LocalBackupDocument
import com.dailydraft.app.domain.backup.LocalBackupStore
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

class RoomLocalBackupStore
    @Inject
    constructor(
        private val dailyQuizDao: DailyQuizDao,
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
                    BackupDatabaseSnapshot(dailyQuizzes = quizzes)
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
            val entities = document.dailyQuizzes.map { it.toEntity() }
            try {
                transactionRunner.runInTransaction {
                    dailyQuizDao.deleteAll()
                    if (entities.isNotEmpty()) {
                        dailyQuizDao.insertAllAbort(entities)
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
            )

        companion object {
            private const val LOG_TAG = "RoomLocalBackupStore"
        }
    }
