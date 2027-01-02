package com.dailydraft.app.ui.vocab

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.model.VocabularyFilter
import com.dailydraft.app.domain.model.VocabularySummary

private data class VocabActions(
    val onSearchQueryChanged: (String) -> Unit,
    val onSelectFilter: (VocabularyFilter) -> Unit,
    val onOpenEditor: (VocabularyEntry?) -> Unit,
    val onUpdateEditor: (VocabEditorDialogState) -> Unit,
    val onDismissEditor: () -> Unit,
    val onSaveEditor: () -> Unit,
    val onRequestDelete: (VocabularyEntry?) -> Unit,
    val onConfirmDelete: () -> Unit,
    val onStartFlashcardReview: () -> Unit,
    val onRevealFlashcard: () -> Unit,
    val onRateFlashcard: (com.dailydraft.app.domain.model.FlashcardRating) -> Unit,
    val onExitFlashcardReview: () -> Unit,
    val onEnrichPendingLookups: () -> Unit,
    val onDismissFeedback: () -> Unit,
    val onOpenQuizDetail: (String) -> Unit,
)

@Composable
fun VocabRoute(
    onOpenQuizDetail: (dateKey: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VocabViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val actions =
        remember(viewModel, onOpenQuizDetail) {
            VocabActions(
                onSearchQueryChanged = viewModel::onSearchQueryChanged,
                onSelectFilter = viewModel::onSelectFilter,
                onOpenEditor = viewModel::onOpenEditor,
                onUpdateEditor = viewModel::onUpdateEditor,
                onDismissEditor = viewModel::onDismissEditor,
                onSaveEditor = viewModel::onSaveEditor,
                onRequestDelete = viewModel::onRequestDelete,
                onConfirmDelete = viewModel::onConfirmDelete,
                onStartFlashcardReview = viewModel::onStartFlashcardReview,
                onRevealFlashcard = viewModel::onRevealFlashcard,
                onRateFlashcard = viewModel::onRateFlashcard,
                onExitFlashcardReview = viewModel::onExitFlashcardReview,
                onEnrichPendingLookups = viewModel::onEnrichPendingLookups,
                onDismissFeedback = viewModel::onDismissFeedback,
                onOpenQuizDetail = onOpenQuizDetail,
            )
        }
    VocabScreen(uiState = uiState, actions = actions, modifier = modifier)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VocabScreen(
    uiState: VocabUiState,
    actions: VocabActions,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(uiState.feedbackMessage) {
        val message = uiState.feedbackMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        actions.onDismissFeedback()
    }

    val activeSession = uiState.flashcardSession
    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (activeSession != null) "Flashcard Review" else "Vocab",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                actions = {
                    if (activeSession != null) {
                        IconButton(onClick = actions.onExitFlashcardReview) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Exit flashcard review",
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (activeSession == null) {
                FloatingActionButton(onClick = { actions.onOpenEditor(null) }) {
                    Icon(imageVector = Icons.Outlined.Add, contentDescription = "Add vocabulary entry")
                }
            }
        },
    ) { innerPadding ->
        if (activeSession != null) {
            FlashcardReviewContent(
                session = activeSession,
                onReveal = actions.onRevealFlashcard,
                onRate = actions.onRateFlashcard,
                onExit = actions.onExitFlashcardReview,
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            VocabBankListContent(
                uiState = uiState,
                actions = actions,
                modifier =
                    Modifier
                        .padding(innerPadding)
                        .consumeWindowInsets(innerPadding)
                        .imePadding(),
            )
        }
    }

    uiState.editorDialog?.let { dialog ->
        VocabEntryEditorDialog(
            state = dialog,
            onUpdate = actions.onUpdateEditor,
            onDismiss = actions.onDismissEditor,
            onSave = actions.onSaveEditor,
        )
    }
    uiState.pendingDeleteEntry?.let { entry ->
        VocabDeleteConfirmDialog(
            entry = entry,
            onDismiss = { actions.onRequestDelete(null) },
            onConfirm = actions.onConfirmDelete,
        )
    }
}

@Composable
private fun VocabBankListContent(
    uiState: VocabUiState,
    actions: VocabActions,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "vocab_summary") {
            VocabSummaryHeader(
                summary = uiState.summary,
                isEnrichingPending = uiState.isEnrichingPending,
                onStartReview = actions.onStartFlashcardReview,
                onEnrichPendingLookups = actions.onEnrichPendingLookups,
            )
        }
        item(key = "vocab_search") {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = actions.onSearchQueryChanged,
                leadingIcon = { Icon(imageVector = Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text("Search word, meaning, or context") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "vocab_filters") {
            VocabFilterRow(
                selectedFilter = uiState.selectedFilter,
                onSelectFilter = actions.onSelectFilter,
            )
        }
        when {
            uiState.isLoading -> {
                item(key = "vocab_loading") {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }

            uiState.filteredEntries.isEmpty() -> {
                item(key = "vocab_empty") {
                    VocabEmptyCard(hasAnyEntries = uiState.allEntries.isNotEmpty())
                }
            }

            else -> {
                items(
                    items = uiState.filteredEntries,
                    key = { it.normalizedWord },
                ) { entry ->
                    VocabEntryCard(
                        entry = entry,
                        todayDateKey = uiState.todayDateKey,
                        onEdit = { actions.onOpenEditor(it) },
                        onDelete = { actions.onRequestDelete(it) },
                        onOpenQuizDetail = actions.onOpenQuizDetail,
                    )
                }
            }
        }
    }
}

@Composable
private fun VocabSummaryHeader(
    summary: VocabularySummary,
    isEnrichingPending: Boolean,
    onStartReview: () -> Unit,
    onEnrichPendingLookups: () -> Unit,
) {
    val canStartReview = summary.dueCount > 0 || summary.practiceCandidateCount > 0
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricTile(label = "Total", value = summary.totalCount.toString(), modifier = Modifier.weight(1f))
                MetricTile(label = "Due", value = summary.dueCount.toString(), modifier = Modifier.weight(1f))
                MetricTile(
                    label = "待補釋義",
                    value = summary.pendingLookupCount.toString(),
                    modifier = Modifier.weight(1f),
                )
            }
            if (canStartReview) {
                Button(
                    onClick = onStartReview,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    val label =
                        if (summary.dueCount > 0) {
                            "Start Flashcard Review (${summary.dueCount} due)"
                        } else {
                            "Practice Unfamiliar & Learning (${summary.practiceCandidateCount})"
                        }
                    Text(text = label, modifier = Modifier.padding(start = 6.dp))
                }
            }
            if (summary.pendingLookupCount > 0) {
                OutlinedButton(
                    onClick = onEnrichPendingLookups,
                    enabled = !isEnrichingPending,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isEnrichingPending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    val enrichLabel =
                        if (isEnrichingPending) {
                            "補齊中…"
                        } else {
                            "補齊待查釋義 (${summary.pendingLookupCount})"
                        }
                    Text(text = enrichLabel, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.padding(horizontal = 3.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VocabFilterRow(
    selectedFilter: VocabularyFilter,
    onSelectFilter: (VocabularyFilter) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        VocabularyFilter.entries.forEach { filter ->
            FilterChip(
                selected = filter == selectedFilter,
                onClick = { onSelectFilter(filter) },
                label = { Text(filter.displayLabel()) },
            )
        }
    }
}

@Composable
private fun VocabEmptyCard(hasAnyEntries: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (hasAnyEntries) "No matching words" else "Your Vocabulary Bank is empty",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text =
                    if (hasAnyEntries) {
                        "Try adjusting your search or filter."
                    } else {
                        "Tap + to add a word manually, even offline."
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun VocabularyFilter.displayLabel(): String =
    when (this) {
        VocabularyFilter.ALL -> "All"
        VocabularyFilter.DUE -> "Due"
        VocabularyFilter.UNFAMILIAR -> "Unfamiliar"
        VocabularyFilter.LEARNING -> "Learning"
        VocabularyFilter.MASTERED -> "Mastered"
        VocabularyFilter.PENDING_LOOKUP -> "Pending"
    }
