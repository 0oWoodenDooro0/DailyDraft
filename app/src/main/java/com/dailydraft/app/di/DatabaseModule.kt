package com.dailydraft.app.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dailydraft.app.data.local.DailyDraftDatabase
import com.dailydraft.app.data.local.dao.CategoryDifficultyDao
import com.dailydraft.app.data.local.dao.DailyQuizDao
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

    val MIGRATION_2_3: Migration =
        object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_quizzes` (
                        `date_key` TEXT NOT NULL,
                        `target_band` TEXT NOT NULL,
                        `questions_json` TEXT NOT NULL,
                        `translation_prompt_json` TEXT NOT NULL,
                        `translation_answer` TEXT NOT NULL,
                        `translation_evaluation_json` TEXT,
                        `self_checked` INTEGER NOT NULL,
                        `generation_model_id` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `completed_at` INTEGER,
                        PRIMARY KEY(`date_key`)
                    )
                    """.trimIndent(),
                )
                // Drop retired legacy diary/review/vocab/digest tables in FK-safe order.
                db.execSQL("DROP TABLE IF EXISTS `vocabulary_usage`")
                db.execSQL("DROP TABLE IF EXISTS `vocabulary_items`")
                db.execSQL("DROP TABLE IF EXISTS `reviews`")
                db.execSQL("DROP TABLE IF EXISTS `weekly_digests`")
                db.execSQL("DROP TABLE IF EXISTS `diary_entries`")
            }
        }

    val MIGRATION_3_4: Migration =
        object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `daily_quizzes` ADD COLUMN `category_bands_json` TEXT NOT NULL DEFAULT '{}'",
                )
                db.execSQL(
                    "ALTER TABLE `daily_quizzes` ADD COLUMN `target_vocabulary_words_json` TEXT NOT NULL DEFAULT '[]'",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `category_difficulty` (
                        `category` TEXT NOT NULL,
                        `current_band_tenths` INTEGER NOT NULL,
                        `consecutive_high_score_count` INTEGER NOT NULL,
                        `last_score_percent` INTEGER,
                        `last_delta` TEXT NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`category`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vocabulary_entries` (
                        `normalized_word` TEXT NOT NULL,
                        `display_word` TEXT NOT NULL,
                        `part_of_speech` TEXT NOT NULL,
                        `meaning_zh` TEXT NOT NULL,
                        `collocation_or_example` TEXT NOT NULL,
                        `source_date_key` TEXT,
                        `source_question_index` INTEGER,
                        `source_context_sentence` TEXT,
                        `mastery_state` TEXT NOT NULL,
                        `lookup_status` TEXT NOT NULL,
                        `interval_days` INTEGER NOT NULL,
                        `next_review_date` TEXT NOT NULL,
                        `unfamiliar_mark_count` INTEGER NOT NULL,
                        `context_encounter_count` INTEGER NOT NULL,
                        `context_correct_count` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        `last_reviewed_at` INTEGER,
                        PRIMARY KEY(`normalized_word`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vocabulary_entries_next_review_date` " +
                        "ON `vocabulary_entries` (`next_review_date`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vocabulary_entries_mastery_state` " +
                        "ON `vocabulary_entries` (`mastery_state`)",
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
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()

    @Provides
    fun provideDailyQuizDao(database: DailyDraftDatabase): DailyQuizDao = database.dailyQuizDao()

    @Provides
    fun provideCategoryDifficultyDao(database: DailyDraftDatabase): CategoryDifficultyDao =
        database.categoryDifficultyDao()

    @Provides
    fun provideVocabularyDao(database: DailyDraftDatabase): VocabularyDao = database.vocabularyDao()

    @Provides
    @Singleton
    fun provideTransactionRunner(database: DailyDraftDatabase): TransactionRunner =
        object : TransactionRunner {
            override suspend fun <T> runInTransaction(block: suspend () -> T): T = database.withTransaction(block)
        }
}
