package com.dailydraft.app.ui.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.ui.components.McqVocabActions
import com.dailydraft.app.ui.components.McqVocabularyCaptureSection

@Composable
internal fun StepProgressBar(
    quiz: DailyQuiz,
    currentStepIndex: Int,
    isShowingSummary: Boolean,
    onSelectStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val translationIndex = quiz.questions.size
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        quiz.questions.forEachIndexed { idx, question ->
            StepPill(
                label = "${idx + 1}",
                isCurrent = !isShowingSummary && currentStepIndex == idx,
                status = questionStepStatus(question),
                onClick = { onSelectStep(idx) },
            )
        }
        val translationStatus =
            if (quiz.isTranslationDone) StepStatus.CORRECT else StepStatus.UNANSWERED
        StepPill(
            label = "Trans",
            isCurrent = !isShowingSummary && currentStepIndex == translationIndex,
            status = translationStatus,
            onClick = { onSelectStep(translationIndex) },
        )
    }
}

private enum class StepStatus {
    UNANSWERED,
    CORRECT,
    INCORRECT,
}

private fun questionStepStatus(question: McqQuestion): StepStatus =
    when {
        !question.isAnswered -> StepStatus.UNANSWERED
        question.isCorrect -> StepStatus.CORRECT
        else -> StepStatus.INCORRECT
    }

@Composable
private fun StepPill(
    label: String,
    isCurrent: Boolean,
    status: StepStatus,
    onClick: () -> Unit,
) {
    val containerColor = pillContainerColor(isCurrent, status)
    val contentColor = pillContentColor(isCurrent, status)
    val border =
        if (isCurrent) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun pillContainerColor(
    isCurrent: Boolean,
    status: StepStatus,
): Color =
    when {
        isCurrent -> MaterialTheme.colorScheme.primary
        status == StepStatus.CORRECT -> MaterialTheme.colorScheme.primaryContainer
        status == StepStatus.INCORRECT -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

@Composable
private fun pillContentColor(
    isCurrent: Boolean,
    status: StepStatus,
): Color =
    when {
        isCurrent -> MaterialTheme.colorScheme.onPrimary
        status == StepStatus.CORRECT -> MaterialTheme.colorScheme.onPrimaryContainer
        status == StepStatus.INCORRECT -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun McqQuestionCard(
    question: McqQuestion,
    questionNumber: Int,
    totalQuestions: Int,
    readOnly: Boolean,
    onSelectOption: (Int) -> Unit = {},
    vocabActions: McqVocabActions? = null,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Question $questionNumber / $totalQuestions",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    modifier = Modifier.weight(1f, fill = false).padding(start = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CategoryBadge(category = question.category)
                    question.focusArea?.let { focusArea ->
                        FocusAreaBadge(label = focusArea.displayLabel)
                    }
                }
            }
            if (!question.passage.isNullOrBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = question.passage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            Text(
                text = question.stem,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            val showResult = question.isAnswered || readOnly
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                question.options.forEachIndexed { optionIndex, optionText ->
                    McqOptionCard(
                        optionIndex = optionIndex,
                        text = optionText,
                        isSelected = question.selectedOptionIndex == optionIndex,
                        isCorrectOption = question.correctOptionIndex == optionIndex,
                        showResult = showResult,
                        enabled = !readOnly && !question.isAnswered,
                        onClick = { onSelectOption(optionIndex) },
                    )
                }
            }
            if (showResult) {
                ExplanationCard(
                    explanationZh = question.explanationZh,
                    isCorrect = question.isCorrect,
                    answered = question.isAnswered,
                )
                if (vocabActions != null) {
                    McqVocabularyCaptureSection(
                        question = question,
                        actions = vocabActions,
                    )
                }
            }
        }
    }
}

@Composable
private fun FocusAreaBadge(
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun McqOptionCard(
    optionIndex: Int,
    text: String,
    isSelected: Boolean,
    isCorrectOption: Boolean,
    showResult: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val isWrongSelection = showResult && isSelected && !isCorrectOption
    val isRevealedCorrect = showResult && isCorrectOption
    val containerColor =
        when {
            isRevealedCorrect -> MaterialTheme.colorScheme.primaryContainer
            isWrongSelection -> MaterialTheme.colorScheme.errorContainer
            isSelected -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surface
        }
    val borderColor =
        when {
            isRevealedCorrect -> MaterialTheme.colorScheme.primary
            isWrongSelection -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.outlineVariant
        }
    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "${optionLetter(optionIndex)}.",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (isRevealedCorrect) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = "Correct option",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            } else if (isWrongSelection) {
                Icon(
                    imageVector = Icons.Outlined.Cancel,
                    contentDescription = "Incorrect selection",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ExplanationCard(
    explanationZh: String,
    isCorrect: Boolean,
    answered: Boolean,
) {
    val label =
        when {
            !answered -> "Explanation"
            isCorrect -> "Correct · Explanation"
            else -> "Not quite · Explanation"
        }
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
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color =
                    if (answered && !isCorrect) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
            )
            Text(
                text = explanationZh,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
internal fun StepNavigationBar(
    currentStepIndex: Int,
    lastStepIndex: Int,
    isCompleted: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onViewSummary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onPrevious,
            enabled = currentStepIndex > 0,
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(text = "Previous", modifier = Modifier.padding(start = 4.dp))
        }
        if (currentStepIndex < lastStepIndex) {
            Button(
                onClick = onNext,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = "Next", modifier = Modifier.padding(end = 4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        } else if (isCompleted) {
            Button(
                onClick = onViewSummary,
                modifier = Modifier.weight(1f),
            ) {
                Text(text = "View Summary")
            }
        }
    }
}
