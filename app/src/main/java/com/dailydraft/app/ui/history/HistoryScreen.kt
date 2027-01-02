package com.dailydraft.app.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.QuizHistoryStats
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.ui.components.AdaptiveDifficultyCard
import com.dailydraft.app.ui.today.QuizStatusBadge
import com.dailydraft.app.ui.today.TargetBandBadge
import com.dailydraft.app.ui.today.VerdictBadge
import com.dailydraft.app.ui.today.formatQuizDateLabel
import com.dailydraft.app.ui.today.translationStatusLabel

@Composable
fun HistoryRoute(
    onOpenQuizDetail: (dateKey: String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    HistoryScreen(
        uiState = uiState,
        onSelectTrendWindow = viewModel::onSelectTrendWindow,
        onOpenQuizDetail = onOpenQuizDetail,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    uiState: HistoryUiState,
    onSelectTrendWindow: (TrendWindow) -> Unit,
    onOpenQuizDetail: (dateKey: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "History",
                        style = MaterialTheme.typography.headlineMedium,
                    )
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
            item(key = "history_stats") {
                HistoryStatsCard(stats = uiState.stats)
            }
            uiState.categoryDifficultySnapshot?.let { snapshot ->
                item(key = "history_adaptive_difficulty") {
                    AdaptiveDifficultyCard(
                        snapshot = snapshot,
                        title = "Adaptive Difficulty",
                        subtitle = "Ceiling: ${snapshot.targetBand.label} · Independent Band per category",
                    )
                }
            }
            if (uiState.isLoading) {
                item(key = "history_loading") {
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
            } else if (uiState.quizzes.isEmpty()) {
                item(key = "history_empty") {
                    HistoryEmptyCard()
                }
            } else {
                item(key = "history_weakness_trend") {
                    WeaknessTrendCard(
                        report = uiState.weaknessTrend,
                        selectedWindow = uiState.selectedWindow,
                        onSelectWindow = onSelectTrendWindow,
                    )
                }
                item(key = "history_priority_weaknesses") {
                    PriorityWeaknessesCard(report = uiState.weaknessTrend)
                }
                items(
                    items = uiState.quizzes,
                    key = { it.dateKey },
                ) { quiz ->
                    HistoryQuizRowCard(
                        quiz = quiz,
                        weaknessLabels = uiState.quizWeaknessLabels[quiz.dateKey].orEmpty(),
                        onClick = { onOpenQuizDetail(quiz.dateKey) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryStatsCard(stats: QuizHistoryStats) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Practice Summary",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val streakLabel = if (stats.practiceStreak == 1) "1 day" else "${stats.practiceStreak} days"
                StatTile(label = "Practice Streak", value = streakLabel, modifier = Modifier.weight(1f))
                StatTile(label = "Completed", value = "${stats.completedQuizCount}", modifier = Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val mcqValue = stats.mcqAccuracyPercent?.let { "$it%" } ?: "—"
                val transValue = stats.translationPassRatePercent?.let { "$it%" } ?: "—"
                StatTile(label = "MCQ Accuracy", value = mcqValue, modifier = Modifier.weight(1f))
                StatTile(label = "Translation Pass", value = transValue, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun HistoryEmptyCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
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
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = "No quizzes yet",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "Open the Today tab to generate your first daily IELTS quiz.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HistoryQuizRowCard(
    quiz: DailyQuiz,
    weaknessLabels: List<String>,
    onClick: () -> Unit,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = formatQuizDateLabel(quiz.dateKey),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = quiz.dateKey,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TargetBandBadge(label = quiz.targetBand.label)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuizStatusBadge(
                    label = if (quiz.isCompleted) "Completed" else "In Progress",
                    highlighted = quiz.isCompleted,
                )
                QuizStatusBadge(
                    label = "MCQ ${quiz.correctMcqCount}/${quiz.questions.size}",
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
            if (quiz.isCompleted) {
                QuizWeaknessTagRow(weaknessLabels = weaknessLabels)
            }
        }
    }
}

@Composable
private fun QuizWeaknessTagRow(weaknessLabels: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (weaknessLabels.isEmpty()) {
            QuizStatusBadge(label = "No weaknesses", highlighted = true)
        } else {
            weaknessLabels.forEach { label ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}
