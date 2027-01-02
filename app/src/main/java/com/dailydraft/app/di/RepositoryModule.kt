package com.dailydraft.app.di

import com.dailydraft.app.data.repository.RoomDailyQuizRepository
import com.dailydraft.app.data.repository.RoomJournalRepository
import com.dailydraft.app.data.repository.RoomReviewRepository
import com.dailydraft.app.data.repository.RoomVocabularyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindJournalRepository(impl: RoomJournalRepository): JournalRepository

    @Binds
    @Singleton
    abstract fun bindReviewRepository(impl: RoomReviewRepository): ReviewRepository

    @Binds
    @Singleton
    abstract fun bindVocabularyRepository(impl: RoomVocabularyRepository): VocabularyRepository

    @Binds
    @Singleton
    abstract fun bindDailyQuizRepository(impl: RoomDailyQuizRepository): DailyQuizRepository
}
