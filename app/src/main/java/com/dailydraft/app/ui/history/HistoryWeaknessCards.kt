package com.dailydraft.app.ui.history

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.DailyTrendPoint
import com.dailydraft.app.domain.model.PriorityWeakness
import com.dailydraft.app.domain.model.SkillPillar
import com.dailydraft.app.domain.model.SkillPillarTrend
import com.dailydraft.app.domain.model.TrendDirection
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.model.WeaknessTrendReport
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private const val CHART_MID_GUIDE = 0.5f
private const val CHART_TARGET_GUIDE = 0.75f
private const val Y_AXIS_BIAS_100 = -1f
private const val Y_AXIS_BIAS_75 = -0.5f
private const val Y_AXIS_BIAS_50 = 0f
private const val Y_AXIS_BIAS_0 = 1f
private const val FULL_PERCENT = 100f
private const val CHART_HEIGHT_DP = 148
private const val BAR_HEIGHT_DP = 6
private const val WARNING_ACCURACY_THRESHOLD = 50
private const val AREA_FILL_ALPHA = 0.18f
private const val TARGET_GUIDE_ALPHA = 0.5f
private const val POINT_RADIUS_DP = 4f
private const val POINT_INNER_RADIUS_DP = 2.2f
private const val LINE_WIDTH_DP = 2.5f
private const val DASH_LENGTH_DP = 5f
private const val DASH_GAP_DP = 4f
private const val MAX_VISIBLE_PILLAR_BAR_PROGRESS = 1f

