package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "weekly_digests",
    indices = [
        Index(value = ["created_at"]),
    ],
)
data class WeeklyMistakeDigestEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "window_start_millis")
    val windowStartMillis: Long,
    @ColumnInfo(name = "window_end_millis")
    val windowEndMillis: Long,
    @ColumnInfo(name = "source_entry_count")
    val sourceEntryCount: Int,
    @ColumnInfo(name = "source_correction_count")
    val sourceCorrectionCount: Int,
    @ColumnInfo(name = "is_ai_generated")
    val isAiGenerated: Boolean,
    @ColumnInfo(name = "model_id")
    val modelId: String?,
    @ColumnInfo(name = "patterns_json")
    val patternsJson: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
