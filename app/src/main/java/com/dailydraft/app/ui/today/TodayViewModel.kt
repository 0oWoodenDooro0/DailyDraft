package com.dailydraft.app.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.CategoryDifficulty
import com.dailydraft.app.domain.model.DailyQuiz
import com.dailydraft.app.domain.model.DailyResultSummary
import com.dailydraft.app.domain.model.QuizAiError
import com.dailydraft.app.domain.quiz.AdaptiveDifficultyCalculator
import com.dailydraft.app.domain.quiz.CategoryDifficultyCoordinator
import com.dailydraft.app.domain.quiz.DailyQuizCoordinator
import com.dailydraft.app.domain.quiz.DailyQuizLoadResult
import com.dailydraft.app.domain.quiz.QuestionVocabularyCoordinator
import com.dailydraft.app.domain.quiz.TranslationSubmitResult
import com.dailydraft.app.domain.quiz.WeaknessTrendCalculator
import com.dailydraft.app.domain.repository.QuizSettingsRepository
import com.dailydraft.app.domain.vocab.VocabularyBankCoordinator
import com.dailydraft.app.ui.components.McqVocabActionHandler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import javax.inject.Inject

@HiltViewModel
class TodayViewModel
    @Inject
    constructor(
        private val coordinator: DailyQuizCoordinator,
        private val categoryDifficultyCoordinator: CategoryDifficultyCoordinator,
        questionVocabularyCoordinator: QuestionVocabularyCoordinator,
        private val vocabularyBankCoordinator: VocabularyBankCoordinator,
        private val quizSettingsRepository: QuizSettingsRepository,
        clock: Clock,
    ) : ViewModel() {
        private val initialDateKey =
            clock
                .instant()
                .atZone(clock.zone)
                .toLocalDate()
                .toString()

        private val _uiState =
            MutableStateFlow(
                TodayUiState(
                    dateKey = initialDateKey,
                    targetBand = quizSettingsRepository.getQuizSettings().targetBand,
                    loadState = TodayLoadState.Loading,
                ),
            )
        val uiState: StateFlow<TodayUiState> = _uiState.asStateFlow()

        val vocabActions: McqVocabActionHandler =
            McqVocabActionHandler(
                scope = viewModelScope,
                questionVocabularyCoordinator = questionVocabularyCoordinator,
                currentDateKey = { _uiState.value.quiz?.dateKey },
                onQuizUpdated = { updated ->
                    _uiState.update { state ->
                        state.copy(
                            loadState = TodayLoadState.Ready(updated),
                            dailyResultSummary = computeDailySummary(updated, latestAllQuizzes),
                        )
                    }
                },
                onFeedback = { message ->
                    _uiState.update { state -> state.copy(vocabFeedbackMessage = message) }
                },
            )

        private var draftSaveJob: Job? = null
        private var isDraftDirty = false
        private var hasAppliedInitialQuiz = false
        private var loadJob: Job? = null
        private var latestAllQuizzes: List<DailyQuiz> = emptyList()
        private var latestDifficulties: List<CategoryDifficulty> = emptyList()

        init {
            viewModelScope.launch {
                quizSettingsRepository.observeQuizSettings().collect { settings ->
                    _uiState.update { state ->
                        state.copy(
                            targetBand = settings.targetBand,
                            categoryDifficultySnapshot =
                                AdaptiveDifficultyCalculator.buildSnapshot(
                                    states = latestDifficulties,
                                    allQuizzes = latestAllQuizzes,
                                    targetBand = settings.targetBand,
                                ),
                        )
                    }
                }
            }
            viewModelScope.launch {
                categoryDifficultyCoordinator.observeAll().collect { difficulties ->
                    latestDifficulties = difficulties
                    _uiState.update { state ->
                        state.copy(
                            categoryDifficultySnapshot =
                                AdaptiveDifficultyCalculator.buildSnapshot(
                                    states = difficulties,
                                    allQuizzes = latestAllQuizzes,
                                    targetBand = state.targetBand,
                                ),
                        )
                    }
                }
            }
            viewModelScope.launch {
                coordinator.observeAllQuizzes().collect { allQuizzes ->
                    latestAllQuizzes = allQuizzes
                    _uiState.update { state ->
                        state.copy(
                            dailyResultSummary = computeDailySummary(state.quiz, allQuizzes),
                            categoryDifficultySnapshot =
                                AdaptiveDifficultyCalculator.buildSnapshot(
                                    states = latestDifficulties,
                                    allQuizzes = allQuizzes,
                                    targetBand = state.targetBand,
                                ),
                        )
                    }
                }
            }
            viewModelScope.launch {
                coordinator.observeTodayQuiz().collect { quiz ->
                    if (quiz != null) {
                        val isInitialCompleted = !hasAppliedInitialQuiz && quiz.isCompleted
                        hasAppliedInitialQuiz = true
                        _uiState.update { state ->
                            state.copy(
                                dateKey = quiz.dateKey,
                                loadState = TodayLoadState.Ready(quiz),
                                dailyResultSummary = computeDailySummary(quiz, latestAllQuizzes),
                                translationDraft = if (isDraftDirty) state.translationDraft else quiz.translationAnswer,
                                isShowingSummary = if (isInitialCompleted) true else state.isShowingSummary,
                            )
                        }
                    }
                }
            }
            viewModelScope.launch {
                vocabularyBankCoordinator.observeAll().collect { entries ->
                    _uiState.update { state ->
                        state.copy(bankedEntriesByKey = entries.associateBy { it.normalizedWord })
                    }
                }
            }
            onRetryLoad()
        }

        fun onRefreshApiKeyState() {
            val currentLoadState = _uiState.value.loadState
            if (currentLoadState is TodayLoadState.MissingApiKey && coordinator.hasApiKey()) {
                onRetryLoad()
            }
        }

        fun onRetryLoad() {
            if (loadJob?.isActive == true) return
            loadJob =
                viewModelScope.launch {
                    _uiState.update {
                        it.copy(
                            loadState = TodayLoadState.Loading,
                            actionErrorMessage = null,
                        )
                    }
                    when (val result = coordinator.ensureTodayQuizLoaded()) {
                        is DailyQuizLoadResult.Ready -> {
                            val isInitialCompleted = !hasAppliedInitialQuiz && result.quiz.isCompleted
                            hasAppliedInitialQuiz = true
                            _uiState.update { state ->
                                applyReadyQuiz(
                                    state = state,
                                    quiz = result.quiz,
                                    allQuizzes = latestAllQuizzes,
                                    setSummary = isInitialCompleted,
                                    keepDraft = isDraftDirty,
                                )
                            }
                        }

                        DailyQuizLoadResult.MissingApiKey -> {
                            _uiState.update { it.copy(loadState = TodayLoadState.MissingApiKey) }
                        }

                        is DailyQuizLoadResult.AlreadyCompleted -> {
                            _uiState.update { state ->
                                applyReadyQuiz(
                                    state = state,
                                    quiz = result.quiz,
                                    allQuizzes = latestAllQuizzes,
                                    setSummary = true,
                                    keepDraft = isDraftDirty,
                                )
                            }
                        }

                        is DailyQuizLoadResult.Error -> {
                            _uiState.update {
                                it.copy(
                                    loadState =
                                        TodayLoadState.Error(
                                            message = result.error.userMessage,
                                            isTransient = result.error.isTransient,
                                        ),
                                )
                            }
                        }
                    }
                }
        }

        fun onSelectOption(
            questionIndex: Int,
            optionIndex: Int,
        ) {
            val quiz = _uiState.value.quiz ?: return
            val question = quiz.questions.firstOrNull { it.index == questionIndex } ?: return
            if (question.isAnswered) return
            viewModelScope.launch {
                val updated = coordinator.answerMcq(quiz.dateKey, questionIndex, optionIndex)
                if (updated != null) {
                    _uiState.update { state ->
                        state.copy(
                            loadState = TodayLoadState.Ready(updated),
                            dailyResultSummary = computeDailySummary(updated, latestAllQuizzes),
                            actionErrorMessage = null,
                        )
                    }
                }
            }
        }

        fun onNavigateStep(stepIndex: Int) {
            val maxStep = _uiState.value.translationStepIndex
            val clamped = stepIndex.coerceIn(0, maxStep)
            _uiState.update { it.copy(currentStepIndex = clamped, isShowingSummary = false) }
        }

        fun onNextStep() {
            onNavigateStep(_uiState.value.currentStepIndex + 1)
        }

        fun onPreviousStep() {
            onNavigateStep(_uiState.value.currentStepIndex - 1)
        }

        fun onToggleSummary(showSummary: Boolean) {
            _uiState.update { it.copy(isShowingSummary = showSummary) }
        }

        fun onTranslationDraftChanged(text: String) {
            val activeDateKey = _uiState.value.quiz?.dateKey
            isDraftDirty = true
            _uiState.update {
                it.copy(
                    translationDraft = text,
                    translationErrorMessage = null,
                )
            }
            if (activeDateKey == null) return
            draftSaveJob?.cancel()
            draftSaveJob =
                viewModelScope.launch {
                    delay(DRAFT_SAVE_DEBOUNCE_MS)
                    coordinator.updateTranslationDraft(activeDateKey, text)
                    isDraftDirty = false
                }
        }

        fun onSubmitTranslation() {
            val state = _uiState.value
            val quiz = state.quiz ?: return
            if (state.isEvaluatingTranslation) return
            draftSaveJob?.cancel()
            if (state.translationDraft.isBlank()) {
                _uiState.update {
                    it.copy(translationErrorMessage = BLANK_TRANSLATION_MESSAGE)
                }
                return
            }
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        isEvaluatingTranslation = true,
                        translationErrorMessage = null,
                        actionErrorMessage = null,
                    )
                }
                val result = coordinator.submitTranslationForEvaluation(quiz.dateKey, state.translationDraft)
                _uiState.update { current ->
                    applyTranslationSubmitResult(current, result, latestAllQuizzes)
                }
                if (result is TranslationSubmitResult.Success) {
                    isDraftDirty = false
                }
            }
        }

        fun onRevealSelfCheck() {
            val state = _uiState.value
            val quiz = state.quiz ?: return
            draftSaveJob?.cancel()
            viewModelScope.launch {
                val updated = coordinator.revealSelfCheck(quiz.dateKey, state.translationDraft)
                if (updated != null) {
                    isDraftDirty = false
                    _uiState.update { current ->
                        current.copy(
                            loadState = TodayLoadState.Ready(updated),
                            dailyResultSummary = computeDailySummary(updated, latestAllQuizzes),
                            translationDraft = updated.translationAnswer,
                            translationErrorMessage = null,
                            actionErrorMessage = null,
                        )
                    }
                }
            }
        }

        fun onRegenerateQuiz() {
            val state = _uiState.value
            val quiz = state.quiz ?: return
            if (quiz.isCompleted || state.isRegenerating || state.isEvaluatingTranslation) return
            if (state.hasProgress) {
                _uiState.update { it.copy(showRegenerateConfirmDialog = true) }
            } else {
                onConfirmRegenerate()
            }
        }

        fun onConfirmRegenerate() {
            val state = _uiState.value
            val quiz = state.quiz ?: return
            if (quiz.isCompleted || state.isRegenerating || state.isEvaluatingTranslation) {
                _uiState.update { it.copy(showRegenerateConfirmDialog = false) }
                return
            }
            draftSaveJob?.cancel()
            viewModelScope.launch {
                _uiState.update {
                    it.copy(
                        showRegenerateConfirmDialog = false,
                        isRegenerating = true,
                        actionErrorMessage = null,
                        translationErrorMessage = null,
                    )
                }
                val result = coordinator.regenerateTodayQuiz()
                if (result is DailyQuizLoadResult.Ready) {
                    isDraftDirty = false
                }
                _uiState.update { current -> applyRegenerateResult(current, result, latestAllQuizzes) }
            }
        }

        fun onDismissRegenerateDialog() {
            _uiState.update { it.copy(showRegenerateConfirmDialog = false) }
        }

        fun onDismissError() {
            _uiState.update {
                it.copy(
                    actionErrorMessage = null,
                    translationErrorMessage = null,
                )
            }
        }

        fun flushPendingDraft() {
            if (!isDraftDirty) return
            val quiz = _uiState.value.quiz ?: return
            val draft = _uiState.value.translationDraft
            draftSaveJob?.cancel()
            viewModelScope.launch {
                coordinator.updateTranslationDraft(quiz.dateKey, draft)
                isDraftDirty = false
            }
        }

        companion object {
            private const val DRAFT_SAVE_DEBOUNCE_MS = 300L
        }
    }

