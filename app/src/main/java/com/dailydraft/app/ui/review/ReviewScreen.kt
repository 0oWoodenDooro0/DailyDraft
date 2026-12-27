package com.dailydraft.app.ui.review

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.review.AnchorResolution
import com.dailydraft.app.domain.review.ResolvedGrammarCorrection
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun ReviewRoute(
    entryId: Long,
    reviewId: Long?,
    requestedDepth: ReviewDepth?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReviewViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(entryId, reviewId, requestedDepth) {
        viewModel.initialize(
            entryId = entryId,
            initialReviewId = reviewId,
            requestedDepth = requestedDepth,
        )
    }

    ReviewScreen(
        uiState = uiState,
        onBack = onBack,
        onSelectReview = viewModel::selectReview,
        onSelectDepth = viewModel::selectDepth,
        onSelectCorrection = viewModel::selectCorrection,
        onRequestReview = viewModel::requestReview,
        onRetryPendingReview = viewModel::retryPendingReview,
        onSaveVocabularyUpgrade = viewModel::saveVocabularyUpgrade,
        onDismissMessages = viewModel::dismissMessages,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewScreen(
    uiState: ReviewUiState,
    onBack: () -> Unit,
    onSelectReview: (Long) -> Unit,
    onSelectDepth: (ReviewDepth) -> Unit,
    onSelectCorrection: (Int?) -> Unit,
    onRequestReview: (ReviewDepth) -> Unit,
    onRetryPendingReview: () -> Unit,
    onSaveVocabularyUpgrade: (VocabularyUpgrade) -> Unit,
    onDismissMessages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("MMM d · HH:mm", Locale.getDefault())
            .withZone(ZoneId.systemDefault())
    }
    val selectedReview = uiState.selectedReview
    val entryStatus = uiState.entry?.reviewStatus

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(text = "IELTS Review") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (uiState.isSubmitting) {
                item(key = "submitting_banner") {
                    SubmittingBanner(depth = uiState.selectedDepth)
                }
            }

            if (entryStatus == ReviewStatus.PENDING_REVIEW && !uiState.isSubmitting) {
                item(key = "pending_banner") {
                    PendingOrFailedBanner(
                        isPending = true,
                        depth = uiState.entry?.pendingReviewDepth ?: ReviewDepth.STANDARD,
                        onRetry = onRetryPendingReview,
                    )
                }
            } else if (entryStatus == ReviewStatus.REVIEW_FAILED && !uiState.isSubmitting) {
                item(key = "failed_banner") {
                    PendingOrFailedBanner(
                        isPending = false,
                        depth = uiState.entry?.pendingReviewDepth ?: ReviewDepth.STANDARD,
                        onRetry = onRetryPendingReview,
                    )
                }
            }

            uiState.errorMessage?.let { message ->
                item(key = "error_message") {
                    FeedbackMessageBanner(
                        message = message,
                        isError = true,
                        onDismiss = onDismissMessages,
                    )
                }
            }

            uiState.statusMessage?.let { message ->
                item(key = "status_message") {
                    FeedbackMessageBanner(
                        message = message,
                        isError = false,
                        onDismiss = onDismissMessages,
                    )
                }
            }

            if (uiState.reviews.isNotEmpty() && selectedReview != null) {
                item(key = "snapshot_selector") {
                    ReviewSnapshotSelector(
                        reviews = uiState.reviews,
                        selectedReviewId = selectedReview.id,
                        isEarlierDraft = uiState.isEarlierDraft,
                        dateFormatter = dateFormatter,
                        onSelectReview = onSelectReview,
                    )
                }

                item(key = "band_scores") {
                    BandScoresSection(review = selectedReview)
                }

                if (selectedReview.dailyFocus.isNotBlank()) {
                    item(key = "daily_focus") {
                        DailyFocusCard(dailyFocus = selectedReview.dailyFocus)
                    }
                }

                item(key = "grammar_header") {
                    SectionHeader(
                        title = "Grammar Corrections",
                        subtitle = if (uiState.resolvedCorrections.isEmpty()) {
                            "No major grammar issues spotted in this snapshot."
                        } else {
                            "Tap a highlighted phrase or card to inspect the fix."
                        },
                    )
                }

                item(key = "snapshot_text") {
                    HighlightedSnapshotCard(
                        snapshot = selectedReview.reviewedTextSnapshot,
                        resolvedCorrections = uiState.resolvedCorrections,
                        selectedCorrectionIndex = uiState.selectedCorrectionIndex,
                        onSelectCorrection = onSelectCorrection,
                    )
                }

                items(
                    items = uiState.resolvedCorrections,
                    key = { "correction_${selectedReview.id}_${it.index}" },
                ) { resolved ->
                    GrammarCorrectionCard(
                        resolved = resolved,
                        selected = uiState.selectedCorrectionIndex == resolved.index,
                        onClick = { onSelectCorrection(resolved.index) },
                    )
                }

                if (selectedReview.vocabularyUpgrades.isNotEmpty()) {
                    item(key = "vocab_header") {
                        SectionHeader(
                            title = "Vocabulary Upgrades",
                            subtitle = "Save natural Band 7+ expressions to reuse in future entries.",
                        )
                    }
                    items(
                        items = selectedReview.vocabularyUpgrades.withIndex().toList(),
                        key = { (idx, upgrade) -> "vocab_${selectedReview.id}_${idx}_${upgrade.expression}" },
                    ) { (_, upgrade) ->
                        val normalized = ExpressionNormalizer.normalize(upgrade.expression)
                        VocabularyUpgradeCard(
                            upgrade = upgrade,
                            isSaved = uiState.savedUpgradeExpressions.contains(normalized),
                            onSave = { onSaveVocabularyUpgrade(upgrade) },
                        )
                    }
                }

                if (selectedReview.naturalRewrite.isNotBlank()) {
                    item(key = "natural_rewrite") {
                        NaturalRewriteCard(naturalRewrite = selectedReview.naturalRewrite)
                    }
                }
            } else if (!uiState.isLoading && !uiState.isSubmitting) {
                item(key = "empty_review_state") {
                    EmptyReviewCard()
                }
            }

            if (!uiState.isLoading) {
                item(key = "trigger_review_card") {
                    RunReviewCard(
                        selectedDepth = uiState.selectedDepth,
                        hasExistingReview = uiState.reviews.isNotEmpty(),
                        isSubmitting = uiState.isSubmitting,
                        canSubmit = uiState.entry != null && uiState.entry.body.isNotBlank(),
                        onSelectDepth = onSelectDepth,
                        onRequestReview = { onRequestReview(uiState.selectedDepth) },
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun SubmittingBanner(depth: ReviewDepth) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = "Running ${depth.label()} review with Gemini…",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun PendingOrFailedBanner(
    isPending: Boolean,
    depth: ReviewDepth,
    onRetry: () -> Unit,
) {
    val containerColor = if (isPending) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val contentColor = if (isPending) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.error
    }
    val icon = if (isPending) Icons.Outlined.Schedule else Icons.Outlined.ErrorOutline
    val title = if (isPending) "Pending Review (${depth.label()})" else "Review Failed (${depth.label()})"
    val description = if (isPending) {
        "Your entry text is safely saved. It will submit automatically when connectivity returns, or you can retry now."
    } else {
        "Your entry text is safely saved. Fix the issue below and tap Retry to run this review again."
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = contentColor)
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                )
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
            )
            OutlinedButton(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "Retry Now")
            }
        }
    }
}

