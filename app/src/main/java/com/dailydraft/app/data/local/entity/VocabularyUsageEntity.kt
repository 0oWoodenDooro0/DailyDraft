package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

@Entity(
    tableName = "vocabulary_usage",
    primaryKeys = ["vocab_item_id", "entry_id"],
    foreignKeys = [
        ForeignKey(
            entity = VocabularyItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["vocab_item_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = DiaryEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["entry_id"]),
    ],
)
data class VocabularyUsageEntity(
    @ColumnInfo(name = "vocab_item_id")
    val vocabItemId: Long,
    @ColumnInfo(name = "entry_id")
    val entryId: Long,
    @ColumnInfo(name = "detected_at")
    val detectedAt: Long,
)
