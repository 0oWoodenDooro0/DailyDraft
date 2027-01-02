package com.dailydraft.app.ui.vocab

import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.model.VocabularyFilter
import com.dailydraft.app.domain.model.VocabularySummary

data class FlashcardSessionState(
    val queue: List<VocabularyEntry>,
    val currentIndex: Int = 0,
    val isRevealed: Boolean = false,
    val isPracticeMode: Boolean = false,
    val againCount: Int = 0,
    val hardCount: Int = 0,
    val goodCount: Int = 0,
    val isSubmitting: Boolean = false,
) {
    val currentEntry: VocabularyEntry?
        get() = queue.getOrNull(currentIndex)

    val totalCount: Int
        get() = queue.size

    val reviewedCount: Int
        get() = againCount + hardCount + goodCount

    val isCompleted: Boolean
        get() = queue.isNotEmpty() && currentIndex >= queue.size
}

data class VocabEditorDialogState(
    val editingNormalizedWord: String? = null,
    val word: String = "",
    val partOfSpeech: String = "",
    val meaningZh: String = "",
    val collocationOrExample: String = "",
    val sourceContextSentence: String = "",
    val errorMessage: String? = null,
    val isSaving: Boolean = false,
) {
    val isEditing: Boolean
        get() = editingNormalizedWord != null
}

data class VocabUiState(
    val isLoading: Boolean = true,
    val todayDateKey: String = "",
    val allEntries: List<VocabularyEntry> = emptyList(),
    val filteredEntries: List<VocabularyEntry> = emptyList(),
    val summary: VocabularySummary = EMPTY_SUMMARY,
    val searchQuery: String = "",
    val selectedFilter: VocabularyFilter = VocabularyFilter.ALL,
    val editorDialog: VocabEditorDialogState? = null,
    val pendingDeleteEntry: VocabularyEntry? = null,
    val flashcardSession: FlashcardSessionState? = null,
    val isEnrichingPending: Boolean = false,
    val feedbackMessage: String? = null,
) {
    companion object {
        val EMPTY_SUMMARY =
            VocabularySummary(
                totalCount = 0,
                dueCount = 0,
                pendingLookupCount = 0,
                unfamiliarCount = 0,
                learningCount = 0,
                masteredCount = 0,
                practiceCandidateCount = 0,
            )
    }
}
