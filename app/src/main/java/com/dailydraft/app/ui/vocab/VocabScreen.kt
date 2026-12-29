package com.dailydraft.app.ui.vocab

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.VocabularyItem

@Composable
fun VocabRoute(
    onOpenSourceEntry: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VocabViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    VocabScreen(
        uiState = uiState,
        onSelectFilter = viewModel::selectFilter,
        onUpdateStage = viewModel::updateStage,
        onDeleteItem = viewModel::deleteItem,
        onOpenSourceEntry = onOpenSourceEntry,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VocabScreen(
    uiState: VocabUiState,
    onSelectFilter: (VocabFilter) -> Unit,
    onUpdateStage: (Long, MasteryStage) -> Unit,
    onDeleteItem: (Long) -> Unit,
    onOpenSourceEntry: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingDelete by remember { mutableStateOf<VocabularyItem?>(null) }

    pendingDelete?.let { item ->
        DeleteVocabularyDialog(
            item = item,
            onConfirm = {
                onDeleteItem(item.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Vocabulary Bank",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        ) {
            VocabFilterRow(
                uiState = uiState,
                onSelectFilter = onSelectFilter,
            )
            VocabContent(
                uiState = uiState,
                onUpdateStage = onUpdateStage,
                onDeleteClick = { pendingDelete = it },
                onOpenSourceEntry = onOpenSourceEntry,
            )
        }
    }
}

@Composable
private fun DeleteVocabularyDialog(
    item: VocabularyItem,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Remove vocabulary item?") },
        text = {
            Text(
                text = "Remove \"${item.expression}\" and its practice history from your Vocabulary Bank?",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = "Remove",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel")
            }
        },
    )
}

@Composable
private fun VocabFilterRow(
    uiState: VocabUiState,
    onSelectFilter: (VocabFilter) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VocabFilter.entries.forEach { filter ->
            val count = uiState.countFor(filter)
            FilterChip(
                selected = uiState.selectedFilter == filter,
                onClick = { onSelectFilter(filter) },
                label = {
                    Text(text = "${filter.label} ($count)")
                },
            )
        }
    }
}

@Composable
private fun VocabContent(
    uiState: VocabUiState,
    onUpdateStage: (Long, MasteryStage) -> Unit,
    onDeleteClick: (VocabularyItem) -> Unit,
    onOpenSourceEntry: (Long) -> Unit,
) {
    when {
        uiState.isLoading -> {
            Unit
        }

        uiState.allItems.isEmpty() -> {
            EmptyVocabState(
                title = "Your Vocabulary Bank is empty",
                message =
                    "Save Vocabulary Upgrade suggestions from your AI reviews to track reuse " +
                        "across future diary entries.",
            )
        }

        uiState.filteredItems.isEmpty() -> {
            EmptyVocabState(
                title = "No ${uiState.selectedFilter.label.lowercase()} expressions",
                message = "Switch filters above to view saved expressions in other mastery stages.",
            )
        }

        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = uiState.filteredItems,
                    key = { it.id },
                ) { item ->
                    VocabularyItemCard(
                        item = item,
                        onUpdateStage = { stage -> onUpdateStage(item.id, stage) },
                        onDeleteClick = { onDeleteClick(item) },
                        onOpenSourceEntry = { entryId -> onOpenSourceEntry(entryId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun VocabularyItemCard(
    item: VocabularyItem,
    onUpdateStage: (MasteryStage) -> Unit,
    onDeleteClick: () -> Unit,
    onOpenSourceEntry: (Long) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VocabularyItemHeader(
                item = item,
                onDeleteClick = onDeleteClick,
            )

            if (item.explanation.isNotBlank()) {
                Text(
                    text = item.explanation,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (item.exampleSentence.isNotBlank()) {
                Text(
                    text = "\"${item.exampleSentence}\"",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            MasteryStageChips(
                selectedStage = item.stage,
                onUpdateStage = onUpdateStage,
            )

            item.sourceEntryId?.let { sourceEntryId ->
                SourceEntryButton(onClick = { onOpenSourceEntry(sourceEntryId) })
            }
        }
    }
}

@Composable
private fun VocabularyItemHeader(
    item: VocabularyItem,
    onDeleteClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = item.expression,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        PracticeCountBadge(practiceCount = item.practiceCount)
        IconButton(
            onClick = onDeleteClick,
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "Delete ${item.expression}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MasteryStageChips(
    selectedStage: MasteryStage,
    onUpdateStage: (MasteryStage) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MasteryStage.entries.forEach { stage ->
            val label =
                when (stage) {
                    MasteryStage.NEW -> "New"
                    MasteryStage.PRACTICING -> "Practicing"
                    MasteryStage.MASTERED -> "Mastered"
                }
            FilterChip(
                selected = selectedStage == stage,
                onClick = { onUpdateStage(stage) },
                label = { Text(text = label, style = MaterialTheme.typography.labelSmall) },
            )
        }
    }
}

@Composable
private fun SourceEntryButton(onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Description,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = "Source entry",
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
private fun PracticeCountBadge(practiceCount: Int) {
    val label = if (practiceCount == 0) "Unused" else "${practiceCount}x"
    Surface(
        shape = MaterialTheme.shapes.small,
        color =
            if (practiceCount > 0) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        modifier = Modifier.padding(horizontal = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color =
                if (practiceCount > 0) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun EmptyVocabState(
    title: String,
    message: String,
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Outlined.Book,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(40.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
