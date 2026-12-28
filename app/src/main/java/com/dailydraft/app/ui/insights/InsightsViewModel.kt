package com.dailydraft.app.ui.insights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.progress.ProgressOverviewCalculator
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.repository.ReviewRepository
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
class InsightsViewModel @Inject constructor(
    journalRepository: JournalRepository,
    reviewRepository: ReviewRepository,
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
    }
}