@Composable
private fun FeedbackMessageBanner(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = when {
                    isError -> Icons.Outlined.ErrorOutline
                    message.startsWith("Queued") -> Icons.Outlined.Schedule
                    else -> Icons.Outlined.CheckCircle
                },
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss message",
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ReviewSnapshotSelector(
    reviews: List<Review>,
    selectedReviewId: Long,
    isEarlierDraft: Boolean,
    dateFormatter: DateTimeFormatter,
    onSelectReview: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (reviews.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                reviews.forEach { review ->
                    val label = "${review.depth.label()} · ${dateFormatter.format(Instant.ofEpochMilli(review.createdAt))}"
                    FilterChip(
                        selected = review.id == selectedReviewId,
                        onClick = { onSelectReview(review.id) },
                        label = { Text(text = label, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
        } else {
            val single = reviews.single()
            Text(
                text = "${single.depth.label()} Review · ${dateFormatter.format(Instant.ofEpochMilli(single.createdAt))}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isEarlierDraft) {
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Earlier draft · You edited this entry after this review snapshot.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun BandScoresSection(review: Review) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BandScoreCard(
                label = "Grammatical Range & Accuracy",
                band = review.grammarBand,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            BandScoreCard(
                label = "Lexical Resource",
                band = review.lexicalBand,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
        }
        Text(
            text = "Estimated bands · ${review.modelId}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun BandScoreCard(
    label: String,
    band: Double,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = String.format(Locale.US, "%.1f", band),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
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
private fun DailyFocusCard(dailyFocus: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Daily Focus",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Text(
                text = dailyFocus,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun HighlightedSnapshotCard(
    snapshot: String,
    resolvedCorrections: List<ResolvedGrammarCorrection>,
    selectedCorrectionIndex: Int?,
    onSelectCorrection: (Int?) -> Unit,
) {
    val highlightBg = MaterialTheme.colorScheme.secondaryContainer
    val highlightText = MaterialTheme.colorScheme.onSecondaryContainer
    val selectedBg = MaterialTheme.colorScheme.primaryContainer
    val selectedText = MaterialTheme.colorScheme.onPrimaryContainer

    val annotatedText = remember(snapshot, resolvedCorrections, selectedCorrectionIndex, highlightBg, selectedBg) {
        buildHighlightedSnapshot(
            snapshot = snapshot,
            resolvedCorrections = resolvedCorrections,
            selectedCorrectionIndex = selectedCorrectionIndex,
            highlightBg = highlightBg,
            highlightText = highlightText,
            selectedBg = selectedBg,
            selectedText = selectedText,
            onSelectCorrection = onSelectCorrection,
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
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

private fun buildHighlightedSnapshot(
    snapshot: String,
    resolvedCorrections: List<ResolvedGrammarCorrection>,
    selectedCorrectionIndex: Int?,
    highlightBg: androidx.compose.ui.graphics.Color,
    highlightText: androidx.compose.ui.graphics.Color,
    selectedBg: androidx.compose.ui.graphics.Color,
    selectedText: androidx.compose.ui.graphics.Color,
    onSelectCorrection: (Int?) -> Unit,
): AnnotatedString = buildAnnotatedString {
    val anchored = resolvedCorrections
        .mapNotNull { item ->
            val range = item.resolution as? AnchorResolution.Anchored ?: return@mapNotNull null
            item.index to range
        }
        .sortedBy { it.second.startInclusive }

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
        val style = SpanStyle(
            background = if (isSelected) selectedBg else highlightBg,
            color = if (isSelected) selectedText else highlightText,
            textDecoration = TextDecoration.Underline,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
        )
        val link = LinkAnnotation.Clickable(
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
private fun GrammarCorrectionCard(
    resolved: ResolvedGrammarCorrection,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val correction = resolved.correction
    val isListOnly = resolved.resolution is AnchorResolution.ListOnlyFallback
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        null
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        text = correction.category.replaceFirstChar { it.uppercaseChar() },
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

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = correction.originalExcerpt.ifBlank { "(missing excerpt)" },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        textDecoration = if (correction.originalExcerpt.isNotBlank()) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        },
                    ),
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    text = "→ ${correction.correctedText}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Text(
                text = correction.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VocabularyUpgradeCard(
    upgrade: VocabularyUpgrade,
    isSaved: Boolean,
    onSave: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = upgrade.expression,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (isSaved) {
                    OutlinedButton(onClick = onSave, enabled = false) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkAdded,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Saved")
                    }
                } else {
                    Button(onClick = onSave) {
                        Icon(
                            imageVector = Icons.Outlined.BookmarkAdd,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = "Save")
                    }
                }
            }
            Text(
                text = upgrade.explanation,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (upgrade.exampleSentence.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "“${upgrade.exampleSentence}”",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun NaturalRewriteCard(naturalRewrite: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Band 7+ Natural Rewrite",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Preserves your personal voice and casual diary tone.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = naturalRewrite,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun EmptyReviewCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
    ) {
        Column(
            modifier = Modifier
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
private fun RunReviewCard(
    selectedDepth: ReviewDepth,
    hasExistingReview: Boolean,
    isSubmitting: Boolean,
    canSubmit: Boolean,
    onSelectDepth: (ReviewDepth) -> Unit,
    onRequestReview: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(
            modifier = Modifier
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
                    text = if (hasExistingReview) {
                        "Re-review with ${selectedDepth.label()}"
                    } else {
                        "Start ${selectedDepth.label()} Review"
                    },
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    subtitle: String,
) {
    Column(
        modifier = Modifier.padding(top = 4.dp, start = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun ReviewDepth.label(): String = when (this) {
    ReviewDepth.STANDARD -> "Standard"
    ReviewDepth.DEEPER -> "Deeper"
}
