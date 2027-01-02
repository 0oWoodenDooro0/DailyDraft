package com.dailydraft.app.ui.vocab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.MasteryState
import com.dailydraft.app.domain.model.VocabularyEntry

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VocabEntryCard(
    entry: VocabularyEntry,
    todayDateKey: String,
    onEdit: (VocabularyEntry) -> Unit,
    onDelete: (VocabularyEntry) -> Unit,
    onOpenQuizDetail: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDue = entry.isDue(todayDateKey)
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EntryHeaderRow(entry = entry, onEdit = onEdit, onDelete = onDelete)
            if (entry.meaningZh.isNotBlank()) {
                Text(
                    text = entry.meaningZh,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (entry.collocationOrExample.isNotBlank()) {
                Text(
                    text = entry.collocationOrExample,
                    style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MasteryBadge(masteryState = entry.masteryState)
                if (entry.lookupStatus == LookupStatus.PENDING) {
                    PendingLookupBadge()
                }
                DueStatusBadge(isDue = isDue, nextReviewDate = entry.nextReviewDate)
                CountBadge(label = "Marks ${entry.unfamiliarMarkCount}")
                if (entry.contextEncounterCount > 0) {
                    CountBadge(label = "Quiz ${entry.contextCorrectCount}/${entry.contextEncounterCount}")
                }
            }
            EntrySourceRow(entry = entry, onOpenQuizDetail = onOpenQuizDetail)
        }
    }
}

@Composable
private fun EntryHeaderRow(
    entry: VocabularyEntry,
    onEdit: (VocabularyEntry) -> Unit,
    onDelete: (VocabularyEntry) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = entry.displayWord,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.partOfSpeech.isNotBlank()) {
                Text(
                    text = entry.partOfSpeech,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            IconButton(onClick = { onEdit(entry) }, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Edit,
                    contentDescription = "Edit ${entry.displayWord}",
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = { onDelete(entry) }, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = "Delete ${entry.displayWord}",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun EntrySourceRow(
    entry: VocabularyEntry,
    onOpenQuizDetail: (String) -> Unit,
) {
    val hasSource = entry.sourceDateKey != null || !entry.sourceContextSentence.isNullOrBlank()
    if (!hasSource) return
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            entry.sourceDateKey?.let { dateKey ->
                val questionSuffix = entry.sourceQuestionIndex?.let { " · Q${it + 1}" }.orEmpty()
                Text(
                    text = "Source Quiz: $dateKey$questionSuffix",
                    style =
                        MaterialTheme.typography.labelSmall.copy(
                            textDecoration = TextDecoration.Underline,
                        ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable { onOpenQuizDetail(dateKey) },
                )
            }
            entry.sourceContextSentence?.takeIf { it.isNotBlank() }?.let { sentence ->
                Text(
                    text = sentence,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun MasteryBadge(masteryState: MasteryState) {
    val (label, container, content) =
        when (masteryState) {
            MasteryState.UNFAMILIAR -> {
                Triple(
                    "Unfamiliar",
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.error,
                )
            }

            MasteryState.LEARNING -> {
                Triple(
                    "Learning",
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            MasteryState.MASTERED -> {
                Triple(
                    "Mastered",
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
internal fun PendingLookupBadge() {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = "待補釋義",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun DueStatusBadge(
    isDue: Boolean,
    nextReviewDate: String,
) {
    val (container, content, text) =
        if (isDue) {
            Triple(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.onPrimaryContainer,
                "Due now",
            )
        } else {
            Triple(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
                "Next $nextReviewDate",
            )
        }
    Surface(color = container, contentColor = content, shape = MaterialTheme.shapes.small) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun CountBadge(label: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}
