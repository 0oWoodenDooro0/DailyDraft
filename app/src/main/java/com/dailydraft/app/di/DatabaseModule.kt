package com.dailydraft.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.dao.VocabularyUsageDao
import com.dailydraft.app.data.local.dao.WeeklyDigestDao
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
    val MIGRATION_1_2: Migration =
        object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `weekly_digests` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `window_start_millis` INTEGER NOT NULL,
                        `window_end_millis` INTEGER NOT NULL,
                        `source_entry_count` INTEGER NOT NULL,
                        `source_correction_count` INTEGER NOT NULL,
                        `is_ai_generated` INTEGER NOT NULL,
                        `model_id` TEXT,
                        `patterns_json` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_weekly_digests_created_at` ON `weekly_digests` (`created_at`)",
                )
            }
        }

    @Provides
    @Singleton
    fun provideDatabase(
        @ApplicationContext context: Context,
    ): DailyDraftDatabase =
        Room
            .databaseBuilder(
                context,
                DailyDraftDatabase::class.java,
                DailyDraftDatabase.DATABASE_NAME,
            ).addMigrations(MIGRATION_1_2)
            .build()

    @Provides
    fun provideDiaryEntryDao(database: DailyDraftDatabase): DiaryEntryDao = database.diaryEntryDao()

    @Provides
    fun provideReviewDao(database: DailyDraftDatabase): ReviewDao = database.reviewDao()

    @Provides
    fun provideVocabularyDao(database: DailyDraftDatabase): VocabularyDao = database.vocabularyDao()

    @Provides
    fun provideVocabularyUsageDao(database: DailyDraftDatabase): VocabularyUsageDao = database.vocabularyUsageDao()

    @Provides
    fun provideWeeklyDigestDao(database: DailyDraftDatabase): WeeklyDigestDao = database.weeklyDigestDao()

    @Provides
    @Singleton
    fun provideTransactionRunner(database: DailyDraftDatabase): TransactionRunner =
        object : TransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction(block)
        }
}
