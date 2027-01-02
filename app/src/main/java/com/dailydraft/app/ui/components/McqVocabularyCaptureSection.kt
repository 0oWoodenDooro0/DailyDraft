package com.dailydraft.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.McqKeyVocabulary
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer

@Composable
internal fun McqVocabFeedbackBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Dismiss vocabulary feedback",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun McqVocabularyCaptureSection(
    question: McqQuestion,
    actions: McqVocabActions,
    modifier: Modifier = Modifier,
) {
    var showPicker by remember(question.index) { mutableStateOf(false) }
    val markedKeys =
        remember(question.unfamiliarWords) {
            question.unfamiliarWords
                .map { VocabularyWordNormalizer.normalizeKey(it) ?: it.lowercase() }
                .toSet()
        }
    val keyVocabKeys =
        remember(question.keyVocabulary) {
            question.keyVocabulary
                .mapNotNull { VocabularyWordNormalizer.normalizeKey(it.word) }
                .toSet()
        }
    val extraMarkedWords =
        remember(question.unfamiliarWords, keyVocabKeys) {
            question.unfamiliarWords
                .map { VocabularyWordNormalizer.normalizeKey(it) ?: it.lowercase() }
                .distinct()
                .filterNot { it in keyVocabKeys }
        }

    if (showPicker) {
        QuestionWordPickerSheet(
            question = question,
            bankedEntriesByKey = actions.bankedEntriesByKey,
            onConfirm = { chosen ->
                showPicker = false
                actions.onMarkWordsUnfamiliar(question.index, chosen)
            },
            onDismiss = { showPicker = false },
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VocabCaptureHeaderRow(onOpenPicker = { showPicker = true })
            if (question.keyVocabulary.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    question.keyVocabulary.forEach { vocab ->
                        val key = VocabularyWordNormalizer.normalizeKey(vocab.word) ?: vocab.word.lowercase()
                        KeyVocabToggleChip(
                            vocab = vocab,
                            isMarked = key in markedKeys,
                            onToggle = { actions.onToggleKeyVocab(question.index, vocab) },
                        )
                    }
                }
            }
            if (extraMarkedWords.isNotEmpty()) {
                ExtraMarkedWordsRow(
                    extraMarkedWords = extraMarkedWords,
                    bankedEntriesByKey = actions.bankedEntriesByKey,
                    onRemove = { wordKey -> actions.onToggleCustomWord(question.index, wordKey) },
                )
            }
        }
    }
}

@Composable
private fun VocabCaptureHeaderRow(onOpenPicker: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "重點單字與生字收錄",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(onClick = onOpenPicker) {
            Icon(
                imageVector = Icons.Outlined.Add,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = "挑選題目生字",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtraMarkedWordsRow(
    extraMarkedWords: List<String>,
    bankedEntriesByKey: Map<String, VocabularyEntry>,
    onRemove: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "已收錄的自訂生字",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            extraMarkedWords.forEach { wordKey ->
                ExtraMarkedWordChip(
                    wordKey = wordKey,
                    entry = bankedEntriesByKey[wordKey],
                    onRemove = { onRemove(wordKey) },
                )
            }
        }
    }
}

@Composable
private fun KeyVocabToggleChip(
    vocab: McqKeyVocabulary,
    isMarked: Boolean,
    onToggle: () -> Unit,
) {
    val containerColor =
        if (isMarked) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val borderColor =
        if (isMarked) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }
    val accentColor =
        if (isMarked) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = vocab.word,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (vocab.partOfSpeech.isNotBlank()) {
                        Text(
                            text = vocab.partOfSpeech,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (vocab.meaningZh.isNotBlank()) {
                    Text(
                        text = vocab.meaningZh,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isMarked) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkBorder,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = if (isMarked) "已收錄不熟" else "標記不熟",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = accentColor,
                )
            }
        }
    }
}

@Composable
private fun ExtraMarkedWordChip(
    wordKey: String,
    entry: VocabularyEntry?,
    onRemove: () -> Unit,
) {
    val label =
        when {
            entry == null -> wordKey
            entry.meaningZh.isNotBlank() -> "${entry.displayWord} · ${entry.meaningZh}"
            entry.lookupStatus == LookupStatus.PENDING -> "${entry.displayWord} · 待補釋義"
            else -> entry.displayWord
        }
    Surface(
        modifier = Modifier.clickable(onClick = onRemove),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.error,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
            )
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Remove $wordKey",
                modifier = Modifier.size(13.dp),
            )
        }
    }
}
