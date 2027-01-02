package com.dailydraft.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import com.dailydraft.app.domain.repository.DailyQuizRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistoryDetailViewModel
    @Inject
    constructor(
        private val dailyQuizRepository: DailyQuizRepository,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(HistoryDetailUiState())
        val uiState: StateFlow<HistoryDetailUiState> = _uiState.asStateFlow()

        private var observedDateKey: String? = null
        private var observeJob: Job? = null

        fun load(dateKey: String) {
            if (observedDateKey == dateKey && observeJob?.isActive == true) return
            observedDateKey = dateKey
            observeJob?.cancel()
            _uiState.value =
                HistoryDetailUiState(
                    dateKey = dateKey,
                    loadState = HistoryDetailLoadState.Loading,
                )
            observeJob =
                viewModelScope.launch {
                    combine(
                        dailyQuizRepository.observeByDate(dateKey),
                        dailyQuizRepository.observeAll(),
                    ) { quiz, allQuizzes ->
                        quiz to allQuizzes
                    }.collect { (quiz, allQuizzes) ->
                        _uiState.value =
                            HistoryDetailUiState(
                                dateKey = dateKey,
                                loadState =
                                    if (quiz == null) {
                                        HistoryDetailLoadState.NotFound
                                    } else {
                                        val summary =
                                            if (quiz.isCompleted) {
                                                WeaknessTrendCalculator.calculateDailyResult(quiz, allQuizzes)
                                            } else {
                                                null
                                            }
                                        HistoryDetailLoadState.Ready(
                                            quiz = quiz,
                                            dailyResultSummary = summary,
                                        )
                                    },
                            )
                    }
                }
        }
    }
