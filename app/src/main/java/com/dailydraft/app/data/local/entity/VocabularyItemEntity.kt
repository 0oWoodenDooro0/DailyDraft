package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dailydraft.app.domain.model.MasteryStage

@Entity(
    tableName = "vocabulary_items",
    foreignKeys = [
        ForeignKey(
            entity = DiaryEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_entry_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = ReviewEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_review_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["normalized_expression"], unique = true),
        Index(value = ["source_entry_id"]),
        Index(value = ["source_review_id"]),
        Index(value = ["stage", "practice_count"]),
    ],
)
data class VocabularyItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val expression: String,
    @ColumnInfo(name = "normalized_expression")
    val normalizedExpression: String,
    val explanation: String,
    @ColumnInfo(name = "example_sentence")
    val exampleSentence: String,
    @ColumnInfo(name = "source_entry_id")
    val sourceEntryId: Long?,
    @ColumnInfo(name = "source_review_id")
    val sourceReviewId: Long?,
    val stage: MasteryStage,
    @ColumnInfo(name = "practice_count")
    val practiceCount: Int,
    @ColumnInfo(name = "last_practiced_at")
    val lastPracticedAt: Long?,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
