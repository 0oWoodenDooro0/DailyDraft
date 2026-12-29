package com.dailydraft.app.domain.review

fun interface DegradedEventLogger {
    fun warn(
        tag: String,
        message: String,
    )
}
