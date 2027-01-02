package com.dailydraft.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.TrendWindow
import com.dailydraft.app.domain.quiz.AdaptiveDifficultyCalculator
import com.dailydraft.app.domain.quiz.QuizHistoryStatsCalculator
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import com.dailydraft.app.domain.repository.CategoryDifficultyRepository
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.repository.QuizSettingsRepository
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
        private val categoryDifficultyRepository: CategoryDifficultyRepository,
        private val quizSettingsRepository: QuizSettingsRepository,
        private val clock: Clock,
    ) : ViewModel() {
        private val selectedWindow = MutableStateFlow(TrendWindow.RECENT_7)
        private val _uiState = MutableStateFlow(HistoryUiState())
        val uiState: StateFlow<HistoryUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(
                    dailyQuizRepository.observeAll(),
                    categoryDifficultyRepository.observeAll(),
                    quizSettingsRepository.observeQuizSettings(),
                    selectedWindow,
                ) { quizzes, persistedDifficulties, settings, window ->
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
                    val difficultyStates =
                        persistedDifficulties.ifEmpty {
                            AdaptiveDifficultyCalculator.replayHistory(
                                allQuizzes = sorted,
                                targetBand = settings.targetBand,
                                updatedAt = clock.millis(),
                            )
                        }
                    val snapshot =
                        AdaptiveDifficultyCalculator.buildSnapshot(
                            states = difficultyStates,
                            allQuizzes = sorted,
                            targetBand = settings.targetBand,
                        )
                    HistoryUiState(
                        isLoading = false,
                        stats = stats,
                        quizzes = sorted,
                        selectedWindow = window,
                        weaknessTrend = weaknessTrend,
                        quizWeaknessLabels = quizWeaknessLabels,
                        categoryDifficultySnapshot = snapshot,
                    )
                }.collect { _uiState.value = it }
            }
        }

        fun onSelectTrendWindow(window: TrendWindow) {
            selectedWindow.value = window
        }
    }
