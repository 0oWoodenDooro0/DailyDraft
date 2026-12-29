package com.dailydraft.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyItem
import com.dailydraft.app.domain.model.WritingMilestone
import com.dailydraft.app.domain.model.WritingMilestoneState
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun EditorRoute(
    entryId: Long?,
    onBack: () -> Unit,
    onRequestReview: (entryId: Long, depth: ReviewDepth) -> Unit,
    onViewReviews: (entryId: Long) -> Unit = {},
    modifier: Modifier = Modifier,
    dailyVocabularyPrompt: (@Composable () -> Unit)? = null,
    viewModel: EditorViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(entryId) {
        viewModel.initialize(entryId)
    }

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                    viewModel.flushPendingSave()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushPendingSave()
        }
    }

    EditorScreen(
        uiState = uiState,
        onBodyChanged = viewModel::onBodyChanged,
        onBack = {
            scope.launch {
                viewModel.flushAndGetEntryId()
                onBack()
            }
        },
        onRequestReview = { depth ->
            scope.launch {
                val persistedId = viewModel.flushAndGetEntryId()
                if (persistedId != null) {
                    onRequestReview(persistedId, depth)
                }
            }
        },
        onViewReviews = {
            scope.launch {
                val persistedId = viewModel.flushAndGetEntryId()
                if (persistedId != null) {
                    onViewReviews(persistedId)
                }
            }
        },
        dailyVocabularyPrompt =
            dailyVocabularyPrompt ?: {
                DailyVocabularyPromptBar(
                    items = uiState.dailyPromptItems,
                    canSwap = uiState.canSwapDailyPrompt,
                    onSwap = viewModel::swapDailyPrompt,
                )
            },
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    uiState: EditorUiState,
    onBodyChanged: (String) -> Unit,
    onBack: () -> Unit,
    onRequestReview: (ReviewDepth) -> Unit,
    modifier: Modifier = Modifier,
    onViewReviews: () -> Unit = {},
    dailyVocabularyPrompt: @Composable () -> Unit = {},
) {
    val dateFormatter =
        remember {
            DateTimeFormatter
                .ofPattern("EEEE, MMM d", Locale.getDefault())
                .withZone(ZoneId.systemDefault())
        }
    val dateLabel =
        remember(uiState.createdAtMillis) {
            dateFormatter.format(Instant.ofEpochMilli(uiState.createdAtMillis))
        }
    val canRequestReview = uiState.body.isNotBlank()
    var showDepthDialog by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    if (showDepthDialog) {
        ReviewDepthPickerDialog(
            hasExistingReviews =
                uiState.reviewStatus == ReviewStatus.REVIEWED ||
                    uiState.reviewStatus == ReviewStatus.PENDING_REVIEW ||
                    uiState.reviewStatus == ReviewStatus.REVIEW_FAILED,
            onDismiss = { showDepthDialog = false },
            onSelectDepth = { depth ->
                showDepthDialog = false
                onRequestReview(depth)
            },
            onViewExisting = {
                showDepthDialog = false
                onViewReviews()
            },
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            EditorTopBar(
                dateLabel = dateLabel,
                saveState = uiState.saveState,
                hasUnsavedChanges = uiState.hasUnsavedChanges,
                canRequestReview = canRequestReview,
                onBack = onBack,
                onOpenDepthDialog = { showDepthDialog = true },
            )
        },
        bottomBar = {
            MilestoneFooterBar(
                milestone = uiState.milestone,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding(),
            )
        },
    ) { innerPadding ->
        EditorBodyContent(
            uiState = uiState,
            onBodyChanged = onBodyChanged,
            dailyVocabularyPrompt = dailyVocabularyPrompt,
            modifier = Modifier.padding(innerPadding),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorTopBar(
    dateLabel: String,
    saveState: SaveState,
    hasUnsavedChanges: Boolean,
    canRequestReview: Boolean,
    onBack: () -> Unit,
    onOpenDepthDialog: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    text = dateLabel,
                    style = MaterialTheme.typography.titleMedium,
                )
                val subtitle =
                    when (saveState) {
                        SaveState.SAVING -> "Saving…"
                        SaveState.SAVED -> "Saved"
                        SaveState.IDLE -> if (hasUnsavedChanges) "Editing" else "Draft"
                    }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "Back",
                )
            }
        },
        actions = {
            IconButton(
                onClick = onOpenDepthDialog,
                enabled = canRequestReview,
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = "Request IELTS review",
                )
            }
        },
    )
}

