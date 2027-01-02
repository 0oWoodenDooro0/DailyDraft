package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vocabulary_entries",
    indices = [
        Index(value = ["next_review_date"]),
        Index(value = ["mastery_state"]),
    ],
)
data class VocabularyEntryEntity(
    @PrimaryKey
    @ColumnInfo(name = "normalized_word")
    val normalizedWord: String,
    @ColumnInfo(name = "display_word")
    val displayWord: String,
    @ColumnInfo(name = "part_of_speech")
    val partOfSpeech: String,
    @ColumnInfo(name = "meaning_zh")
    val meaningZh: String,
    @ColumnInfo(name = "collocation_or_example")
    val collocationOrExample: String,
    @ColumnInfo(name = "source_date_key")
    val sourceDateKey: String?,
    @ColumnInfo(name = "source_question_index")
    val sourceQuestionIndex: Int?,
    @ColumnInfo(name = "source_context_sentence")
    val sourceContextSentence: String?,
    @ColumnInfo(name = "mastery_state")
    val masteryState: String,
    @ColumnInfo(name = "lookup_status")
    val lookupStatus: String,
    @ColumnInfo(name = "interval_days")
    val intervalDays: Int,
    @ColumnInfo(name = "next_review_date")
    val nextReviewDate: String,
    @ColumnInfo(name = "unfamiliar_mark_count")
    val unfamiliarMarkCount: Int,
    @ColumnInfo(name = "context_encounter_count")
    val contextEncounterCount: Int,
    @ColumnInfo(name = "context_correct_count")
    val contextCorrectCount: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "last_reviewed_at")
    val lastReviewedAt: Long?,
)
