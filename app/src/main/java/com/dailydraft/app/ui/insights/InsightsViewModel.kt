package com.dailydraft.app.ui.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.digest.DigestGenerationResult
import com.dailydraft.app.domain.digest.WeeklyDigestCoordinator
import com.dailydraft.app.domain.progress.ProgressOverviewCalculator
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
import com.dailydraft.app.domain.repository.WeeklyDigestRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class InsightsViewModel
    @Inject
    constructor(
        journalRepository: JournalRepository,
        reviewRepository: ReviewRepository,
        weeklyDigestRepository: WeeklyDigestRepository,
        private val weeklyDigestCoordinator: WeeklyDigestCoordinator,
        private val clock: Clock,
        private val zoneId: ZoneId,
    ) : ViewModel() {
        private val _uiState = MutableStateFlow(InsightsUiState(zoneId = zoneId))
        val uiState: StateFlow<InsightsUiState> = _uiState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(
                    journalRepository.observeEntries(),
                    reviewRepository.observeAllReviews(),
                ) { entries, reviews ->
                    val today = clock.instant().atZone(zoneId).toLocalDate()
                    ProgressOverviewCalculator.calculate(
                        entries = entries,
                        reviews = reviews,
                        today = today,
                        zoneId = zoneId,
                    )
                }.collect { overview ->
                    _uiState.update { current ->
                        current.copy(
                            overview = overview,
                            isLoading = false,
                            zoneId = zoneId,
                        )
                    }
                }
            }

            viewModelScope.launch {
                weeklyDigestRepository.observeAllDigests().collect { digests ->
                    _uiState.update { current ->
                        val preservedId =
                            current.selectedDigestId?.takeIf { id ->
                                digests.any { it.id == id }
                            }
                        current.copy(
                            digests = digests,
                            selectedDigestId = preservedId ?: digests.firstOrNull()?.id,
                        )
                    }
                }
            }
        }

        fun generateWeeklyDigest() {
            if (_uiState.value.isGeneratingDigest) return
            _uiState.update {
                it.copy(
                    isGeneratingDigest = true,
                    digestMessage = null,
                    isDigestMessageDegraded = false,
                )
            }
            viewModelScope.launch {
                when (val result = weeklyDigestCoordinator.generateWeeklyDigest()) {
                    DigestGenerationResult.EmptyWindow -> {
                        _uiState.update {
                            it.copy(
                                isGeneratingDigest = false,
                                digestMessage = EMPTY_WINDOW_MESSAGE,
                                isDigestMessageDegraded = false,
                            )
                        }
                    }

                    is DigestGenerationResult.Generated -> {
                        _uiState.update {
                            it.copy(
                                isGeneratingDigest = false,
                                selectedDigestId = result.digest.id,
                                digestMessage = null,
                                isDigestMessageDegraded = false,
                            )
                        }
                    }

                    is DigestGenerationResult.DegradedFallback -> {
                        _uiState.update {
                            it.copy(
                                isGeneratingDigest = false,
                                selectedDigestId = result.digest.id,
                                digestMessage = "Offline summary saved: ${result.error.userMessage}",
                                isDigestMessageDegraded = true,
                            )
                        }
                    }
                }
            }
        }

        fun selectDigest(digestId: Long) {
            _uiState.update { it.copy(selectedDigestId = digestId) }
        }

        fun dismissDigestMessage() {
            _uiState.update {
                it.copy(
                    digestMessage = null,
                    isDigestMessageDegraded = false,
                )
            }
        }

        companion object {
            const val EMPTY_WINDOW_MESSAGE =
                "No grammar corrections in the last 7 days yet — review an entry to unlock your weekly digest."
        }
    }