@Composable
internal fun WeaknessTrendCard(
    report: WeaknessTrendReport,
    selectedWindow: TrendWindow,
    onSelectWindow: (TrendWindow) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        text = "Accuracy Trend",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val summaryLabel =
                        report.averageMcqAccuracyPercent?.let {
                            "Avg $it% across ${report.windowCompletedCount} completed"
                        } ?: "No completed quizzes yet"
                    Text(
                        text = summaryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TrendWindowSelector(
                selectedWindow = selectedWindow,
                onSelectWindow = onSelectWindow,
            )
            DailyAccuracyTrendSection(dailyPoints = report.dailyPoints)
            if (report.pillarTrends.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Skill Pillars",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    report.pillarTrends.forEach { trend ->
                        SkillPillarRow(trend = trend)
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendWindowSelector(
    selectedWindow: TrendWindow,
    onSelectWindow: (TrendWindow) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TrendWindow.entries.forEach { window ->
            FilterChip(
                selected = window == selectedWindow,
                onClick = { onSelectWindow(window) },
                label = {
                    Text(
                        text = window.label,
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
            )
        }
    }
}

@Composable
private fun DailyAccuracyTrendSection(dailyPoints: List<DailyTrendPoint>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (dailyPoints.isEmpty()) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(92.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "Complete at least 2 quizzes to plot your daily MCQ accuracy trend.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                DailyAccuracyChart(dailyPoints = dailyPoints)
                if (dailyPoints.size == 1) {
                    val onlyPoint = dailyPoints.single()
                    Text(
                        text =
                            "${formatShortChartDate(onlyPoint.dateKey)} · ${onlyPoint.mcqAccuracyPercent}% · " +
                                "Complete 1 more quiz to draw a trend line.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = formatShortChartDate(dailyPoints.first().dateKey),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatShortChartDate(dailyPoints.last().dateKey),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyAccuracyChart(dailyPoints: List<DailyTrendPoint>) {
    val lineColor = MaterialTheme.colorScheme.primary
    val guideColor = MaterialTheme.colorScheme.outlineVariant
    val pointHaloColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val description =
        buildString {
            append("Daily MCQ accuracy chart for ")
            append(dailyPoints.size)
            append(if (dailyPoints.size == 1) " quiz" else " quizzes")
            append(" from ")
            append(dailyPoints.first().mcqAccuracyPercent)
            append("% to ")
            append(dailyPoints.last().mcqAccuracyPercent)
            append("%")
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(CHART_HEIGHT_DP.dp)
                .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier =
                Modifier
                    .width(34.dp)
                    .fillMaxHeight(),
        ) {
            Text(
                text = "100%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(BiasAlignment(horizontalBias = 1f, verticalBias = Y_AXIS_BIAS_100)),
            )
            Text(
                text = "75%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(BiasAlignment(horizontalBias = 1f, verticalBias = Y_AXIS_BIAS_75)),
            )
            Text(
                text = "50%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(BiasAlignment(horizontalBias = 1f, verticalBias = Y_AXIS_BIAS_50)),
            )
            Text(
                text = "0%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(BiasAlignment(horizontalBias = 1f, verticalBias = Y_AXIS_BIAS_0)),
            )
        }
        Canvas(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .padding(start = 8.dp, top = 8.dp, bottom = 8.dp, end = 6.dp),
        ) {
            drawChartContent(
                dailyPoints = dailyPoints,
                lineColor = lineColor,
                guideColor = guideColor,
                pointHaloColor = pointHaloColor,
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawChartContent(
    dailyPoints: List<DailyTrendPoint>,
    lineColor: Color,
    guideColor: Color,
    pointHaloColor: Color,
) {
    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(DASH_LENGTH_DP.dp.toPx(), DASH_GAP_DP.dp.toPx()), 0f)
    val y100 = 0f
    val y75 = size.height * (1f - CHART_TARGET_GUIDE)
    val y50 = size.height * (1f - CHART_MID_GUIDE)
    val y0 = size.height

    drawLine(color = guideColor, start = Offset(0f, y100), end = Offset(size.width, y100), strokeWidth = 1.dp.toPx())
    drawLine(
        color = lineColor.copy(alpha = TARGET_GUIDE_ALPHA),
        start = Offset(0f, y75),
        end = Offset(size.width, y75),
        strokeWidth = 1.dp.toPx(),
        pathEffect = dashEffect,
    )
    drawLine(color = guideColor, start = Offset(0f, y50), end = Offset(size.width, y50), strokeWidth = 1.dp.toPx())
    drawLine(color = guideColor, start = Offset(0f, y0), end = Offset(size.width, y0), strokeWidth = 1.dp.toPx())

    val coordinates =
        dailyPoints.mapIndexed { index, point ->
            val x =
                if (dailyPoints.size <= 1) {
                    size.width / 2f
                } else {
                    (index.toFloat() / (dailyPoints.size - 1)) * size.width
                }
            val normalized = point.mcqAccuracyPercent.toFloat().coerceIn(0f, FULL_PERCENT) / FULL_PERCENT
            Offset(x = x, y = size.height * (1f - normalized))
        }

    if (coordinates.size >= 2) {
        val linePath = Path()
        val fillPath = Path()
        linePath.moveTo(coordinates.first().x, coordinates.first().y)
        fillPath.moveTo(coordinates.first().x, size.height)
        fillPath.lineTo(coordinates.first().x, coordinates.first().y)

        for (i in 1 until coordinates.size) {
            val prev = coordinates[i - 1]
            val current = coordinates[i]
            val midX = (prev.x + current.x) / 2f
            linePath.cubicTo(midX, prev.y, midX, current.y, current.x, current.y)
            fillPath.cubicTo(midX, prev.y, midX, current.y, current.x, current.y)
        }
        fillPath.lineTo(coordinates.last().x, size.height)
        fillPath.close()

        drawPath(
            path = fillPath,
            brush =
                Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = AREA_FILL_ALPHA), Color.Transparent),
                ),
        )
        drawPath(
            path = linePath,
            color = lineColor,
            style = Stroke(width = LINE_WIDTH_DP.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    coordinates.forEach { center ->
        drawCircle(color = pointHaloColor, radius = POINT_RADIUS_DP.dp.toPx(), center = center)
        drawCircle(color = lineColor, radius = POINT_INNER_RADIUS_DP.dp.toPx(), center = center)
    }
}

@Composable
private fun SkillPillarRow(trend: SkillPillarTrend) {
    val accuracy = trend.accuracyPercent
    val barColor =
        when {
            accuracy == null -> MaterialTheme.colorScheme.outlineVariant
            accuracy >= WeaknessTrendCalculator.WEAKNESS_ACCURACY_THRESHOLD -> MaterialTheme.colorScheme.primary
            accuracy >= WARNING_ACCURACY_THRESHOLD -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.error
        }
    val sampleText =
        if (trend.pillar == SkillPillar.TRANSLATION) {
            if (trend.sampleCount == 1) "1 eval" else "${trend.sampleCount} evals"
        } else {
            if (trend.sampleCount == 1) "1 Q" else "${trend.sampleCount} Qs"
        }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = trend.pillar.displayLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sampleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = accuracy?.let { "$it%" } ?: "—",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TrendDeltaBadge(
                    direction = trend.direction,
                    deltaPercent = trend.recentDeltaPercent,
                )
            }
        }
        val progress = ((accuracy ?: 0) / FULL_PERCENT).coerceIn(0f, MAX_VISIBLE_PILLAR_BAR_PROGRESS)
        LinearProgressIndicator(
            progress = { progress },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(BAR_HEIGHT_DP.dp)
                    .clip(RoundedCornerShape(BAR_HEIGHT_DP.dp)),
            color = barColor,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

@Composable
private fun TrendDeltaBadge(
    direction: TrendDirection,
    deltaPercent: Int?,
) {
    val label =
        when (direction) {
            TrendDirection.IMPROVING -> "+${deltaPercent ?: 0}%"
            TrendDirection.DECLINING -> "${deltaPercent ?: 0}%"
            TrendDirection.STEADY -> "Steady"
            TrendDirection.INSUFFICIENT_DATA -> "New"
        }
    val containerColor =
        when (direction) {
            TrendDirection.IMPROVING -> MaterialTheme.colorScheme.primaryContainer
            TrendDirection.DECLINING -> MaterialTheme.colorScheme.errorContainer
            TrendDirection.STEADY -> MaterialTheme.colorScheme.secondaryContainer
            TrendDirection.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.surfaceVariant
        }
    val contentColor =
        when (direction) {
            TrendDirection.IMPROVING -> MaterialTheme.colorScheme.onPrimaryContainer
            TrendDirection.DECLINING -> MaterialTheme.colorScheme.error
            TrendDirection.STEADY -> MaterialTheme.colorScheme.onSecondaryContainer
            TrendDirection.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun PriorityWeaknessesCard(
    report: WeaknessTrendReport,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Priority Weaknesses",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (report.priorityWeaknesses.isEmpty()) {
                val isInsufficient = report.hasInsufficientSamplesForPriority
                val containerColor =
                    if (isInsufficient) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    }
                val contentColor =
                    if (isInsufficient) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                val message =
                    if (isInsufficient) {
                        "Complete a couple more quizzes to surface recurring weaknesses."
                    } else {
                        "All tracked skills are at 75% or above — keep it up!"
                    }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = containerColor,
                    contentColor = contentColor,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.priorityWeaknesses.forEach { weakness ->
                        PriorityWeaknessRow(weakness = weakness)
                    }
                }
            }
        }
    }
}

@Composable
private fun PriorityWeaknessRow(weakness: PriorityWeakness) {
    val severe = weakness.accuracyPercent < WARNING_ACCURACY_THRESHOLD
    val badgeContainer =
        if (severe) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val badgeContent =
        if (severe) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = weakness.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = weakness.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Surface(
                        color = badgeContainer,
                        contentColor = badgeContent,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = "${weakness.accuracyPercent}%",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        text = "${weakness.missedCount}/${weakness.totalCount} missed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                text = weakness.reinforcementTipZh,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatShortChartDate(dateKey: String): String =
    try {
        val date = LocalDate.parse(dateKey)
        date.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    } catch (_: DateTimeParseException) {
        dateKey
    }