private const val BLANK_TRANSLATION_MESSAGE =
    "Please write your English translation before checking with AI."

private fun computeDailySummary(
    quiz: DailyQuiz?,
    allQuizzes: List<DailyQuiz>,
): DailyResultSummary? =
    if (quiz?.isCompleted == true) {
        WeaknessTrendCalculator.calculateDailyResult(quiz, allQuizzes)
    } else {
        null
    }

private fun applyReadyQuiz(
    state: TodayUiState,
    quiz: DailyQuiz,
    allQuizzes: List<DailyQuiz>,
    setSummary: Boolean,
    keepDraft: Boolean,
): TodayUiState =
    state.copy(
        dateKey = quiz.dateKey,
        loadState = TodayLoadState.Ready(quiz),
        dailyResultSummary = computeDailySummary(quiz, allQuizzes),
        translationDraft = if (keepDraft) state.translationDraft else quiz.translationAnswer,
        isShowingSummary = if (setSummary) true else state.isShowingSummary,
        actionErrorMessage = null,
    )

private fun applyTranslationSubmitResult(
    state: TodayUiState,
    result: TranslationSubmitResult,
    allQuizzes: List<DailyQuiz>,
): TodayUiState =
    when (result) {
        is TranslationSubmitResult.Success -> {
            state.copy(
                loadState = TodayLoadState.Ready(result.quiz),
                dailyResultSummary = computeDailySummary(result.quiz, allQuizzes),
                translationDraft = result.quiz.translationAnswer,
                isEvaluatingTranslation = false,
                translationErrorMessage = null,
            )
        }

        TranslationSubmitResult.BlankInput -> {
            state.copy(
                isEvaluatingTranslation = false,
                translationErrorMessage = BLANK_TRANSLATION_MESSAGE,
            )
        }

        TranslationSubmitResult.MissingApiKey -> {
            state.copy(
                isEvaluatingTranslation = false,
                translationErrorMessage = QuizAiError.MissingApiKey.userMessage,
            )
        }

        TranslationSubmitResult.QuizNotFound -> {
            state.copy(
                isEvaluatingTranslation = false,
                translationErrorMessage = "Today's quiz could not be found. Please retry loading.",
            )
        }

        TranslationSubmitResult.QuizReplaced -> {
            state.copy(
                isEvaluatingTranslation = false,
                translationErrorMessage = null,
            )
        }

        is TranslationSubmitResult.Error -> {
            state.copy(
                isEvaluatingTranslation = false,
                translationErrorMessage = result.error.userMessage,
            )
        }
    }

