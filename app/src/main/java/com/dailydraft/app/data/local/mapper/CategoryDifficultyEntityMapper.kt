package com.dailydraft.app.data.local.mapper

import com.dailydraft.app.data.local.entity.CategoryDifficultyEntity
import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.model.QuestionCategory

object CategoryDifficultyEntityMapper {
    fun CategoryDifficultyEntity.toDomain(): CategoryDifficulty =
        CategoryDifficulty(
            category = QuestionCategory.valueOf(category),
            currentBand =
                AdaptiveBand.fromTenthsOrNull(currentBandTenths)
                    ?: error("Invalid adaptive band tenths: $currentBandTenths"),
            consecutiveHighScoreCount = consecutiveHighScoreCount,
            lastScorePercent = lastScorePercent,
            lastDelta = DifficultyDelta.valueOf(lastDelta),
            updatedAt = updatedAt,
        )

    fun CategoryDifficulty.toEntity(): CategoryDifficultyEntity =
        CategoryDifficultyEntity(
            category = category.name,
            currentBandTenths = currentBand.tenths,
            consecutiveHighScoreCount = consecutiveHighScoreCount,
            lastScorePercent = lastScorePercent,
            lastDelta = lastDelta.name,
            updatedAt = updatedAt,
        )
}
