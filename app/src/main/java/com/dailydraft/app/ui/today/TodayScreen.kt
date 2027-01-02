package com.dailydraft.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.ui.components.AdaptiveDifficultyStrip
import com.dailydraft.app.ui.components.McqVocabActions
import com.dailydraft.app.ui.components.McqVocabFeedbackBanner

@Composable
fun TodayRoute(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> viewModel.onRefreshApiKeyState()

                    Lifecycle.Event.ON_PAUSE,
                    Lifecycle.Event.ON_STOP,
                    -> viewModel.flushPendingDraft()

                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.flushPendingDraft()
        }
    }

    TodayScreen(
        uiState = uiState,
        onOpenSettings = onOpenSettings,
        onRetryLoad = viewModel::onRetryLoad,
        onSelectOption = viewModel::onSelectOption,
        onNavigateStep = viewModel::onNavigateStep,
        onNextStep = viewModel::onNextStep,
        onPreviousStep = viewModel::onPreviousStep,
        onToggleSummary = viewModel::onToggleSummary,
        onTranslationDraftChanged = viewModel::onTranslationDraftChanged,
        onSubmitTranslation = viewModel::onSubmitTranslation,
        onRevealSelfCheck = viewModel::onRevealSelfCheck,
        onRegenerateQuiz = viewModel::onRegenerateQuiz,
        onConfirmRegenerate = viewModel::onConfirmRegenerate,
        onDismissRegenerateDialog = viewModel::onDismissRegenerateDialog,
        onDismissError = viewModel::onDismissError,
        vocabActions = viewModel.vocabActions.toActions(uiState.bankedEntriesByKey),
        modifier = modifier,
    )
}

