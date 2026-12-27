package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus

@Entity(
    tableName = "diary_entries",
    indices = [
        Index(value = ["created_at"]),
        Index(value = ["updated_at"]),
        Index(value = ["review_status", "created_at"]),
    ],
)
data class DiaryEntryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val body: String,
    @ColumnInfo(name = "word_count")
    val wordCount: Int,
    @ColumnInfo(name = "review_status")
    val reviewStatus: ReviewStatus,
    @ColumnInfo(name = "pending_review_depth")
    val pendingReviewDepth: ReviewDepth?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
