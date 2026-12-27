package com.dailydraft.app.di

import android.content.Context
import androidx.room.Room
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.dao.VocabularyDao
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
}