private fun applyRegenerateResult(
    state: TodayUiState,
    result: DailyQuizLoadResult,
    allQuizzes: List<DailyQuiz>,
): TodayUiState =
    when (result) {
        is DailyQuizLoadResult.Ready -> {
            state.copy(
                dateKey = result.quiz.dateKey,
                loadState = TodayLoadState.Ready(result.quiz),
                dailyResultSummary = computeDailySummary(result.quiz, allQuizzes),
                currentStepIndex = 0,
                isShowingSummary = false,
                translationDraft = "",
                isRegenerating = false,
                translationErrorMessage = null,
                actionErrorMessage = null,
            )
        }

        is DailyQuizLoadResult.AlreadyCompleted -> {
            state.copy(
                loadState = TodayLoadState.Ready(result.quiz),
                dailyResultSummary = computeDailySummary(result.quiz, allQuizzes),
                isRegenerating = false,
                actionErrorMessage = "Today's quiz is already completed and cannot be regenerated.",
            )
        }

        DailyQuizLoadResult.MissingApiKey -> {
            state.copy(
                isRegenerating = false,
                actionErrorMessage = QuizAiError.MissingApiKey.userMessage,
            )
        }

        is DailyQuizLoadResult.Error -> {
            state.copy(
                isRegenerating = false,
                actionErrorMessage = result.error.userMessage,
            )
        }
    }
