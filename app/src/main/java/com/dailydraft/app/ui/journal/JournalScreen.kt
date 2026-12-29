package com.dailydraft.app.ui.journal

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.journal.JournalDateRange
import com.dailydraft.app.domain.model.DiaryEntry
import com.dailydraft.app.domain.model.ReviewStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun JournalRoute(
    onOpenEditor: (Long?) -> Unit,
    onOpenReview: (Long) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: JournalViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    JournalScreen(
        uiState = uiState,
        onContinueTodayDraft = { viewModel.openTodayDraft(onOpenEditor) },
        onNewEntry = { onOpenEditor(null) },
        onEntryClick = { entryId -> onOpenEditor(entryId) },
        onReviewClick = onOpenReview,
        onQueryChange = viewModel::setQuery,
        onStatusFilterChange = viewModel::setStatus,
        onDateRangeChange = viewModel::setDateRange,
        onClearFilters = viewModel::clearFilters,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JournalScreen(
    uiState: JournalUiState,
    onContinueTodayDraft: () -> Unit,
    onNewEntry: () -> Unit,
    onEntryClick: (Long) -> Unit,
    onQueryChange: (String) -> Unit = {},
    onStatusFilterChange: (ReviewStatus?) -> Unit = {},
    onDateRangeChange: (JournalDateRange) -> Unit = {},
    onClearFilters: () -> Unit = {},
    modifier: Modifier = Modifier,
    onReviewClick: (Long) -> Unit = {},
) {
    val dateFormatter =
        remember {
            DateTimeFormatter
                .ofPattern("EEE, MMM d · HH:mm", Locale.getDefault())
                .withZone(ZoneId.systemDefault())
        }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "DailyDraft",
                        style = MaterialTheme.typography.headlineMedium,
                    )
                },
                actions = {
                    IconButton(onClick = onNewEntry) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "New diary entry",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "today_draft_cta") {
                TodayDraftCard(
                    todayDraft = uiState.todayDraft,
                    onClick = onContinueTodayDraft,
                )
            }

            item(key = "search_field") {
                OutlinedTextField(
                    value = uiState.filter.query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = null,
                        )
                    },
                    placeholder = { Text("Search entries") },
                    label = { Text("Search journal") },
                )
            }

            item(key = "status_filter_chips") {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = uiState.filter.status == null,
                        onClick = { onStatusFilterChange(null) },
                        label = { Text("All") },
                    )
                    StatusChipLabels.forEach { (status, label) ->
                        FilterChip(
                            selected = uiState.filter.status == status,
                            onClick = { onStatusFilterChange(status) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            item(key = "date_range_chips") {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    JournalDateRange.options.forEach { range ->
                        FilterChip(
                            selected = uiState.filter.dateRange == range,
                            onClick = { onDateRangeChange(range) },
                            label = { Text(JournalDateRange.labelOf(range)) },
                        )
                    }
                }
            }

            if (uiState.entries.isNotEmpty()) {
                item(key = "history_header") {
                    Text(
                        text = "Recent Entries",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                    )
                }
                items(
                    items = uiState.entries,
                    key = { it.id },
                ) { entry ->
                    DiaryEntryCard(
                        entry = entry,
                        formattedDate = dateFormatter.format(Instant.ofEpochMilli(entry.createdAt)),
                        onClick = { onEntryClick(entry.id) },
                        onReviewClick = { onReviewClick(entry.id) },
                    )
                }
            } else if (uiState.hasNoMatches) {
                item(key = "no_matching_entries") {
                    NoMatchingEntriesState(onClearFilters = onClearFilters)
                }
            } else if (!uiState.isLoading) {
                item(key = "empty_state") {
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.EditNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "No diary entries yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Start writing today's draft to practice toward IELTS Task 1 and Task 2 milestones.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NoMatchingEntriesState(onClearFilters: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "No matching entries",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "No entries match your current search and filters.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = onClearFilters) {
            Text("Clear filters")
        }
    }
}

private val StatusChipLabels: List<Pair<ReviewStatus, String>> =
    listOf(
        ReviewStatus.DRAFT to "Draft",
        ReviewStatus.PENDING_REVIEW to "Pending",
        ReviewStatus.REVIEWED to "Reviewed",
        ReviewStatus.REVIEW_FAILED to "Failed",
    )

@Composable
private fun TodayDraftCard(
    todayDraft: DiaryEntry?,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
        ) {
            Text(
                text = if (todayDraft != null) "Today's Draft" else "Today's Writing",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text =
                    if (todayDraft != null) {
                        val unit = if (todayDraft.wordCount == 1) "word" else "words"
                        "${todayDraft.wordCount} $unit · Ready to continue"
                    } else {
                        "Capture your thoughts today with quiet 150 and 250 word milestones."
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onClick) {
                Text(text = if (todayDraft != null) "Continue draft" else "Start today's draft")
            }
        }
    }
}

@Composable
private fun DiaryEntryCard(
    entry: DiaryEntry,
    formattedDate: String,
    onClick: () -> Unit,
    onReviewClick: () -> Unit,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formattedDate,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                StatusBadge(status = entry.reviewStatus)
            }
            Text(
                text = entry.body.trim(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val unit = if (entry.wordCount == 1) "word" else "words"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${entry.wordCount} $unit",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val actionLabel =
                    when (entry.reviewStatus) {
                        ReviewStatus.DRAFT -> null
                        ReviewStatus.REVIEWED -> "View Review"
                        ReviewStatus.PENDING_REVIEW -> "Pending · Retry"
                        ReviewStatus.REVIEW_FAILED -> "Retry Review"
                    }
                if (actionLabel != null) {
                    TextButton(onClick = onReviewClick) {
                        Text(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(status: ReviewStatus) {
    val (label, containerColor, contentColor) =
        when (status) {
            ReviewStatus.DRAFT -> {
                Triple(
                    "Draft",
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ReviewStatus.PENDING_REVIEW -> {
                Triple(
                    "Pending Review",
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            ReviewStatus.REVIEWED -> {
                Triple(
                    "Reviewed",
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            ReviewStatus.REVIEW_FAILED -> {
                Triple(
                    "Review Failed",
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.error,
                )
            }
        }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = containerColor,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
