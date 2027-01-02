package com.dailydraft.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.dailydraft.app.data.local.dao.CategoryDifficultyDao
import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.entity.CategoryDifficultyEntity
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.data.local.entity.VocabularyEntryEntity

@Database(
    entities = [
        DailyQuizEntity::class,
        CategoryDifficultyEntity::class,
        VocabularyEntryEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class DailyDraftDatabase : RoomDatabase() {
    abstract fun dailyQuizDao(): DailyQuizDao

    abstract fun categoryDifficultyDao(): CategoryDifficultyDao

    abstract fun vocabularyDao(): VocabularyDao

    companion object {
        const val DATABASE_NAME: String = "daily_draft.db"
    }
}