@Composable
private fun EditorBodyContent(
    uiState: EditorUiState,
    onBodyChanged: (String) -> Unit,
    dailyVocabularyPrompt: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
    ) {
        dailyVocabularyPrompt()

        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = true)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            if (uiState.body.isEmpty() && !uiState.isLoading) {
                Text(
                    text = "Write freely about your day…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
            }
            BasicTextField(
                value = uiState.body,
                onValueChange = onBodyChanged,
                modifier = Modifier.fillMaxSize(),
                textStyle =
                    MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onBackground,
                    ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DailyVocabularyPromptBar(
    items: List<VocabularyItem>,
    canSwap: Boolean,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    var selectedItemId by remember(items) { mutableStateOf<Long?>(null) }
    val selectedItem = items.firstOrNull { it.id == selectedItemId }

    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            DailyPromptHeader(canSwap = canSwap, onSwap = onSwap)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items.forEach { item ->
                    AssistChip(
                        onClick = {
                            selectedItemId = if (selectedItemId == item.id) null else item.id
                        },
                        label = {
                            Text(
                                text = item.expression,
                                style = MaterialTheme.typography.labelMedium,
                            )
                        },
                    )
                }
            }
            selectedItem?.let { DailyPromptDetail(item = it) }
        }
    }
}

@Composable
private fun DailyPromptHeader(
    canSwap: Boolean,
    onSwap: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "Daily Vocabulary Prompt",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (canSwap) {
            TextButton(
                onClick = onSwap,
                contentPadding =
                    androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 8.dp,
                        vertical = 0.dp,
                    ),
                modifier = Modifier.height(28.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Swap",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DailyPromptDetail(item: VocabularyItem) {
    Column(
        modifier = Modifier.padding(top = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = item.explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (item.exampleSentence.isNotBlank()) {
            Text(
                text = "\"${item.exampleSentence}\"",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MilestoneFooterBar(
    milestone: WritingMilestoneState,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val unit = if (milestone.wordCount == 1) "word" else "words"
                Text(
                    text = "${milestone.wordCount} $unit",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MilestoneChipLabel(
                        label = "T1 ${WritingMilestone.TASK_1_WORDS}",
                        reached = milestone.task1Reached,
                    )
                    MilestoneChipLabel(
                        label = "T2 ${WritingMilestone.TASK_2_WORDS}",
                        reached = milestone.task2Reached,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { milestone.task2Progress },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
    }
}

@Composable
private fun MilestoneChipLabel(
    label: String,
    reached: Boolean,
) {
    val color =
        if (reached) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        }
    Text(
        text = if (reached) "✓ $label" else label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

@Composable
private fun ReviewDepthPickerDialog(
    hasExistingReviews: Boolean,
    onDismiss: () -> Unit,
    onSelectDepth: (ReviewDepth) -> Unit,
    onViewExisting: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = "Request IELTS Review") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text =
                        "An immutable snapshot of your current text will be reviewed. " +
                            "You can keep editing afterward.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { onSelectDepth(ReviewDepth.STANDARD) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Standard · Fast daily feedback")
                }
                OutlinedButton(
                    onClick = { onSelectDepth(ReviewDepth.DEEPER) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Deeper · Thorough analysis")
                }
                if (hasExistingReviews) {
                    TextButton(
                        onClick = onViewExisting,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(text = "View previous review status")
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "Cancel")
            }
        },
    )
}
