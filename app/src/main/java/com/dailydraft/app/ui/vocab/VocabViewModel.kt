package com.dailydraft.app.ui.vocab

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.MasteryStage
import com.dailydraft.app.domain.repository.VocabularyRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VocabViewModel
    @Inject
    constructor(
        private val vocabularyRepository: VocabularyRepository,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(VocabUiState())
        val uiState: StateFlow<VocabUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                vocabularyRepository.observeItems().collect { items ->
                    _uiState.update { current ->
                        current.copy(
                            allItems = items,
                            isLoading = false,
                        )
                    }
                }
            }
        }

        fun selectFilter(filter: VocabFilter) {
            _uiState.update { it.copy(selectedFilter = filter) }
        }

        fun updateStage(
            itemId: Long,
            stage: MasteryStage,
        ) {
            viewModelScope.launch {
                vocabularyRepository.updateStage(id = itemId, stage = stage)
            }
        }

        fun deleteItem(itemId: Long) {
            viewModelScope.launch {
                vocabularyRepository.deleteItem(id = itemId)
            }
        }
    }
