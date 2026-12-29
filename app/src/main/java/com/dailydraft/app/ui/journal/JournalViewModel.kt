package com.dailydraft.app.ui.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.journal.DiaryEntryFilter
import com.dailydraft.app.domain.journal.JournalDateRange
import com.dailydraft.app.domain.journal.JournalFilter
import com.dailydraft.app.domain.model.ReviewStatus
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.text.TodayDraftSelector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class JournalViewModel
    @Inject
    constructor(
        private val journalRepository: JournalRepository,
        private val clock: Clock,
        private val zoneId: ZoneId,
    ) : ViewModel() {
        private val filterState = MutableStateFlow(JournalFilter.Empty)

        private val _uiState = MutableStateFlow(JournalUiState())
        val uiState: StateFlow<JournalUiState> = _uiState

        init {
            viewModelScope.launch {
                combine(journalRepository.observeEntries(), filterState) { entries, filter ->
                    val nowMillis = clock.millis()
                    JournalUiState(
                        entries = DiaryEntryFilter.apply(entries, filter, nowMillis, zoneId),
                        totalEntryCount = entries.size,
                        todayDraft = TodayDraftSelector.selectLatestDraft(entries, nowMillis, zoneId),
                        isLoading = false,
                        filter = filter,
                    )
                }.collect { _uiState.value = it }
            }
        }

        fun setQuery(query: String) {
            filterState.value = filterState.value.copy(query = query)
        }

        fun setStatus(status: ReviewStatus?) {
            filterState.value = filterState.value.copy(status = status)
        }

        fun setDateRange(range: JournalDateRange) {
            filterState.value = filterState.value.copy(dateRange = range)
        }

        fun clearFilters() {
            filterState.value = JournalFilter.Empty
        }

        fun openTodayDraft(onResolved: (Long?) -> Unit) {
            viewModelScope.launch {
                val draftId = journalRepository.getTodayLatestDraft(clock.millis(), zoneId)?.id
                onResolved(draftId)
            }
        }
    }
