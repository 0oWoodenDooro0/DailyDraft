package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class GrammarCorrection(
    val startOffset: Int? = null,
    val endOffset: Int? = null,
    val originalExcerpt: String,
    val correctedText: String,
    val category: String,
    val explanation: String,
)
