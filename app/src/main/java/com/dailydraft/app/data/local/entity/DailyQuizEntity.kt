package com.dailydraft.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "daily_quizzes")
data class DailyQuizEntity(
    @PrimaryKey
    @ColumnInfo(name = "date_key")
    val dateKey: String,
    @ColumnInfo(name = "target_band")
    val targetBand: String,
    @ColumnInfo(name = "questions_json")
    val questionsJson: String,
    @ColumnInfo(name = "translation_prompt_json")
    val translationPromptJson: String,
    @ColumnInfo(name = "translation_answer")
    val translationAnswer: String,
    @ColumnInfo(name = "translation_evaluation_json")
    val translationEvaluationJson: String?,
    @ColumnInfo(name = "self_checked")
    val selfChecked: Boolean,
    @ColumnInfo(name = "generation_model_id")
    val generationModelId: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "completed_at")
    val completedAt: Long?,
    @ColumnInfo(name = "category_bands_json", defaultValue = "'{}'")
    val categoryBandsJson: String = "{}",
    @ColumnInfo(name = "target_vocabulary_words_json", defaultValue = "'[]'")
    val targetVocabularyWordsJson: String = "[]",
)
