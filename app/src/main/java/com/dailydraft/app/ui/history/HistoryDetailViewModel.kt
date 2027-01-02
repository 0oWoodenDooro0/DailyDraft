package com.dailydraft.app.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.quiz.QuestionVocabularyCoordinator
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import com.dailydraft.app.domain.repository.DailyQuizRepository
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import com.dailydraft.app.ui.components.McqVocabActionHandler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistoryDetailViewModel
    @Inject
    constructor(
        private val dailyQuizRepository: DailyQuizRepository,
        questionVocabularyCoordinator: QuestionVocabularyCoordinator,
        private val vocabularyBankCoordinator: VocabularyBankCoordinator,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(HistoryDetailUiState())
        val uiState: StateFlow<HistoryDetailUiState> = _uiState.asStateFlow()

        private var latestAllQuizzes: List<DailyQuiz> = emptyList()
        private var observedDateKey: String? = null
        private var observeJob: Job? = null

        val vocabActions: McqVocabActionHandler =
            McqVocabActionHandler(
                scope = viewModelScope,
                questionVocabularyCoordinator = questionVocabularyCoordinator,
                currentDateKey = { observedDateKey },
                onQuizUpdated = { updated ->
                    _uiState.update { state ->
                        state.copy(
                            loadState =
                                HistoryDetailLoadState.Ready(
                                    quiz = updated,
                                    dailyResultSummary =
                                        if (updated.isCompleted) {
                                            WeaknessTrendCalculator.calculateDailyResult(updated, latestAllQuizzes)
                                        } else {
                                            null
                                        },
                                ),
                        )
                    }
                },
                onFeedback = { message ->
                    _uiState.update { state -> state.copy(vocabFeedbackMessage = message) }
                },
            )

        init {
            viewModelScope.launch {
                vocabularyBankCoordinator.observeAll().collect { entries ->
                    _uiState.update { state ->
                        state.copy(bankedEntriesByKey = entries.associateBy { it.normalizedWord })
                    }
                }
            }
        }

        fun load(dateKey: String) {
            if (observedDateKey == dateKey && observeJob?.isActive == true) return
            observedDateKey = dateKey
            observeJob?.cancel()
            _uiState.update {
                it.copy(
                    dateKey = dateKey,
                    loadState = HistoryDetailLoadState.Loading,
                    vocabFeedbackMessage = null,
                )
            }
            observeJob =
                viewModelScope.launch {
                    combine(
                        dailyQuizRepository.observeByDate(dateKey),
                        dailyQuizRepository.observeAll(),
                    ) { quiz, allQuizzes ->
                        quiz to allQuizzes
                    }.collect { (quiz, allQuizzes) ->
                        latestAllQuizzes = allQuizzes
                        _uiState.update { state ->
                            state.copy(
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
    }
