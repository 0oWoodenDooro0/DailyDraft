package com.dailydraft.app.data.logging

import android.util.Log
import com.dailydraft.app.domain.review.DegradedEventLogger
import javax.inject.Inject

class AndroidDegradedEventLogger
    @Inject
    constructor() : DegradedEventLogger {
        override fun warn(
            tag: String,
            message: String,
        ) {
            Log.w(tag, message)
        }
    }