@Composable
fun TodayScreen(
    uiState: TodayUiState,
    onOpenSettings: () -> Unit,
    onRetryLoad: () -> Unit,
    onSelectOption: (questionIndex: Int, optionIndex: Int) -> Unit,
    onNavigateStep: (Int) -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onToggleSummary: (Boolean) -> Unit,
    onTranslationDraftChanged: (String) -> Unit,
    onSubmitTranslation: () -> Unit,
    onRevealSelfCheck: () -> Unit,
    onRegenerateQuiz: () -> Unit,
    onConfirmRegenerate: () -> Unit,
    onDismissRegenerateDialog: () -> Unit,
    onDismissError: () -> Unit,
    vocabActions: McqVocabActions = McqVocabActions(),
    modifier: Modifier = Modifier,
) {
    if (uiState.showRegenerateConfirmDialog) {
        RegenerateConfirmDialog(
            onConfirm = onConfirmRegenerate,
            onDismiss = onDismissRegenerateDialog,
        )
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TodayTopBar(
                dateKey = uiState.dateKey,
                canRegenerate = uiState.canRegenerate,
                isRegenerating = uiState.isRegenerating,
                isEvaluatingTranslation = uiState.isEvaluatingTranslation,
                showSummaryButton = uiState.quiz?.isCompleted == true && !uiState.isShowingSummary,
                onRegenerate = onRegenerateQuiz,
                onViewSummary = { onToggleSummary(true) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "today_content") {
                TodayBodyContent(
                    uiState = uiState,
                    onOpenSettings = onOpenSettings,
                    onRetryLoad = onRetryLoad,
                    onSelectOption = onSelectOption,
                    onNavigateStep = onNavigateStep,
                    onNextStep = onNextStep,
                    onPreviousStep = onPreviousStep,
                    onToggleSummary = onToggleSummary,
                    onTranslationDraftChanged = onTranslationDraftChanged,
                    onSubmitTranslation = onSubmitTranslation,
                    onRevealSelfCheck = onRevealSelfCheck,
                    onDismissError = onDismissError,
                    vocabActions = vocabActions,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayTopBar(
    dateKey: String,
    canRegenerate: Boolean,
    isRegenerating: Boolean,
    isEvaluatingTranslation: Boolean,
    showSummaryButton: Boolean,
    onRegenerate: () -> Unit,
    onViewSummary: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    text = "Today",
                    style = MaterialTheme.typography.headlineMedium,
                )
                if (dateKey.isNotBlank()) {
                    Text(
                        text = formatQuizDateLabel(dateKey),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            if (showSummaryButton) {
                TextButton(onClick = onViewSummary) {
                    Text(text = "Summary")
                }
            }
            if (canRegenerate) {
                IconButton(
                    onClick = onRegenerate,
                    enabled = !isRegenerating && !isEvaluatingTranslation,
                ) {
                    if (isRegenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Regenerate today's quiz",
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun TodayBodyContent(
    uiState: TodayUiState,
    onOpenSettings: () -> Unit,
    onRetryLoad: () -> Unit,
    onSelectOption: (questionIndex: Int, optionIndex: Int) -> Unit,
    onNavigateStep: (Int) -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onToggleSummary: (Boolean) -> Unit,
    onTranslationDraftChanged: (String) -> Unit,
    onSubmitTranslation: () -> Unit,
    onRevealSelfCheck: () -> Unit,
    onDismissError: () -> Unit,
    vocabActions: McqVocabActions,
) {
    when (val loadState = uiState.loadState) {
        TodayLoadState.Loading -> {
            TodayLoadingCard()
        }

        TodayLoadState.MissingApiKey -> {
            MissingApiKeyCard(onOpenSettings = onOpenSettings)
        }

        is TodayLoadState.Error -> {
            TodayErrorCard(
                message = loadState.message,
                isTransient = loadState.isTransient,
                onRetry = onRetryLoad,
                onOpenSettings = onOpenSettings,
            )
        }

        is TodayLoadState.Ready -> {
            TodayReadyContent(
                quiz = loadState.quiz,
                uiState = uiState,
                onSelectOption = onSelectOption,
                onNavigateStep = onNavigateStep,
                onNextStep = onNextStep,
                onPreviousStep = onPreviousStep,
                onToggleSummary = onToggleSummary,
                onTranslationDraftChanged = onTranslationDraftChanged,
                onSubmitTranslation = onSubmitTranslation,
                onRevealSelfCheck = onRevealSelfCheck,
                onDismissError = onDismissError,
                vocabActions = vocabActions,
            )
        }
    }
}

@Composable
private fun TodayReadyContent(
    quiz: DailyQuiz,
    uiState: TodayUiState,
    onSelectOption: (questionIndex: Int, optionIndex: Int) -> Unit,
    onNavigateStep: (Int) -> Unit,
    onNextStep: () -> Unit,
    onPreviousStep: () -> Unit,
    onToggleSummary: (Boolean) -> Unit,
    onTranslationDraftChanged: (String) -> Unit,
    onSubmitTranslation: () -> Unit,
    onRevealSelfCheck: () -> Unit,
    onDismissError: () -> Unit,
    vocabActions: McqVocabActions,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        uiState.actionErrorMessage?.let { message ->
            ActionErrorBanner(message = message, onDismiss = onDismissError)
        }
        uiState.vocabFeedbackMessage?.let { message ->
            McqVocabFeedbackBanner(
                message = message,
                onDismiss = vocabActions.onDismissFeedback,
            )
        }
        StepProgressBar(
            quiz = quiz,
            currentStepIndex = uiState.currentStepIndex,
            isShowingSummary = uiState.isShowingSummary,
            onSelectStep = onNavigateStep,
        )
        if (!uiState.isShowingSummary || !quiz.isCompleted) {
            uiState.categoryDifficultySnapshot?.let { snapshot ->
                AdaptiveDifficultyStrip(snapshot = snapshot)
            }
        }
        if (uiState.isShowingSummary && quiz.isCompleted) {
            TodaySummaryCard(
                quiz = quiz,
                dailyResultSummary = uiState.dailyResultSummary,
                categoryDifficultySnapshot = uiState.categoryDifficultySnapshot,
                onReviewQuestions = { onNavigateStep(0) },
                onReviewTranslation = { onNavigateStep(quiz.questions.size) },
                onReviewMistakes = onNavigateStep,
            )
        } else if (uiState.isOnTranslationStep) {
            TranslationPromptCard(
                quiz = quiz,
                draft = uiState.translationDraft,
                isEvaluating = uiState.isEvaluatingTranslation,
                errorMessage = uiState.translationErrorMessage,
                onDraftChanged = onTranslationDraftChanged,
                onSubmit = onSubmitTranslation,
                onRevealSelfCheck = onRevealSelfCheck,
                onDismissError = onDismissError,
            )
            StepNavigationBar(
                currentStepIndex = uiState.currentStepIndex,
                lastStepIndex = quiz.questions.size,
                isCompleted = quiz.isCompleted,
                onPrevious = onPreviousStep,
                onNext = onNextStep,
                onViewSummary = { onToggleSummary(true) },
            )
        } else {
            val question = uiState.currentQuestion
            if (question != null) {
                McqQuestionCard(
                    question = question,
                    questionNumber = uiState.currentStepIndex + 1,
                    totalQuestions = quiz.questions.size,
                    readOnly = false,
                    onSelectOption = { optionIndex ->
                        onSelectOption(question.index, optionIndex)
                    },
                    vocabActions = vocabActions,
                )
            }
            StepNavigationBar(
                currentStepIndex = uiState.currentStepIndex,
                lastStepIndex = quiz.questions.size,
                isCompleted = quiz.isCompleted,
                onPrevious = onPreviousStep,
                onNext = onNextStep,
                onViewSummary = { onToggleSummary(true) },
            )
        }
    }
}
