package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.dailydraft.app.domain.model.ReviewDepth

@Entity(
    tableName = "reviews",
    foreignKeys = [
        ForeignKey(
            entity = DiaryEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entry_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["entry_id", "created_at"]),
    ],
)
data class ReviewEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "entry_id")
    val entryId: Long,
    @ColumnInfo(name = "reviewed_text_snapshot")
    val reviewedTextSnapshot: String,
    val depth: ReviewDepth,
    @ColumnInfo(name = "model_id")
    val modelId: String,
    @ColumnInfo(name = "grammar_band")
    val grammarBand: Double,
    @ColumnInfo(name = "lexical_band")
    val lexicalBand: Double,
    @ColumnInfo(name = "corrections_json")
    val correctionsJson: String,
    @ColumnInfo(name = "vocabulary_upgrades_json")
    val vocabularyUpgradesJson: String,
    @ColumnInfo(name = "natural_rewrite")
    val naturalRewrite: String,
    @ColumnInfo(name = "daily_focus")
    val dailyFocus: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)
