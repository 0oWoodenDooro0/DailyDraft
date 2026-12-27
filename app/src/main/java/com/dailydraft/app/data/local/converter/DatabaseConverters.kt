package com.dailydraft.app.data.local.converter

import androidx.room.TypeConverter
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus

class DatabaseConverters {
    @TypeConverter
    fun fromReviewStatus(value: ReviewStatus): String = value.name

    @TypeConverter
    fun toReviewStatus(value: String): ReviewStatus = ReviewStatus.valueOf(value)

    @TypeConverter
    fun fromReviewDepth(value: ReviewDepth?): String? = value?.name

    @TypeConverter
    fun toReviewDepth(value: String?): ReviewDepth? = value?.let(ReviewDepth::valueOf)

    @TypeConverter
    fun fromMasteryStage(value: MasteryStage): String = value.name

    @TypeConverter
    fun toMasteryStage(value: String): MasteryStage = MasteryStage.valueOf(value)
}
