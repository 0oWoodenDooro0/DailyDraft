package com.dailydraft.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.quiz.QuizHistoryStatsCalculator
import com.dailydraft.app.domain.repository.DailyQuizRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel
    @Inject
    constructor(
        private val dailyQuizRepository: DailyQuizRepository,
        private val clock: Clock,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(HistoryUiState())
        val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                dailyQuizRepository.observeAll().collect { quizzes ->
                    val sorted = quizzes.sortedByDescending { it.dateKey }
                    val today = clock.instant().atZone(clock.zone).toLocalDate()
                    val stats = QuizHistoryStatsCalculator.calculate(sorted, today)
                    _uiState.value =
                        HistoryUiState(
                            isLoading = false,
                            stats = stats,
                            quizzes = sorted,
                        )
                }
            }
        }
    }
