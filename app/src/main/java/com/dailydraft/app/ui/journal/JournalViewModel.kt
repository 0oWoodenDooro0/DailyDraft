package com.dailydraft.app.ui.journal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailydraft.app.domain.repository.JournalRepository
import com.dailydraft.app.domain.text.TodayDraftSelector
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class JournalViewModel @Inject constructor(
    private val journalRepository: JournalRepository,
    private val clock: Clock,
    private val zoneId: ZoneId,
) : ViewModel() {

    val uiState: StateFlow<JournalUiState> = journalRepository.observeEntries()
        .map { entries ->
            JournalUiState(
                entries = entries,
                todayDraft = TodayDraftSelector.selectLatestDraft(entries, clock.millis(), zoneId),
                isLoading = false,
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = JournalUiState(),
        )

    fun openTodayDraft(onResolved: (Long?) -> Unit) {
        viewModelScope.launch {
            val draftId = journalRepository.getTodayLatestDraft(clock.millis(), zoneId)?.id
            onResolved(draftId)
        }
    }
}
