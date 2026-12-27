package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ReviewDepth {
    STANDARD,
    DEEPER,
}
