package com.dailydraft.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.AdaptiveBand
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.CategoryDifficultySnapshot
import com.dailydraft.app.domain.model.DifficultyDelta
import com.dailydraft.app.domain.quiz.AdaptiveDifficultyCalculator
import com.dailydraft.app.ui.today.displayLabel
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdaptiveDifficultyStrip(
    snapshot: CategoryDifficultySnapshot,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        snapshot.orderedDifficulties().forEach { difficulty ->
            CompactDifficultyChip(difficulty = difficulty)
        }
        TranslationDifficultyChip(band = snapshot.translationBand)
    }
}

@Composable
internal fun AdaptiveDifficultyCard(
    snapshot: CategoryDifficultySnapshot,
    modifier: Modifier = Modifier,
    title: String = "Adaptive Difficulty",
    subtitle: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    footerContent: (@Composable () -> Unit)? = null,
) {
    val difficulties = snapshot.orderedDifficulties()
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TranslationDifficultyChip(band = snapshot.translationBand)
            }
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            difficulties.chunked(2).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { item ->
                        DifficultyTile(
                            difficulty = item,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            footerContent?.invoke()
        }
    }
}

@Composable
private fun DifficultyTile(
    difficulty: CategoryDifficulty,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = difficulty.category.displayLabel(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                DeltaPill(delta = difficulty.lastDelta)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = formatCompactBand(difficulty.currentBand),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val detail = formatDifficultyDetail(difficulty)
                if (detail != null) {
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CompactDifficultyChip(
    difficulty: CategoryDifficulty,
    modifier: Modifier = Modifier,
) {
    val (container, content) = deltaColors(difficulty.lastDelta)
    val arrow = deltaArrow(difficulty.lastDelta)
    val suffix = if (arrow.isEmpty()) "" else " $arrow"
    Surface(
        modifier = modifier,
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = "${difficulty.category.displayLabel()} ${formatBandNumber(difficulty.currentBand)}$suffix",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun TranslationDifficultyChip(
    band: AdaptiveBand,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = "Translation ${formatBandNumber(band)}",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DeltaPill(delta: DifficultyDelta) {
    val (container, content) = deltaColors(delta)
    val label =
        when (delta) {
            DifficultyDelta.STEPPED_UP -> "↑ +0.5"
            DifficultyDelta.STEPPED_DOWN -> "↓ -0.5"
            DifficultyDelta.HELD -> "Hold"
        }
    Surface(
        color = container,
        contentColor = content,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun deltaColors(delta: DifficultyDelta): Pair<Color, Color> =
    when (delta) {
        DifficultyDelta.STEPPED_UP -> {
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        }

        DifficultyDelta.STEPPED_DOWN -> {
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        }

        DifficultyDelta.HELD -> {
            MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

private fun deltaArrow(delta: DifficultyDelta): String =
    when (delta) {
        DifficultyDelta.STEPPED_UP -> "↑"
        DifficultyDelta.STEPPED_DOWN -> "↓"
        DifficultyDelta.HELD -> ""
    }

private fun formatBandNumber(band: AdaptiveBand): String = String.format(Locale.US, "%.1f", band.numericValue)

private fun formatCompactBand(band: AdaptiveBand): String = "B${formatBandNumber(band)}"

private fun formatDifficultyDetail(difficulty: CategoryDifficulty): String? =
    when {
        difficulty.consecutiveHighScoreCount > 0 -> {
            "${difficulty.consecutiveHighScoreCount}/${AdaptiveDifficultyCalculator.REQUIRED_HIGH_SCORE_STREAK} to ↑"
        }

        difficulty.lastScorePercent != null -> {
            "Last ${difficulty.lastScorePercent}%"
        }

        else -> {
            null
        }
    }
