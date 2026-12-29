package com.dailydraft.app.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.progress.BandTrendPoint
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor

private const val MIN_BAND = 1.0
private const val MAX_BAND = 9.0
private const val MIN_AXIS_SPAN = 2.0

internal fun computeBandAxisRange(points: List<BandTrendPoint>): Pair<Double, Double> {
    if (points.isEmpty()) return MIN_BAND to MAX_BAND
    val rawMin = points.minOf { minOf(it.grammarBand, it.lexicalBand) }.coerceIn(MIN_BAND, MAX_BAND)
    val rawMax = points.maxOf { maxOf(it.grammarBand, it.lexicalBand) }.coerceIn(MIN_BAND, MAX_BAND)

    var axisMin = (floor((rawMin - 0.5) * 2.0) / 2.0).coerceIn(MIN_BAND, MAX_BAND)
    var axisMax = (ceil((rawMax + 0.5) * 2.0) / 2.0).coerceIn(MIN_BAND, MAX_BAND)

    if (axisMax - axisMin < MIN_AXIS_SPAN) {
        val center = (axisMin + axisMax) / 2.0
        axisMin = (floor((center - MIN_AXIS_SPAN / 2.0) * 2.0) / 2.0).coerceAtLeast(MIN_BAND)
        axisMax = (axisMin + MIN_AXIS_SPAN).coerceAtMost(MAX_BAND)
        if (axisMax - axisMin < MIN_AXIS_SPAN) {
            axisMin = (axisMax - MIN_AXIS_SPAN).coerceAtLeast(MIN_BAND)
        }
    }
    return axisMin to axisMax
}

@Composable
fun BandTrendChart(
    points: List<BandTrendPoint>,
    zoneId: ZoneId,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) {
        BandTrendEmptyState(modifier = modifier)
        return
    }

    val grammarColor = MaterialTheme.colorScheme.primary
    val lexicalColor = MaterialTheme.colorScheme.secondary
    val colors =
        BandChartColors(
            grammar = grammarColor,
            lexical = lexicalColor,
            grid = MaterialTheme.colorScheme.outlineVariant,
            dotOutline = MaterialTheme.colorScheme.surfaceContainerLow,
        )

    val (axisMin, axisMax) = remember(points) { computeBandAxisRange(points) }
    val axisMid = (axisMin + axisMax) / 2.0
    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()) }

    val summaryDescription =
        remember(points) {
            val latest = points.last()
            "Band score trend across ${points.size} reviewed ${if (points.size == 1) "entry" else "entries"}. " +
                "Latest grammar ${formatBand(latest.grammarBand)}, lexical ${formatBand(latest.lexicalBand)}."
        }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendItem(label = "Grammar", color = grammarColor)
            LegendItem(label = "Lexical", color = lexicalColor)
        }

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(168.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BandTrendYAxis(axisMax = axisMax, axisMid = axisMid, axisMin = axisMin)
            Spacer(modifier = Modifier.width(8.dp))
            BandTrendCanvas(
                points = points,
                axisMin = axisMin,
                axisMid = axisMid,
                axisMax = axisMax,
                summaryDescription = summaryDescription,
                colors = colors,
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxHeight(),
            )
        }

        BandTrendDateLabels(
            points = points,
            zoneId = zoneId,
            dateFormatter = dateFormatter,
        )
    }
}

private data class BandChartColors(
    val grammar: Color,
    val lexical: Color,
    val grid: Color,
    val dotOutline: Color,
)

