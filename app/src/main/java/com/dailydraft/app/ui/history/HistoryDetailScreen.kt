package com.dailydraft.app.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DailyResultSummary
import com.dailydraft.app.ui.components.McqVocabActions
import com.dailydraft.app.ui.components.McqVocabFeedbackBanner
import com.dailydraft.app.ui.today.DailyResultSummarySection
import com.dailydraft.app.ui.today.McqQuestionCard
import com.dailydraft.app.ui.today.QuizStatusBadge
import com.dailydraft.app.ui.today.ReferenceTranslationsSection
import com.dailydraft.app.ui.today.TargetBandBadge
import com.dailydraft.app.ui.today.TranslationEvaluationCard
import com.dailydraft.app.ui.today.VerdictBadge
import com.dailydraft.app.ui.today.formatQuizDateLabel
import com.dailydraft.app.ui.today.translationStatusLabel

@Composable
fun HistoryDetailRoute(
    dateKey: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryDetailViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(dateKey) {
        viewModel.load(dateKey)
    }

    HistoryDetailScreen(
        uiState = uiState,
        onBack = onBack,
        vocabActions = viewModel.vocabActions.toActions(uiState.bankedEntriesByKey),
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryDetailScreen(
    uiState: HistoryDetailUiState,
    onBack: () -> Unit,
    vocabActions: McqVocabActions = McqVocabActions(),
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Quiz Review",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (uiState.dateKey.isNotBlank()) {
                            Text(
                                text = formatQuizDateLabel(uiState.dateKey),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
            )
        },
    ) { innerPadding ->
        HistoryDetailBody(
            loadState = uiState.loadState,
            vocabFeedbackMessage = uiState.vocabFeedbackMessage,
            vocabActions = vocabActions,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
        )
    }
}

@Composable
private fun HistoryDetailBody(
    loadState: HistoryDetailLoadState,
    vocabFeedbackMessage: String?,
    vocabActions: McqVocabActions,
    modifier: Modifier = Modifier,
) {
    when (loadState) {
        HistoryDetailLoadState.Loading -> {
            Row(
                modifier = modifier.padding(32.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator()
            }
        }

        HistoryDetailLoadState.NotFound -> {
            Column(
                modifier = modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Quiz not found",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "No daily quiz record was found for this date.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        is HistoryDetailLoadState.Ready -> {
            HistoryDetailContent(
                quiz = loadState.quiz,
                dailyResultSummary = loadState.dailyResultSummary,
                vocabFeedbackMessage = vocabFeedbackMessage,
                vocabActions = vocabActions,
                modifier = modifier,
            )
        }
    }
}

@Composable
private fun HistoryDetailContent(
    quiz: DailyQuiz,
    dailyResultSummary: DailyResultSummary?,
    vocabFeedbackMessage: String?,
    vocabActions: McqVocabActions,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (vocabFeedbackMessage != null) {
            item(key = "detail_vocab_feedback") {
                McqVocabFeedbackBanner(
                    message = vocabFeedbackMessage,
                    onDismiss = vocabActions.onDismissFeedback,
                )
            }
        }
        item(key = "detail_summary") {
            HistoryDetailSummaryCard(quiz = quiz)
        }
        if (dailyResultSummary != null) {
            item(key = "detail_breakdown") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    DailyResultSummarySection(
                        summary = dailyResultSummary,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
        item(key = "detail_translation") {
            HistoryDetailTranslationCard(quiz = quiz)
        }
        item(key = "detail_mcq_header") {
            Text(
                text = "Multiple-Choice Questions (${quiz.questions.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        itemsIndexed(
            items = quiz.questions,
            key = { _, question -> "mcq_${question.index}" },
        ) { idx, question ->
            McqQuestionCard(
                question = question,
                questionNumber = idx + 1,
                totalQuestions = quiz.questions.size,
                readOnly = true,
                vocabActions = vocabActions,
            )
        }
    }
}

@Composable
private fun HistoryDetailSummaryCard(quiz: DailyQuiz) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = quiz.dateKey,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TargetBandBadge(label = quiz.targetBand.label)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuizStatusBadge(
                    label = if (quiz.isCompleted) "Completed" else "In Progress",
                    highlighted = quiz.isCompleted,
                )
                QuizStatusBadge(
                    label = "MCQ ${quiz.correctMcqCount} / ${quiz.questions.size}",
                    highlighted = false,
                )
                val evaluation = quiz.translationEvaluation
                if (evaluation != null) {
                    VerdictBadge(verdict = evaluation.verdict)
                } else {
                    QuizStatusBadge(
                        label = quiz.translationStatusLabel(),
                        highlighted = quiz.selfChecked,
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryDetailTranslationCard(quiz: DailyQuiz) {
    val prompt = quiz.translationPrompt
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Translation Prompt",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = prompt.chinesePrompt,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Your translation",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = quiz.translationAnswer.ifBlank { "(No translation submitted)" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                if (quiz.translationEvaluation == null) {
                    if (quiz.selfChecked) {
                        QuizStatusBadge(label = "Self-checked offline", highlighted = true)
                    }
                    ReferenceTranslationsSection(references = prompt.referenceTranslations)
                }
            }
        }
        quiz.translationEvaluation?.let { evaluation ->
            TranslationEvaluationCard(evaluation = evaluation)
        }
    }
}
