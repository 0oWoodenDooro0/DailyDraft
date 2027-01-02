package com.dailydraft.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.quiz.QuizHistoryStatsCalculator
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import com.dailydraft.app.domain.repository.DailyQuizRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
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
        private val selectedWindow = MutableStateFlow(TrendWindow.RECENT_7)
        private val _uiState = MutableStateFlow(HistoryUiState())
        val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(
                    dailyQuizRepository.observeAll(),
                    selectedWindow,
                ) { quizzes, window ->
                    val sorted = quizzes.sortedByDescending { it.dateKey }
                    val today = clock.instant().atZone(clock.zone).toLocalDate()
                    val stats = QuizHistoryStatsCalculator.calculate(sorted, today)
                    val weaknessTrend = WeaknessTrendCalculator.calculateTrend(sorted, window)
                    val quizWeaknessLabels =
                        sorted
                            .filter { it.isCompleted }
                            .associate { quiz ->
                                quiz.dateKey to WeaknessTrendCalculator.primaryWeaknessLabelsForQuiz(quiz)
                            }
                    HistoryUiState(
                        isLoading = false,
                        stats = stats,
                        quizzes = sorted,
                        selectedWindow = window,
                        weaknessTrend = weaknessTrend,
                        quizWeaknessLabels = quizWeaknessLabels,
                    )
                }.collect { _uiState.value = it }
            }
        }

        fun onSelectTrendWindow(window: TrendWindow) {
            selectedWindow.value = window
        }
    }
