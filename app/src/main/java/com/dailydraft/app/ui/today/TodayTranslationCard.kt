package com.dailydraft.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.TranslationEvaluation

@Composable
internal fun TranslationPromptCard(
    quiz: DailyQuiz,
    draft: String,
    isEvaluating: Boolean,
    errorMessage: String?,
    onDraftChanged: (String) -> Unit,
    onSubmit: () -> Unit,
    onRevealSelfCheck: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prompt = quiz.translationPrompt
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Step ${quiz.questions.size + 1} · Translation",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TargetBandBadge(label = quiz.targetBand.label)
                }
                Text(
                    text = prompt.chinesePrompt,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (prompt.keyHints.isNotEmpty()) {
                    KeyHintsRow(hints = prompt.keyHints)
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = onDraftChanged,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    enabled = !isEvaluating,
                    label = { Text(text = "Your English translation") },
                    placeholder = { Text(text = "Write a natural English sentence conveying the core meaning…") },
                )
                errorMessage?.let { message ->
                    ActionErrorBanner(message = message, onDismiss = onDismissError)
                }
                TranslationActionButtons(
                    isEvaluating = isEvaluating,
                    hasEvaluation = quiz.translationEvaluation != null,
                    selfChecked = quiz.selfChecked,
                    onSubmit = onSubmit,
                    onRevealSelfCheck = onRevealSelfCheck,
                )
            }
        }
        quiz.translationEvaluation?.let { evaluation ->
            TranslationEvaluationCard(evaluation = evaluation)
        }
        if (quiz.selfChecked && quiz.translationEvaluation == null) {
            SelfCheckReferencesCard(references = prompt.referenceTranslations)
        }
    }
}

@Composable
private fun TranslationActionButtons(
    isEvaluating: Boolean,
    hasEvaluation: Boolean,
    selfChecked: Boolean,
    onSubmit: () -> Unit,
    onRevealSelfCheck: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Button(
            onClick = onSubmit,
            enabled = !isEvaluating,
            modifier = Modifier.weight(1f),
        ) {
            if (isEvaluating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Text(text = "Checking…", modifier = Modifier.padding(start = 6.dp))
            } else {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (hasEvaluation) "Resubmit" else "Check with AI",
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
        if (!selfChecked && !hasEvaluation) {
            OutlinedButton(
                onClick = onRevealSelfCheck,
                enabled = !isEvaluating,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Visibility,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(text = "Self-Check", modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyHintsRow(hints: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Key phrasing hints",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            hints.forEach { hint ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun TranslationEvaluationCard(
    evaluation: TranslationEvaluation,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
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
                    text = "AI Evaluation",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                VerdictBadge(verdict = evaluation.verdict)
            }
            Text(
                text = evaluation.feedbackZh,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (evaluation.tipsZh.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Phrasing tips",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    evaluation.tipsZh.forEach { tip ->
                        Text(
                            text = "• $tip",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            ReferenceTranslationsSection(references = evaluation.referenceTranslations)
        }
    }
}

@Composable
private fun SelfCheckReferencesCard(references: List<String>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuizStatusBadge(label = "Self-check revealed", highlighted = true)
            ReferenceTranslationsSection(references = references)
        }
    }
}

@Composable
internal fun ReferenceTranslationsSection(
    references: List<String>,
    modifier: Modifier = Modifier,
) {
    if (references.isEmpty()) return
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Reference translations",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            references.forEachIndexed { index, ref ->
                Text(
                    text = "${index + 1}. $ref",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
