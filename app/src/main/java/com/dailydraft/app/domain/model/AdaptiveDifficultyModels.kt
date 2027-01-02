package com.dailydraft.app.domain.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.roundToInt

@Serializable
enum class AdaptiveBand(
    val tenths: Int,
    val numericValue: Double,
    val label: String,
) {
    BAND_5_0(tenths = 50, numericValue = 5.0, label = "Band 5.0"),
    BAND_5_5(tenths = 55, numericValue = 5.5, label = "Band 5.5"),
    BAND_6_0(tenths = 60, numericValue = 6.0, label = "Band 6.0"),
    BAND_6_5(tenths = 65, numericValue = 6.5, label = "Band 6.5"),
    BAND_7_0(tenths = 70, numericValue = 7.0, label = "Band 7.0"),
    BAND_7_5(tenths = 75, numericValue = 7.5, label = "Band 7.5"),
    BAND_8_0(tenths = 80, numericValue = 8.0, label = "Band 8.0"),
    ;

    fun stepDown(): AdaptiveBand = fromTenthsOrNull(tenths - STEP_TENTHS) ?: BAND_5_0

    fun stepUp(ceiling: AdaptiveBand): AdaptiveBand {
        val next = fromTenthsOrNull(tenths + STEP_TENTHS) ?: BAND_8_0
        return next.clampTo(ceiling)
    }

    fun clampTo(ceiling: AdaptiveBand): AdaptiveBand =
        when {
            tenths < BAND_5_0.tenths -> BAND_5_0
            tenths > ceiling.tenths -> ceiling
            else -> this
        }

    companion object {
        const val STEP_TENTHS = 5
        private const val TENTHS_MULTIPLIER = 10.0
        private const val EXACT_TOLERANCE = 1e-6

        fun fromTargetBand(targetBand: TargetBand): AdaptiveBand =
            when (targetBand) {
                TargetBand.BAND_6_5 -> BAND_6_5
                TargetBand.BAND_7_5 -> BAND_7_5
                TargetBand.BAND_8_0 -> BAND_8_0
            }

        fun fromTenthsOrNull(tenths: Int): AdaptiveBand? = entries.firstOrNull { it.tenths == tenths }

        fun fromNumericOrNull(value: Double): AdaptiveBand? =
            if (!value.isFinite()) {
                null
            } else {
                entries.firstOrNull { abs(it.numericValue - value) < EXACT_TOLERANCE }
            }

        fun nearestHalfBand(
            value: Double,
            ceiling: AdaptiveBand = BAND_8_0,
        ): AdaptiveBand {
            if (!value.isFinite()) return ceiling
            val tenths = ((value * TENTHS_MULTIPLIER) / STEP_TENTHS).roundToInt() * STEP_TENTHS
            val clamped = tenths.coerceIn(BAND_5_0.tenths, ceiling.tenths)
            return fromTenthsOrNull(clamped) ?: ceiling
        }
    }
}

@Serializable
enum class DifficultyDelta {
    STEPPED_DOWN,
    HELD,
    STEPPED_UP,
}

@Serializable
data class CategoryDifficulty(
    val category: QuestionCategory,
    val currentBand: AdaptiveBand,
    val consecutiveHighScoreCount: Int = 0,
    val lastScorePercent: Int? = null,
    val lastDelta: DifficultyDelta = DifficultyDelta.HELD,
    val updatedAt: Long = 0L,
)

data class CategoryDifficultySnapshot(
    val categories: Map<QuestionCategory, CategoryDifficulty>,
    val targetBand: TargetBand,
    val translationBand: AdaptiveBand,
) {
    fun bandFor(category: QuestionCategory): AdaptiveBand =
        categories[category]?.currentBand ?: AdaptiveBand.fromTargetBand(targetBand)

    fun orderedDifficulties(): List<CategoryDifficulty> =
        QuestionCategory.entries.map { category ->
            categories[category] ?: CategoryDifficulty(
                category = category,
                currentBand = AdaptiveBand.fromTargetBand(targetBand),
            )
        }

    fun categoryBandValues(): Map<QuestionCategory, Double> =
        QuestionCategory.entries.associateWith { bandFor(it).numericValue }
}
