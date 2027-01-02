package com.dailydraft.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.entity.DailyQuizEntity

@Database(
    entities = [
        DailyQuizEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class DailyDraftDatabase : RoomDatabase() {
    abstract fun dailyQuizDao(): DailyQuizDao

    companion object {
        const val DATABASE_NAME: String = "daily_draft.db"
    }
}
