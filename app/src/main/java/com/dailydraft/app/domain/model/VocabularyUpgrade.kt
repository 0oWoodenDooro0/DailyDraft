package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class VocabularyUpgrade(
    val expression: String,
    val explanation: String,
    val exampleSentence: String,
)
