package com.dailydraft.app.di

import com.dailydraft.app.data.remote.GeminiQuizClient
import com.dailydraft.app.domain.quiz.CategoryDifficultyCoordinator
import com.dailydraft.app.domain.quiz.DailyQuizCoordinator
import com.dailydraft.app.domain.quiz.QuestionVocabularyCoordinator
import com.dailydraft.app.domain.quiz.QuizAiClient
import com.dailydraft.app.domain.repository.ApiKeyStore
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.DegradedEventLogger
import com.dailydraft.app.domain.review.TransactionRunner
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class QuizModule {
    @Binds
    @Singleton
    abstract fun bindQuizAiClient(impl: GeminiQuizClient): QuizAiClient

    companion object {
        @Provides
        @Singleton
        fun provideVocabularyBankCoordinator(
            vocabularyRepository: VocabularyRepository,
            transactionRunner: TransactionRunner,
            quizAiClient: QuizAiClient,
            quizSettingsRepository: QuizSettingsRepository,
            apiKeyStore: ApiKeyStore,
            degradedEventLogger: DegradedEventLogger,
            clock: Clock,
        ): VocabularyBankCoordinator =
            VocabularyBankCoordinator(
                vocabularyRepository = vocabularyRepository,
                transactionRunner = transactionRunner,
                quizAiClient = quizAiClient,
                quizSettingsRepository = quizSettingsRepository,
                apiKeyStore = apiKeyStore,
                degradedEventLogger = degradedEventLogger,
                clock = clock,
            )

        @Provides
        @Singleton
        fun provideCategoryDifficultyCoordinator(
            dailyQuizRepository: DailyQuizRepository,
            categoryDifficultyRepository: CategoryDifficultyRepository,
            quizSettingsRepository: QuizSettingsRepository,
            transactionRunner: TransactionRunner,
            clock: Clock,
        ): CategoryDifficultyCoordinator =
            CategoryDifficultyCoordinator(
                dailyQuizRepository = dailyQuizRepository,
                categoryDifficultyRepository = categoryDifficultyRepository,
                quizSettingsRepository = quizSettingsRepository,
                transactionRunner = transactionRunner,
                clock = clock,
            )

        @Provides
        @Singleton
        fun provideQuestionVocabularyCoordinator(
            dailyQuizRepository: DailyQuizRepository,
            categoryDifficultyCoordinator: CategoryDifficultyCoordinator,
            vocabularyBankCoordinator: VocabularyBankCoordinator,
            transactionRunner: TransactionRunner,
            clock: Clock,
        ): QuestionVocabularyCoordinator =
            QuestionVocabularyCoordinator(
                dailyQuizRepository = dailyQuizRepository,
                categoryDifficultyCoordinator = categoryDifficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                transactionRunner = transactionRunner,
                clock = clock,
            )

        @Provides
        @Singleton
        fun provideDailyQuizCoordinator(
            dailyQuizRepository: DailyQuizRepository,
            categoryDifficultyCoordinator: CategoryDifficultyCoordinator,
            vocabularyBankCoordinator: VocabularyBankCoordinator,
            quizSettingsRepository: QuizSettingsRepository,
            apiKeyStore: ApiKeyStore,
            quizAiClient: QuizAiClient,
            transactionRunner: TransactionRunner,
            clock: Clock,
        ): DailyQuizCoordinator =
            DailyQuizCoordinator(
                dailyQuizRepository = dailyQuizRepository,
                categoryDifficultyCoordinator = categoryDifficultyCoordinator,
                vocabularyBankCoordinator = vocabularyBankCoordinator,
                quizSettingsRepository = quizSettingsRepository,
                apiKeyStore = apiKeyStore,
                quizAiClient = quizAiClient,
                transactionRunner = transactionRunner,
                clock = clock,
            )
    }
}
