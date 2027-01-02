package com.dailydraft.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.McqQuestion
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.vocab.QuestionWordTokenizer
import com.dailydraft.app.domain.vocab.VocabularyWordNormalizer

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun QuestionWordPickerSheet(
    question: McqQuestion,
    bankedEntriesByKey: Map<String, VocabularyEntry>,
    onConfirm: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val candidates =
        remember(question.index, question.passage, question.stem, question.options) {
            QuestionWordTokenizer.extractCandidates(question)
        }
    val alreadyMarkedKeys =
        remember(question.unfamiliarWords) {
            question.unfamiliarWords
                .map { VocabularyWordNormalizer.normalizeKey(it) ?: it.lowercase() }
                .toSet()
        }
    val selectedKeys = remember(question.index) { mutableStateListOf<String>() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PickerSheetHeader()
            PickerSheetBody(
                candidates = candidates,
                alreadyMarkedKeys = alreadyMarkedKeys,
                bankedEntriesByKey = bankedEntriesByKey,
                selectedKeys = selectedKeys,
            )
            PickerSheetActions(
                selectedCount = selectedKeys.size,
                onDismiss = onDismiss,
                onConfirm = {
                    val chosen =
                        candidates.filter { word ->
                            val key = VocabularyWordNormalizer.normalizeKey(word) ?: word.lowercase()
                            key in selectedKeys
                        }
                    onConfirm(chosen)
                },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PickerSheetBody(
    candidates: List<String>,
    alreadyMarkedKeys: Set<String>,
    bankedEntriesByKey: Map<String, VocabularyEntry>,
    selectedKeys: MutableList<String>,
) {
    if (candidates.isEmpty()) {
        Text(
            text = "此題目前沒有可挑選的英文候選單字。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }
    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp)
                .verticalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        candidates.forEach { word ->
            val key = VocabularyWordNormalizer.normalizeKey(word) ?: word.lowercase()
            val isAlreadyMarked = key in alreadyMarkedKeys
            val isSelected = key in selectedKeys
            CandidateTokenChip(
                word = word,
                isAlreadyMarked = isAlreadyMarked,
                bankEntry = bankedEntriesByKey[key],
                isSelected = isSelected,
                onToggle = {
                    if (!isAlreadyMarked) {
                        if (isSelected) selectedKeys.remove(key) else selectedKeys.add(key)
                    }
                },
            )
        }
    }
}

@Composable
private fun PickerSheetHeader() {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "挑選題目生字",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "點選不熟單字可一次加入單字庫；離線時會先儲存並標記待補釋義。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CandidateTokenChip(
    word: String,
    isAlreadyMarked: Boolean,
    bankEntry: VocabularyEntry?,
    isSelected: Boolean,
    onToggle: () -> Unit,
) {
    val style = resolveCandidateTokenStyle(isAlreadyMarked, isSelected, bankEntry)
    Surface(
        modifier = Modifier.clickable(enabled = !isAlreadyMarked, onClick = onToggle),
        color = style.containerColor,
        contentColor = style.contentColor,
        border = BorderStroke(1.dp, style.borderColor),
        shape = MaterialTheme.shapes.small,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (style.showCheck) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = "$word${style.statusSuffix}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (style.showCheck) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

private data class CandidateTokenStyle(
    val containerColor: Color,
    val contentColor: Color,
    val borderColor: Color,
    val statusSuffix: String,
    val showCheck: Boolean,
)

@Composable
private fun resolveCandidateTokenStyle(
    isAlreadyMarked: Boolean,
    isSelected: Boolean,
    bankEntry: VocabularyEntry?,
): CandidateTokenStyle {
    val colors = MaterialTheme.colorScheme
    return when {
        isAlreadyMarked -> {
            CandidateTokenStyle(
                containerColor = colors.errorContainer,
                contentColor = colors.error,
                borderColor = colors.error,
                statusSuffix = " · 已標記",
                showCheck = true,
            )
        }

        isSelected -> {
            CandidateTokenStyle(
                containerColor = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
                borderColor = colors.primary,
                statusSuffix = "",
                showCheck = true,
            )
        }

        bankEntry != null -> {
            val suffix = if (bankEntry.lookupStatus == LookupStatus.PENDING) " · 待補" else " · 單字庫"
            CandidateTokenStyle(
                containerColor = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
                borderColor = colors.secondary,
                statusSuffix = suffix,
                showCheck = false,
            )
        }

        else -> {
            CandidateTokenStyle(
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
                borderColor = colors.outlineVariant,
                statusSuffix = "",
                showCheck = false,
            )
        }
    }
}

@Composable
private fun PickerSheetActions(
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        ) {
            Text(text = "取消")
        }
        Button(
            onClick = onConfirm,
            enabled = selectedCount > 0,
            modifier = Modifier.weight(1f),
        ) {
            Text(text = if (selectedCount > 0) "加入 $selectedCount 個不熟單字" else "加入不熟單字")
        }
    }
}
