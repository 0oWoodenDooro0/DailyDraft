package com.dailydraft.app.ui.review

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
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
    val dateFormatter =
        remember {
            DateTimeFormatter
                .ofPattern("MMM d · HH:mm", Locale.getDefault())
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
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            reviewStatusBanners(
                uiState = uiState,
                entryStatus = entryStatus,
                onRetryPendingReview = onRetryPendingReview,
                onDismissMessages = onDismissMessages,
            )

            if (uiState.reviews.isNotEmpty() && selectedReview != null) {
                reviewContentItems(
                    uiState = uiState,
                    selectedReview = selectedReview,
                    dateFormatter = dateFormatter,
                    onSelectReview = onSelectReview,
                    onSelectCorrection = onSelectCorrection,
                    onSaveVocabularyUpgrade = onSaveVocabularyUpgrade,
                )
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

private fun LazyListScope.reviewStatusBanners(
    uiState: ReviewUiState,
    entryStatus: ReviewStatus?,
    onRetryPendingReview: () -> Unit,
    onDismissMessages: () -> Unit,
) {
    if (uiState.isSubmitting) {
        item(key = "submitting_banner") {
            SubmittingBanner(depth = uiState.selectedDepth)
        }
    } else if (entryStatus == ReviewStatus.PENDING_REVIEW || entryStatus == ReviewStatus.REVIEW_FAILED) {
        val isPending = entryStatus == ReviewStatus.PENDING_REVIEW
        val depth = uiState.entry?.pendingReviewDepth ?: ReviewDepth.STANDARD
        item(key = if (isPending) "pending_banner" else "failed_banner") {
            PendingOrFailedBanner(
                isPending = isPending,
                depth = depth,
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
}

private fun LazyListScope.reviewContentItems(
    uiState: ReviewUiState,
    selectedReview: Review,
    dateFormatter: DateTimeFormatter,
    onSelectReview: (Long) -> Unit,
    onSelectCorrection: (Int?) -> Unit,
    onSaveVocabularyUpgrade: (VocabularyUpgrade) -> Unit,
) {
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
            subtitle =
                if (uiState.resolvedCorrections.isEmpty()) {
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
        vocabularyUpgradeItems(
            reviewId = selectedReview.id,
            upgrades = selectedReview.vocabularyUpgrades,
            savedUpgradeExpressions = uiState.savedUpgradeExpressions,
            onSaveVocabularyUpgrade = onSaveVocabularyUpgrade,
        )
    }
    if (selectedReview.naturalRewrite.isNotBlank()) {
        item(key = "natural_rewrite") {
            NaturalRewriteCard(naturalRewrite = selectedReview.naturalRewrite)
        }
    }
}

private fun LazyListScope.vocabularyUpgradeItems(
    reviewId: Long,
    upgrades: List<VocabularyUpgrade>,
    savedUpgradeExpressions: Set<String>,
    onSaveVocabularyUpgrade: (VocabularyUpgrade) -> Unit,
) {
    item(key = "vocab_header") {
        SectionHeader(
            title = "Vocabulary Upgrades",
            subtitle = "Save natural Band 7+ expressions to reuse in future entries.",
        )
    }
    items(
        items = upgrades.withIndex().toList(),
        key = { (idx, upgrade) -> "vocab_${reviewId}_${idx}_${upgrade.expression}" },
    ) { (_, upgrade) ->
        val normalized = ExpressionNormalizer.normalize(upgrade.expression)
        VocabularyUpgradeCard(
            upgrade = upgrade,
            isSaved = savedUpgradeExpressions.contains(normalized),
            onSave = { onSaveVocabularyUpgrade(upgrade) },
        )
    }
}

@Composable
internal fun SectionHeader(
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
