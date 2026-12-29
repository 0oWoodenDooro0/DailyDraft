package com.dailydraft.app.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.di.ApplicationScope
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.model.WritingMilestone
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.text.WordCounter
import com.dailydraft.app.domain.vocab.DailyPromptSelector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class EditorViewModel
    @Inject
    constructor(
        private val journalRepository: JournalRepository,
        private val vocabularyRepository: VocabularyRepository,
        private val clock: Clock,
        private val zoneId: ZoneId,
        @param:ApplicationScope private val applicationScope: CoroutineScope,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(EditorUiState(createdAtMillis = clock.millis()))
        val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

        private val swapIndex = MutableStateFlow(0)
        private val saveMutex = Mutex()
        private var debounceJob: Job? = null
        private var initialized: Boolean = false

        @Volatile
        private var lastPersistedBody: String = ""

        fun initialize(entryId: Long?) {
            if (initialized) return
            initialized = true
            observeDailyPrompt()
            if (entryId == null) {
                _uiState.update {
                    it.copy(
                        entryId = null,
                        createdAtMillis = clock.millis(),
                        isLoading = false,
                    )
                }
                return
            }
            viewModelScope.launch {
                val existing = journalRepository.getEntry(entryId)
                if (existing != null) {
                    val wordCount = WordCounter.count(existing.body)
                    lastPersistedBody = existing.body
                    _uiState.update {
                        it.copy(
                            entryId = existing.id,
                            body = existing.body,
                            wordCount = wordCount,
                            milestone = WritingMilestone.evaluate(wordCount),
                            reviewStatus = existing.reviewStatus,
                            createdAtMillis = existing.createdAt,
                            lastSavedAtMillis = existing.updatedAt,
                            saveState = SaveState.SAVED,
                            isLoading = false,
                            hasUnsavedChanges = false,
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            entryId = null,
                            createdAtMillis = clock.millis(),
                            isLoading = false,
                        )
                    }
                }
            }
        }

        fun swapDailyPrompt() {
            swapIndex.update { it + 1 }
        }

        private fun observeDailyPrompt() {
            viewModelScope.launch {
                combine(
                    vocabularyRepository.observeItems(),
                    swapIndex,
                ) { items, currentSwap ->
                    val today = Instant.ofEpochMilli(clock.millis()).atZone(zoneId).toLocalDate()
                    val eligibleCount = items.count { it.stage != MasteryStage.MASTERED }
                    val promptItems =
                        DailyPromptSelector.select(
                            items = items,
                            date = today,
                            swapIndex = currentSwap,
                        )
                    promptItems to (eligibleCount > DailyPromptSelector.DEFAULT_PROMPT_LIMIT)
                }.collect { (promptItems, canSwap) ->
                    _uiState.update {
                        it.copy(
                            dailyPromptItems = promptItems,
                            canSwapDailyPrompt = canSwap,
                        )
                    }
                }
            }
        }

        fun onBodyChanged(newBody: String) {
            val wordCount = WordCounter.count(newBody)
            val hasChanges =
                newBody != lastPersistedBody &&
                    !(_uiState.value.entryId == null && WordCounter.isBlankDraft(newBody))
            _uiState.update {
                it.copy(
                    body = newBody,
                    wordCount = wordCount,
                    milestone = WritingMilestone.evaluate(wordCount),
                    hasUnsavedChanges = hasChanges,
                    saveState = if (hasChanges) SaveState.IDLE else it.saveState,
                )
            }
            debounceJob?.cancel()
            debounceJob =
                viewModelScope.launch {
                    delay(AUTO_SAVE_DEBOUNCE_MS)
                    persistIfNeeded()
                }
        }

        fun flushPendingSave() {
            debounceJob?.cancel()
            applicationScope.launch {
                persistIfNeeded()
            }
        }

        override fun onCleared() {
            flushPendingSave()
            super.onCleared()
        }

        suspend fun flushAndGetEntryId(): Long? {
            debounceJob?.cancel()
            persistIfNeeded()
            return _uiState.value.entryId
        }

        private suspend fun persistIfNeeded() {
            saveMutex.withLock {
                val snapshot = _uiState.value
                val currentEntryId = snapshot.entryId
                val currentBody = snapshot.body

                if (currentEntryId == null && WordCounter.isBlankDraft(currentBody)) {
                    _uiState.update { it.copy(hasUnsavedChanges = false, saveState = SaveState.IDLE) }
                    return
                }
                if (currentBody == lastPersistedBody && currentEntryId != null) {
                    return
                }

                _uiState.update { it.copy(saveState = SaveState.SAVING) }
                val saved =
                    journalRepository.saveDraft(
                        entryId = currentEntryId,
                        body = currentBody,
                        nowMillis = clock.millis(),
                    )
                if (saved != null) {
                    lastPersistedBody = saved.body
                    val latestBody = _uiState.value.body
                    val stillDirty = latestBody != lastPersistedBody
                    _uiState.update {
                        it.copy(
                            entryId = saved.id,
                            lastSavedAtMillis = saved.updatedAt,
                            hasUnsavedChanges = stillDirty,
                            saveState = if (stillDirty) SaveState.IDLE else SaveState.SAVED,
                        )
                    }
                } else {
                    _uiState.update { it.copy(saveState = SaveState.IDLE, hasUnsavedChanges = false) }
                }
            }
        }

        companion object {
            const val AUTO_SAVE_DEBOUNCE_MS: Long = 600L
        }
    }
