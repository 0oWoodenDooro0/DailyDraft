package com.dailydraft.app.ui.vocab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.FlashcardRating
import com.dailydraft.app.domain.model.LookupStatus
import com.dailydraft.app.domain.model.VocabularyCaptureInput
import com.dailydraft.app.domain.model.VocabularyEntry
import com.dailydraft.app.domain.model.VocabularyFilter
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import com.dailydraft.app.domain.vocab.VocabularyEnrichmentResult
import com.dailydraft.app.domain.vocab.VocabularyReviewScheduler
import com.dailydraft.app.domain.vocab.VocabularyWriteResult
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VocabViewModel
    @Inject
    constructor(
        private val vocabularyBankCoordinator: VocabularyBankCoordinator,
    ) : ViewModel() {
        private val searchQuery = MutableStateFlow("")
        private val selectedFilter = MutableStateFlow(VocabularyFilter.ALL)
        private val _uiState = MutableStateFlow(VocabUiState(todayDateKey = vocabularyBankCoordinator.todayDateKey()))
        val uiState: StateFlow<VocabUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(
                    vocabularyBankCoordinator.observeAll(),
                    searchQuery,
                    selectedFilter,
                ) { entries, query, filter ->
                    val todayKey = vocabularyBankCoordinator.todayDateKey()
                    Triple(entries, query, filter) to todayKey
                }.collect { (payload, todayKey) ->
                    val (entries, query, filter) = payload
                    val summary = VocabularyReviewScheduler.summarize(entries, todayKey)
                    val filtered = VocabularyReviewScheduler.filterAndSearch(entries, filter, query, todayKey)
                    _uiState.update { current ->
                        current.copy(
                            isLoading = false,
                            todayDateKey = todayKey,
                            allEntries = entries,
                            filteredEntries = filtered,
                            summary = summary,
                            searchQuery = query,
                            selectedFilter = filter,
                        )
                    }
                }
            }
        }

        fun onSearchQueryChanged(query: String) {
            searchQuery.value = query
        }

        fun onSelectFilter(filter: VocabularyFilter) {
            selectedFilter.value = filter
        }

        fun onOpenEditor(entry: VocabularyEntry? = null) {
            val dialog =
                if (entry == null) {
                    VocabEditorDialogState()
                } else {
                    VocabEditorDialogState(
                        editingNormalizedWord = entry.normalizedWord,
                        word = entry.displayWord,
                        partOfSpeech = entry.partOfSpeech,
                        meaningZh = entry.meaningZh,
                        collocationOrExample = entry.collocationOrExample,
                        sourceContextSentence = entry.sourceContextSentence.orEmpty(),
                    )
                }
            _uiState.update { it.copy(editorDialog = dialog) }
        }

        fun onUpdateEditor(updated: VocabEditorDialogState) {
            _uiState.update { it.copy(editorDialog = updated.copy(errorMessage = null)) }
        }

        fun onDismissEditor() {
            _uiState.update { it.copy(editorDialog = null) }
        }

        fun onSaveEditor() {
            val dialog = _uiState.value.editorDialog ?: return
            if (dialog.isSaving) return
            _uiState.update { it.copy(editorDialog = dialog.copy(isSaving = true, errorMessage = null)) }
            viewModelScope.launch {
                val input =
                    VocabularyCaptureInput(
                        word = dialog.word,
                        partOfSpeech = dialog.partOfSpeech,
                        meaningZh = dialog.meaningZh,
                        collocationOrExample = dialog.collocationOrExample,
                        sourceContextSentence = dialog.sourceContextSentence.ifBlank { null },
                    )
                when (
                    val result =
                        vocabularyBankCoordinator.saveManualEntry(
                            input = input,
                            editingNormalizedWord = dialog.editingNormalizedWord,
                        )
                ) {
                    VocabularyWriteResult.InvalidWord -> {
                        _uiState.update {
                            it.copy(
                                editorDialog =
                                    dialog.copy(
                                        isSaving = false,
                                        errorMessage = "Please enter a valid English word or phrase.",
                                    ),
                            )
                        }
                    }

                    is VocabularyWriteResult.DuplicateWord -> {
                        val existingWord = result.existing.displayWord
                        _uiState.update {
                            it.copy(
                                editorDialog =
                                    dialog.copy(
                                        isSaving = false,
                                        errorMessage = "\"$existingWord\" already exists in your bank.",
                                    ),
                            )
                        }
                    }

                    is VocabularyWriteResult.Saved -> {
                        val message =
                            when {
                                dialog.isEditing -> {
                                    "Updated \"${result.entry.displayWord}\"."
                                }

                                result.wasExisting -> {
                                    "Merged with \"${result.entry.displayWord}\" and scheduled for review."
                                }

                                result.entry.lookupStatus == LookupStatus.PENDING -> {
                                    "Saved \"${result.entry.displayWord}\" (待補釋義)."
                                }

                                else -> {
                                    "Added \"${result.entry.displayWord}\"."
                                }
                            }
                        _uiState.update { it.copy(editorDialog = null, feedbackMessage = message) }
                    }
                }
            }
        }

        fun onRequestDelete(entry: VocabularyEntry?) {
            _uiState.update { it.copy(pendingDeleteEntry = entry) }
        }

        fun onConfirmDelete() {
            val target = _uiState.value.pendingDeleteEntry ?: return
            _uiState.update { it.copy(pendingDeleteEntry = null) }
            viewModelScope.launch {
                vocabularyBankCoordinator.deleteEntry(target.normalizedWord)
                _uiState.update { it.copy(feedbackMessage = "Deleted \"${target.displayWord}\".") }
            }
        }

        fun onStartFlashcardReview() {
            val state = _uiState.value
            val todayKey = state.todayDateKey.ifEmpty { vocabularyBankCoordinator.todayDateKey() }
            val dueDeck =
                VocabularyReviewScheduler.selectFlashcardDeck(
                    entries = state.allEntries,
                    todayDateKey = todayKey,
                    includePracticeFallback = false,
                )
            val deck =
                dueDeck.ifEmpty {
                    VocabularyReviewScheduler.selectFlashcardDeck(
                        entries = state.allEntries,
                        todayDateKey = todayKey,
                        includePracticeFallback = true,
                    )
                }
            if (deck.isEmpty()) {
                _uiState.update { it.copy(feedbackMessage = "No words available to review yet.") }
                return
            }
            _uiState.update {
                it.copy(
                    flashcardSession =
                        FlashcardSessionState(
                            queue = deck,
                            isPracticeMode = dueDeck.isEmpty(),
                        ),
                )
            }
        }

        fun onRevealFlashcard() {
            _uiState.update { state ->
                val session = state.flashcardSession ?: return@update state
                if (session.isCompleted) return@update state
                state.copy(flashcardSession = session.copy(isRevealed = true))
            }
        }

        fun onRateFlashcard(rating: FlashcardRating) {
            val session = _uiState.value.flashcardSession ?: return
            val currentEntry = session.currentEntry ?: return
            if (session.isSubmitting) return
            _uiState.update { it.copy(flashcardSession = session.copy(isSubmitting = true)) }
            viewModelScope.launch {
                vocabularyBankCoordinator.submitFlashcardReview(currentEntry.normalizedWord, rating)
                _uiState.update { state ->
                    val active = state.flashcardSession ?: return@update state
                    state.copy(
                        flashcardSession =
                            active.copy(
                                currentIndex = active.currentIndex + 1,
                                isRevealed = false,
                                isSubmitting = false,
                                againCount = active.againCount + if (rating == FlashcardRating.AGAIN) 1 else 0,
                                hardCount = active.hardCount + if (rating == FlashcardRating.HARD) 1 else 0,
                                goodCount = active.goodCount + if (rating == FlashcardRating.GOOD) 1 else 0,
                            ),
                    )
                }
            }
        }

        fun onExitFlashcardReview() {
            _uiState.update { it.copy(flashcardSession = null) }
        }

        fun onEnrichPendingLookups() {
            if (_uiState.value.isEnrichingPending) return
            _uiState.update { it.copy(isEnrichingPending = true) }
            viewModelScope.launch {
                val message =
                    when (val result = vocabularyBankCoordinator.enrichPendingLookups()) {
                        is VocabularyEnrichmentResult.Completed -> {
                            when {
                                result.remainingPendingCount == 0 -> {
                                    "已補齊 ${result.enrichedCount} 筆待查釋義。"
                                }

                                result.enrichedCount > 0 -> {
                                    "已補齊 ${result.enrichedCount}/${result.requestedCount} 筆釋義，" +
                                        "仍有 ${result.remainingPendingCount} 筆待查。"
                                }

                                else -> {
                                    "未能補齊釋義，仍有 ${result.remainingPendingCount} 筆待查。"
                                }
                            }
                        }

                        VocabularyEnrichmentResult.NothingPending -> {
                            "沒有待補查的單字。"
                        }

                        VocabularyEnrichmentResult.MissingApiKey -> {
                            "請先在設定中輸入 Gemini API 金鑰再補齊釋義。"
                        }

                        is VocabularyEnrichmentResult.Failed -> {
                            "補齊釋義失敗：${result.error.userMessage}"
                        }
                    }
                _uiState.update { it.copy(isEnrichingPending = false, feedbackMessage = message) }
            }
        }

        fun onDismissFeedback() {
            _uiState.update { it.copy(feedbackMessage = null) }
        }
    }
