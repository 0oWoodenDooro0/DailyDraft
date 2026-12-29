package com.dailydraft.app.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.ReviewDepth

@Composable
internal fun EmptyReviewCard() {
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
                    .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Ready for IELTS Feedback",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Choose Standard for fast daily feedback or Deeper for thorough analysis.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun RunReviewCard(
    selectedDepth: ReviewDepth,
    hasExistingReview: Boolean,
    isSubmitting: Boolean,
    canSubmit: Boolean,
    onSelectDepth: (ReviewDepth) -> Unit,
    onRequestReview: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (hasExistingReview) "Run another review" else "Request review",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = selectedDepth == ReviewDepth.STANDARD,
                    onClick = { onSelectDepth(ReviewDepth.STANDARD) },
                    label = { Text(text = "Standard (fast)") },
                )
                FilterChip(
                    selected = selectedDepth == ReviewDepth.DEEPER,
                    onClick = { onSelectDepth(ReviewDepth.DEEPER) },
                    label = { Text(text = "Deeper (detailed)") },
                )
            }
            Button(
                onClick = onRequestReview,
                enabled = canSubmit && !isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text =
                        if (hasExistingReview) {
                            "Re-review with ${selectedDepth.label()}"
                        } else {
                            "Start ${selectedDepth.label()} Review"
                        },
                )
            }
        }
    }
}
