package com.dailydraft.app.ui.review

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.model.Review
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.domain.model.VocabularyUpgrade
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.VocabularyRepository
import com.dailydraft.app.domain.review.CorrectionAnchorResolver
import com.dailydraft.app.domain.review.ReviewCoordinator
import com.dailydraft.app.domain.review.ReviewSubmissionResult
import com.dailydraft.app.domain.review.VocabularySaveResult
import com.dailydraft.app.domain.review.VocabularyUpgradeSaver
import com.dailydraft.app.domain.vocab.ExpressionNormalizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ReviewViewModel
    @Inject
    constructor(
        private val journalRepository: JournalRepository,
        private val reviewRepository: ReviewRepository,
        private val vocabularyRepository: VocabularyRepository,
        private val reviewCoordinator: ReviewCoordinator,
        private val correctionAnchorResolver: CorrectionAnchorResolver,
        private val vocabularyUpgradeSaver: VocabularyUpgradeSaver,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(ReviewUiState())
        val uiState: StateFlow<ReviewUiState> = _uiState.asStateFlow()

        private var initialized: Boolean = false
        private var lastResolvedReviewId: Long? = null
        private var preferredReviewId: Long? = null

        fun initialize(
            entryId: Long,
            initialReviewId: Long? = null,
            requestedDepth: ReviewDepth? = null,
        ) {
            if (initialized) return
            initialized = true
            preferredReviewId = initialReviewId
            _uiState.update {
                it.copy(
                    entryId = entryId,
                    selectedReviewId = initialReviewId,
                    selectedDepth = requestedDepth ?: it.selectedDepth,
                )
            }

            viewModelScope.launch {
                journalRepository.observeEntry(entryId).collect { entry ->
                    _uiState.update { current ->
                        current.copy(
                            entry = entry,
                            isLoading = if (entry == null && current.reviews.isEmpty()) false else current.isLoading,
                        )
                    }
                }
            }

            viewModelScope.launch {
                reviewRepository.observeReviewsForEntry(entryId).collect { reviews ->
                    applyReviewsUpdate(reviews)
                }
            }

            viewModelScope.launch {
                vocabularyRepository.observeItems().collect { items ->
                    val savedKeys = items.map { it.normalizedExpression }.toSet()
                    _uiState.update { current ->
                        current.copy(savedUpgradeExpressions = savedKeys)
                    }
                }
            }

            if (requestedDepth != null) {
                requestReview(requestedDepth)
            }
        }

        fun selectReview(reviewId: Long) {
            val target = _uiState.value.reviews.firstOrNull { it.id == reviewId } ?: return
            preferredReviewId = reviewId
            val resolved = resolveIfChanged(target)
            _uiState.update { current ->
                current.copy(
                    selectedReviewId = target.id,
                    resolvedCorrections = resolved ?: current.resolvedCorrections,
                    selectedCorrectionIndex = null,
                )
            }
        }

        fun selectDepth(depth: ReviewDepth) {
            _uiState.update { it.copy(selectedDepth = depth) }
        }

        fun selectCorrection(index: Int?) {
            _uiState.update { current ->
                val next = if (current.selectedCorrectionIndex == index) null else index
                current.copy(selectedCorrectionIndex = next)
            }
        }

        fun requestReview(depth: ReviewDepth = _uiState.value.selectedDepth) {
            val entryId = _uiState.value.entryId
            if (_uiState.value.isSubmitting || entryId <= 0L) return
            _uiState.update {
                it.copy(
                    selectedDepth = depth,
                    isSubmitting = true,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            viewModelScope.launch {
                val result = reviewCoordinator.submitReview(entryId = entryId, depth = depth)
                handleSubmissionResult(result)
            }
        }

        fun retryPendingReview() {
            val entryId = _uiState.value.entryId
            if (_uiState.value.isSubmitting || entryId <= 0L) return
            _uiState.update {
                it.copy(
                    isSubmitting = true,
                    errorMessage = null,
                    statusMessage = null,
                )
            }
            viewModelScope.launch {
                val result = reviewCoordinator.retryPendingReview(entryId = entryId)
                handleSubmissionResult(result)
            }
        }

        fun saveVocabularyUpgrade(upgrade: VocabularyUpgrade) {
            val state = _uiState.value
            val review = state.selectedReview ?: return
            val normalized = ExpressionNormalizer.normalize(upgrade.expression)
            viewModelScope.launch {
                when (
                    val result =
                        vocabularyUpgradeSaver.saveUpgrade(
                            upgrade = upgrade,
                            sourceEntryId = state.entryId,
                            sourceReviewId = review.id,
                        )
                ) {
                    is VocabularySaveResult.Saved,
                    is VocabularySaveResult.AlreadySaved,
                    -> {
                        _uiState.update { current ->
                            current.copy(
                                savedUpgradeExpressions = current.savedUpgradeExpressions + normalized,
                                statusMessage =
                                    if (result is VocabularySaveResult.Saved) {
                                        "Saved \"${upgrade.expression.trim()}\" to Vocabulary."
                                    } else {
                                        "\"${upgrade.expression.trim()}\" is already saved."
                                    },
                                errorMessage = null,
                            )
                        }
                    }

                    is VocabularySaveResult.Failed -> {
                        _uiState.update { current ->
                            current.copy(
                                errorMessage = result.reason,
                                statusMessage = null,
                            )
                        }
                    }
                }
            }
        }

        fun dismissMessages() {
            _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
        }

        private fun handleSubmissionResult(result: ReviewSubmissionResult) {
            when (result) {
                is ReviewSubmissionResult.Success -> {
                    preferredReviewId = result.review.id
                    val resolved = resolveIfChanged(result.review)
                    _uiState.update { current ->
                        current.copy(
                            isSubmitting = false,
                            selectedReviewId = result.review.id,
                            resolvedCorrections = resolved ?: current.resolvedCorrections,
                            selectedCorrectionIndex = null,
                            errorMessage = null,
                            statusMessage = null,
                        )
                    }
                }

                is ReviewSubmissionResult.Queued -> {
                    _uiState.update { current ->
                        current.copy(
                            isSubmitting = false,
                            errorMessage = null,
                            statusMessage = "Queued for review once online. ${result.error.userMessage}",
                        )
                    }
                }

                is ReviewSubmissionResult.Failed -> {
                    _uiState.update { current ->
                        current.copy(
                            isSubmitting = false,
                            errorMessage = result.error.userMessage,
                            statusMessage = null,
                        )
                    }
                }

                is ReviewSubmissionResult.Rejected -> {
                    _uiState.update { current ->
                        current.copy(
                            isSubmitting = false,
                            errorMessage = result.reason,
                            statusMessage = null,
                        )
                    }
                }
            }
        }

        private fun applyReviewsUpdate(reviews: List<Review>) {
            val currentPreferred = preferredReviewId
            val nextSelected =
                when {
                    currentPreferred != null && reviews.any { it.id == currentPreferred } -> {
                        reviews.first { it.id == currentPreferred }
                    }

                    else -> {
                        reviews.firstOrNull()
                    }
                }
            val resolved = nextSelected?.let(::resolveIfChanged)
            _uiState.update { current ->
                val hasNewReview =
                    reviews.size > current.reviews.size ||
                        (
                            nextSelected != null && nextSelected.id != current.selectedReviewId &&
                                reviews.any { it.id == nextSelected.id } &&
                                current.reviews.none { it.id == nextSelected.id }
                        )
                val clearedStaleQueued = hasNewReview && current.statusMessage?.startsWith("Queued") == true
                current.copy(
                    reviews = reviews,
                    selectedReviewId = nextSelected?.id,
                    resolvedCorrections =
                        when {
                            nextSelected == null -> {
                                lastResolvedReviewId = null
                                emptyList()
                            }

                            resolved != null -> {
                                resolved
                            }

                            else -> {
                                current.resolvedCorrections
                            }
                        },
                    selectedCorrectionIndex =
                        if (nextSelected?.id == current.selectedReviewId) {
                            current.selectedCorrectionIndex
                        } else {
                            null
                        },
                    statusMessage = if (clearedStaleQueued) null else current.statusMessage,
                    errorMessage = if (hasNewReview) null else current.errorMessage,
                    isLoading = false,
                )
            }
        }

        private fun resolveIfChanged(review: Review) =
            if (review.id == lastResolvedReviewId) {
                null
            } else {
                lastResolvedReviewId = review.id
                correctionAnchorResolver.resolveAll(
                    snapshot = review.reviewedTextSnapshot,
                    corrections = review.corrections,
                )
            }
    }
