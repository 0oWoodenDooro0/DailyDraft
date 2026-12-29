package com.dailydraft.app.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.review.AnchorResolution
import com.dailydraft.app.domain.review.ResolvedGrammarCorrection

@Composable
internal fun HighlightedSnapshotCard(
    snapshot: String,
    resolvedCorrections: List<ResolvedGrammarCorrection>,
    selectedCorrectionIndex: Int?,
    onSelectCorrection: (Int?) -> Unit,
) {
    val highlightColors =
        HighlightColors(
            highlightBg = MaterialTheme.colorScheme.secondaryContainer,
            highlightText = MaterialTheme.colorScheme.onSecondaryContainer,
            selectedBg = MaterialTheme.colorScheme.primaryContainer,
            selectedText = MaterialTheme.colorScheme.onPrimaryContainer,
        )

    val annotatedText =
        remember(
            snapshot,
            resolvedCorrections,
            selectedCorrectionIndex,
            highlightColors,
            onSelectCorrection,
        ) {
            buildHighlightedSnapshot(
                snapshot = snapshot,
                resolvedCorrections = resolvedCorrections,
                selectedCorrectionIndex = selectedCorrectionIndex,
                colors = highlightColors,
                onSelectCorrection = onSelectCorrection,
            )
        }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Reviewed Snapshot",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = annotatedText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

internal data class HighlightColors(
    val highlightBg: Color,
    val highlightText: Color,
    val selectedBg: Color,
    val selectedText: Color,
)

internal fun buildHighlightedSnapshot(
    snapshot: String,
    resolvedCorrections: List<ResolvedGrammarCorrection>,
    selectedCorrectionIndex: Int?,
    colors: HighlightColors,
    onSelectCorrection: (Int?) -> Unit,
): AnnotatedString =
    buildAnnotatedString {
        val anchored =
            resolvedCorrections
                .mapNotNull { item ->
                    val range = item.resolution as? AnchorResolution.Anchored ?: return@mapNotNull null
                    item.index to range
                }.sortedBy { it.second.startInclusive }

        var cursor = 0
        for ((correctionIndex, range) in anchored) {
            if (range.startInclusive < cursor ||
                range.endExclusive > snapshot.length ||
                range.startInclusive >= range.endExclusive
            ) {
                continue
            }
            append(snapshot.substring(cursor, range.startInclusive))
            val isSelected = correctionIndex == selectedCorrectionIndex
            val style =
                SpanStyle(
                    background = if (isSelected) colors.selectedBg else colors.highlightBg,
                    color = if (isSelected) colors.selectedText else colors.highlightText,
                    textDecoration = TextDecoration.Underline,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                )
            val link =
                LinkAnnotation.Clickable(
                    tag = "correction_$correctionIndex",
                    styles = TextLinkStyles(style = style),
                    linkInteractionListener = { onSelectCorrection(correctionIndex) },
                )
            pushLink(link)
            append(snapshot.substring(range.startInclusive, range.endExclusive))
            pop()
            cursor = range.endExclusive
        }
        if (cursor < snapshot.length) {
            append(snapshot.substring(cursor))
        }
    }

@Composable
internal fun GrammarCorrectionCard(
    resolved: ResolvedGrammarCorrection,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val correction = resolved.correction
    val isListOnly = resolved.resolution is AnchorResolution.ListOnlyFallback
    val border =
        if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        }
    val containerColor =
        if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        }

    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = border,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CorrectionCategoryBadges(
                category = correction.category,
                isListOnly = isListOnly,
            )
            CorrectionDiffText(
                originalExcerpt = correction.originalExcerpt,
                correctedText = correction.correctedText,
            )
            Text(
                text = correction.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CorrectionCategoryBadges(
    category: String,
    isListOnly: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Text(
                text = category.replaceFirstChar { it.uppercaseChar() },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
        if (isListOnly) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = "List only",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun CorrectionDiffText(
    originalExcerpt: String,
    correctedText: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = originalExcerpt.ifBlank { "(missing excerpt)" },
            style =
                MaterialTheme.typography.bodyMedium.copy(
                    textDecoration =
                        if (originalExcerpt.isNotBlank()) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        },
                ),
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = "→ $correctedText",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