@Composable
private fun BandTrendEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp, horizontal = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Insights,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
        Text(
            text = "Complete a review to plot your band score trend.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun BandTrendYAxis(
    axisMax: Double,
    axisMid: Double,
    axisMin: Double,
) {
    Column(
        modifier =
            Modifier
                .width(34.dp)
                .fillMaxHeight()
                .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            text = formatBand(axisMax),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatBand(axisMid),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = formatBand(axisMin),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun BandTrendCanvas(
    points: List<BandTrendPoint>,
    axisMin: Double,
    axisMid: Double,
    axisMax: Double,
    summaryDescription: String,
    colors: BandChartColors,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier.semantics { contentDescription = summaryDescription },
    ) {
        val verticalPadding = 12.dp.toPx()
        val horizontalPadding = 10.dp.toPx()
        val chartHeight = (size.height - verticalPadding * 2f).coerceAtLeast(1f)
        val chartWidth = (size.width - horizontalPadding * 2f).coerceAtLeast(1f)
        val span = (axisMax - axisMin).coerceAtLeast(0.5)

        fun yFor(band: Double): Float {
            val clamped = band.coerceIn(axisMin, axisMax)
            val fraction = ((clamped - axisMin) / span).toFloat()
            return verticalPadding + chartHeight * (1f - fraction)
        }

        fun xFor(index: Int): Float =
            if (points.size == 1) {
                horizontalPadding + chartWidth / 2f
            } else {
                horizontalPadding + chartWidth * (index.toFloat() / (points.size - 1).toFloat())
            }

        listOf(axisMax, axisMid, axisMin).forEach { tick ->
            val y = yFor(tick)
            drawLine(
                color = colors.grid,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
            )
        }

        if (points.size == 1) {
            val centerX = xFor(0)
            drawLine(
                color = colors.grid.copy(alpha = 0.6f),
                start = Offset(centerX, verticalPadding),
                end = Offset(centerX, size.height - verticalPadding),
                strokeWidth = 1.dp.toPx(),
            )
        } else {
            val lineStroke =
                Stroke(
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                )
            drawPath(
                path = buildBandPath(points, ::xFor) { yFor(it.lexicalBand) },
                color = colors.lexical,
                style = lineStroke,
            )
            drawPath(
                path = buildBandPath(points, ::xFor) { yFor(it.grammarBand) },
                color = colors.grammar,
                style = lineStroke,
            )
        }

        // Draw dots with Lexical slightly larger so overlapping scores stay distinguishable.
        val lexicalRadius = 5.5.dp.toPx()
        val grammarRadius = 4.dp.toPx()
        val outlineStroke = 1.5.dp.toPx()
        points.forEachIndexed { index, point ->
            val x = xFor(index)
            val lexicalY = yFor(point.lexicalBand)
            val grammarY = yFor(point.grammarBand)

            drawCircle(color = colors.dotOutline, radius = lexicalRadius + outlineStroke, center = Offset(x, lexicalY))
            drawCircle(color = colors.lexical, radius = lexicalRadius, center = Offset(x, lexicalY))
            drawCircle(color = colors.dotOutline, radius = grammarRadius + outlineStroke, center = Offset(x, grammarY))
            drawCircle(color = colors.grammar, radius = grammarRadius, center = Offset(x, grammarY))
        }
    }
}

private fun buildBandPath(
    points: List<BandTrendPoint>,
    xFor: (Int) -> Float,
    yForPoint: (BandTrendPoint) -> Float,
): Path =
    Path().apply {
        points.forEachIndexed { index, point ->
            val x = xFor(index)
            val y = yForPoint(point)
            if (index == 0) moveTo(x, y) else lineTo(x, y)
        }
    }

@Composable
private fun BandTrendDateLabels(
    points: List<BandTrendPoint>,
    zoneId: ZoneId,
    dateFormatter: DateTimeFormatter,
) {
    if (points.size == 1) {
        Text(
            text = formatDate(points.first().entryDateMillis, zoneId, dateFormatter),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp),
        )
    } else {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 42.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDate(points.first().entryDateMillis, zoneId, dateFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatDate(points.last().entryDateMillis, zoneId, dateFormatter),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LegendItem(
    label: String,
    color: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(10.dp)
                    .background(color = color, shape = CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun formatDate(
    epochMillis: Long,
    zoneId: ZoneId,
    formatter: DateTimeFormatter,
): String = Instant.ofEpochMilli(epochMillis).atZone(zoneId).format(formatter)

internal fun formatBand(band: Double?): String = if (band == null) "—" else String.format(Locale.US, "%.1f", band)
