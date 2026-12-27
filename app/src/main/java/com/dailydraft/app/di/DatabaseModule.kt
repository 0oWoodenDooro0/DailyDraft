package com.dailydraft.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.domain.review.TransactionRunner
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): DailyDraftDatabase =
        Room.databaseBuilder(
            context,
            DailyDraftDatabase::class.java,
            DailyDraftDatabase.DATABASE_NAME,
        ).build()

    @Provides
    fun provideDiaryEntryDao(database: DailyDraftDatabase): DiaryEntryDao = database.diaryEntryDao()

    @Provides
    fun provideReviewDao(database: DailyDraftDatabase): ReviewDao = database.reviewDao()

    @Provides
    fun provideVocabularyDao(database: DailyDraftDatabase): VocabularyDao = database.vocabularyDao()

    @Provides
    @Singleton
    fun provideTransactionRunner(database: DailyDraftDatabase): TransactionRunner =
        object : TransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T =
                database.withTransaction(block)
        }
}
