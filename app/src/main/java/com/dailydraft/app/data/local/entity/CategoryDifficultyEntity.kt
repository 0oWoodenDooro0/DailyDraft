package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "category_difficulty")
data class CategoryDifficultyEntity(
    @PrimaryKey
    @ColumnInfo(name = "category")
    val category: String,
    @ColumnInfo(name = "current_band_tenths")
    val currentBandTenths: Int,
    @ColumnInfo(name = "consecutive_high_score_count")
    val consecutiveHighScoreCount: Int,
    @ColumnInfo(name = "last_score_percent")
    val lastScorePercent: Int?,
    @ColumnInfo(name = "last_delta")
    val lastDelta: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
)
