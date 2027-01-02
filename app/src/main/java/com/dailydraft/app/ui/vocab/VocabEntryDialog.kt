package com.dailydraft.app.ui.vocab

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailydraft.app.domain.model.VocabularyEntry

@Composable
internal fun VocabEntryEditorDialog(
    state: VocabEditorDialogState,
    onUpdate: (VocabEditorDialogState) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (state.isEditing) "Edit Vocabulary Entry" else "Add Vocabulary Entry",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.word,
                    onValueChange = { onUpdate(state.copy(word = it)) },
                    label = { Text("Word or phrase") },
                    singleLine = true,
                    isError = state.errorMessage != null,
                    supportingText = state.errorMessage?.let { message -> { Text(message) } },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.partOfSpeech,
                    onValueChange = { onUpdate(state.copy(partOfSpeech = it)) },
                    label = { Text("Part of speech (optional)") },
                    placeholder = { Text("e.g. v., n., adj.") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.meaningZh,
                    onValueChange = { onUpdate(state.copy(meaningZh = it)) },
                    label = { Text("Traditional Chinese meaning") },
                    supportingText = {
                        Text("Leave blank offline to save as 待補釋義.")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.collocationOrExample,
                    onValueChange = { onUpdate(state.copy(collocationOrExample = it)) },
                    label = { Text("Collocation or example (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = state.sourceContextSentence,
                    onValueChange = { onUpdate(state.copy(sourceContextSentence = it)) },
                    label = { Text("Context sentence (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !state.isSaving) {
                Text(if (state.isEditing) "Save" else "Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !state.isSaving) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun VocabDeleteConfirmDialog(
    entry: VocabularyEntry,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete \"${entry.displayWord}\"?") },
        text = { Text("This removes the word and its review schedule from your Vocabulary Bank.") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
