package com.dailydraft.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.CategoryDailyBreakdown
import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.DailyResultSummary
import com.dailydraft.app.domain.model.DailyWeaknessItem
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import com.dailydraft.app.ui.components.AdaptiveDifficultyStrip

@Composable
internal fun DailyResultSummarySection(
    summary: DailyResultSummary,
    modifier: Modifier = Modifier,
    categoryDifficultySnapshot: CategoryDifficultySnapshot? = null,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (summary.deltaVsPreviousPercent != null || summary.deltaVsRecentAveragePercent != null) {
            ComparisonDeltasRow(
                deltaVsPreviousPercent = summary.deltaVsPreviousPercent,
                deltaVsRecentAveragePercent = summary.deltaVsRecentAveragePercent,
            )
        }
        if (summary.categoryBreakdowns.isNotEmpty()) {
            CategoryBreakdownSection(breakdowns = summary.categoryBreakdowns)
        }
        categoryDifficultySnapshot?.let { snapshot ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Adaptive levels",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AdaptiveDifficultyStrip(snapshot = snapshot)
            }
        }
        when {
            summary.isPerfectScore -> PerfectScoreBanner()
            summary.hasWeaknesses -> DailyWeaknessesSection(weaknesses = summary.weaknesses)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComparisonDeltasRow(
    deltaVsPreviousPercent: Int?,
    deltaVsRecentAveragePercent: Int?,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        deltaVsPreviousPercent?.let { delta ->
            DeltaBadge(deltaPercent = delta, labelSuffix = "vs prev")
        }
        deltaVsRecentAveragePercent?.let { delta ->
            DeltaBadge(deltaPercent = delta, labelSuffix = "vs 7-day avg")
        }
    }
}

@Composable
private fun DeltaBadge(
    deltaPercent: Int,
    labelSuffix: String,
) {
    val containerColor =
        when {
            deltaPercent > 0 -> MaterialTheme.colorScheme.primaryContainer
            deltaPercent < 0 -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        when {
            deltaPercent > 0 -> MaterialTheme.colorScheme.onPrimaryContainer
            deltaPercent < 0 -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = "${formatSignedPercentagePoints(deltaPercent)} $labelSuffix",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryBreakdownSection(breakdowns: List<CategoryDailyBreakdown>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "By category",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            breakdowns.forEach { breakdown ->
                CategoryAccuracyChip(breakdown = breakdown)
            }
        }
    }
}

@Composable
private fun CategoryAccuracyChip(breakdown: CategoryDailyBreakdown) {
    val accuracy = breakdown.accuracyPercent
    val containerColor =
        when {
            accuracy == null -> MaterialTheme.colorScheme.surfaceContainerHigh
            breakdown.missedCount == 0 -> MaterialTheme.colorScheme.primaryContainer
            accuracy < WeaknessTrendCalculator.WEAKNESS_ACCURACY_THRESHOLD -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.secondaryContainer
        }
    val contentColor =
        when {
            accuracy == null -> MaterialTheme.colorScheme.onSurfaceVariant
            breakdown.missedCount == 0 -> MaterialTheme.colorScheme.onPrimaryContainer
            accuracy < WeaknessTrendCalculator.WEAKNESS_ACCURACY_THRESHOLD -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSecondaryContainer
        }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = "${breakdown.category.displayLabel()} ${breakdown.correctCount}/${breakdown.totalCount}",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun PerfectScoreBanner() {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.CheckCircle,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "All clear",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "No mistakes found. Keep up the consistent academic practice.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun DailyWeaknessesSection(weaknesses: List<DailyWeaknessItem>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "Focus areas to review",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        weaknesses.forEach { item ->
            DailyWeaknessRow(item = item)
        }
    }
}

@Composable
private fun DailyWeaknessRow(item: DailyWeaknessItem) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (item.focusArea != null) {
                        Text(
                            text = item.pillar.displayLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.error,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = formatMissedCount(item),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                text = item.reinforcementTipZh,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatSignedPercentagePoints(delta: Int): String =
    when {
        delta > 0 -> "+$delta pp"
        else -> "$delta pp"
    }

private fun formatMissedCount(item: DailyWeaknessItem): String =
    if (item.totalCount > 1) {
        "${item.missedCount}/${item.totalCount} missed"
    } else {
        "${item.missedCount} missed"
    }
