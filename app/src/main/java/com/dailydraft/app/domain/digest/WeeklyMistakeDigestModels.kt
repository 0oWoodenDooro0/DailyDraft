package com.dailydraft.app.domain.digest

import kotlinx.serialization.Serializable

@Serializable
data class PracticeSentence(
    val prompt: String,
    val suggestedCorrection: String,
    val focusNote: String,
)

@Serializable
data class MistakePattern(
    val title: String,
    val category: String,
    val occurrenceCount: Int,
    val summary: String,
    val examples: List<String>,
    val practiceSentences: List<PracticeSentence>,
)

data class WeeklyMistakeDigest(
    val id: Long = 0L,
    val windowStartMillis: Long,
    val windowEndMillis: Long,
    val sourceEntryCount: Int,
    val sourceCorrectionCount: Int,
    val isAiGenerated: Boolean,
    val modelId: String?,
    val patterns: List<MistakePattern>,
    val createdAt: Long,
)
