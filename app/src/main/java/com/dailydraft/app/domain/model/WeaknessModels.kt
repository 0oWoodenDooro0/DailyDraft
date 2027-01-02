package com.dailydraft.app.domain.model

enum class TrendWindow(
    val label: String,
    val maxQuizzes: Int?,
) {
    RECENT_7(label = "7", maxQuizzes = 7),
    RECENT_30(label = "30", maxQuizzes = 30),
    ALL(label = "All", maxQuizzes = null),
}

enum class TrendDirection {
    IMPROVING,
    DECLINING,
    STEADY,
    INSUFFICIENT_DATA,
}

data class CategoryDailyBreakdown(
    val category: QuestionCategory,
    val totalCount: Int,
    val correctCount: Int,
    val accuracyPercent: Int?,
) {
    val missedCount: Int
        get() = (totalCount - correctCount).coerceAtLeast(0)
}

data class DailyWeaknessItem(
    val pillar: SkillPillar,
    val focusArea: FocusArea?,
    val label: String,
    val missedCount: Int,
    val totalCount: Int,
    val reinforcementTipZh: String,
)

data class DailyResultSummary(
    val dateKey: String,
    val isCompleted: Boolean,
    val correctMcqCount: Int,
    val totalMcqCount: Int,
    val mcqAccuracyPercent: Int?,
    val categoryBreakdowns: List<CategoryDailyBreakdown>,
    val translationVerdict: TranslationVerdict?,
    val selfChecked: Boolean,
    val weaknesses: List<DailyWeaknessItem>,
    val deltaVsPreviousPercent: Int?,
    val deltaVsRecentAveragePercent: Int?,
    val firstMissedQuestionIndex: Int?,
) {
    val hasWeaknesses: Boolean
        get() = weaknesses.isNotEmpty()

    val isPerfectScore: Boolean
        get() =
            isCompleted &&
                totalMcqCount > 0 &&
                correctMcqCount == totalMcqCount &&
                (translationVerdict == TranslationVerdict.PASS || (translationVerdict == null && selfChecked))
}

data class DailyTrendPoint(
    val dateKey: String,
    val mcqAccuracyPercent: Int,
    val correctMcqCount: Int,
    val totalMcqCount: Int,
    val translationVerdict: TranslationVerdict?,
    val selfChecked: Boolean,
    val primaryWeaknessLabel: String?,
    val weaknessCount: Int,
)

data class SkillPillarTrend(
    val pillar: SkillPillar,
    val sampleCount: Int,
    val successCount: Int,
    val accuracyPercent: Int?,
    val recentDeltaPercent: Int?,
    val direction: TrendDirection,
) {
    val missedCount: Int
        get() = (sampleCount - successCount).coerceAtLeast(0)
}

data class PriorityWeakness(
    val pillar: SkillPillar,
    val focusArea: FocusArea?,
    val title: String,
    val subtitle: String,
    val accuracyPercent: Int,
    val missedCount: Int,
    val totalCount: Int,
    val reinforcementTipZh: String,
)

data class WeaknessTrendReport(
    val window: TrendWindow,
    val totalCompletedCount: Int,
    val windowCompletedCount: Int,
    val averageMcqAccuracyPercent: Int?,
    val dailyPoints: List<DailyTrendPoint>,
    val pillarTrends: List<SkillPillarTrend>,
    val priorityWeaknesses: List<PriorityWeakness>,
    val hasInsufficientSamplesForPriority: Boolean,
)
