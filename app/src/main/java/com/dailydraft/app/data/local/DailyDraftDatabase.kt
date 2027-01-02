package com.dailydraft.app.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.dailydraft.app.data.local.converter.DatabaseConverters
import com.dailydraft.app.data.local.dao.DailyQuizDao
import com.dailydraft.app.data.local.dao.DiaryEntryDao
import com.dailydraft.app.data.local.dao.ReviewDao
import com.dailydraft.app.data.local.dao.VocabularyDao
import com.dailydraft.app.data.local.dao.VocabularyUsageDao
import com.dailydraft.app.data.local.dao.WeeklyDigestDao
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.data.local.entity.DiaryEntryEntity
import com.dailydraft.app.data.local.entity.ReviewEntity
import com.dailydraft.app.data.local.entity.VocabularyItemEntity
import com.dailydraft.app.data.local.entity.VocabularyUsageEntity
import com.dailydraft.app.data.local.entity.WeeklyMistakeDigestEntity

@Database(
    entities = [
        DiaryEntryEntity::class,
        ReviewEntity::class,
        VocabularyItemEntity::class,
        VocabularyUsageEntity::class,
        WeeklyMistakeDigestEntity::class,
        DailyQuizEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
@TypeConverters(DatabaseConverters::class)
abstract class DailyDraftDatabase : RoomDatabase() {
    abstract fun diaryEntryDao(): DiaryEntryDao

    abstract fun reviewDao(): ReviewDao

    abstract fun vocabularyDao(): VocabularyDao

    abstract fun vocabularyUsageDao(): VocabularyUsageDao

    abstract fun weeklyDigestDao(): WeeklyDigestDao

    abstract fun dailyQuizDao(): DailyQuizDao

    companion object {
        const val DATABASE_NAME: String = "daily_draft.db"
    }
}
