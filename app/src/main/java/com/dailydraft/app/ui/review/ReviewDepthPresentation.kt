package com.dailydraft.app.ui.review

import com.dailydraft.app.domain.model.ReviewDepth

internal fun ReviewDepth.label(): String =
    when (this) {
        ReviewDepth.STANDARD -> "Standard"
        ReviewDepth.DEEPER -> "Deeper"
    }
