package com.yuejing.reader.feature.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.OnlineBookRepository
import com.yuejing.reader.core.designsystem.component.userMessage
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class OnlineSearchUiState(
    val activeSessionId: Long? = null,
    val inputQuery: String = "",
    val submittedQuery: String = "",
    val searchState: OnlineSearchState = OnlineSearchState(
        keyword = "",
        groups = emptyList(),
        doneSources = 0,
        totalSources = 0,
        failedSources = 0,
        finished = true,
    ),
    val selectedGroup: OnlineSearchGroup? = null,
    val sourceSelection: SourceSelectionState = SourceSelectionState(),
    val isAdding: Boolean = false,
    val addError: String? = null,
    val pendingAddedToastEventId: Long? = null,
) {
    val emptyResultTitle: Int
        get() = when {
            submittedQuery.isBlank() -> R.string.online_search_prompt
            searchState.totalSources == 0 -> R.string.book_detail_enable_sources_first
            searchState.failedSources >= searchState.totalSources -> R.string.book_detail_all_sources_failed
            else -> R.string.online_search_empty
        }

    val activeHit: OnlineSearchHit?
        get() = sourceSelection.resolveActiveHit(selectedGroup?.hits.orEmpty())

    val selectedHitMissing: Boolean
        get() = sourceSelection.selectedHitMissing

    fun withNewSession(sessionId: Long, initialKeyword: String): OnlineSearchUiState {
        val trimmed = initialKeyword.trim()
        return OnlineSearchUiState(
            activeSessionId = sessionId,
            inputQuery = initialKeyword,
            submittedQuery = trimmed,
            searchState = OnlineSearchState(
                keyword = trimmed,
                groups = emptyList(),
                doneSources = 0,
                totalSources = 0,
                failedSources = 0,
                finished = trimmed.isEmpty(),
            ),
        )
    }

    fun withSearchUpdate(state: OnlineSearchState): OnlineSearchUiState {
        val updatedSelected = selectedGroup?.let { sel ->
            state.groups.find { it.bookKey == sel.bookKey } ?: sel
        }
        val updatedSelection = if (updatedSelected != null) {
            sourceSelection.onHitsUpdated(updatedSelected.hits)
        } else {
            sourceSelection
        }
        return copy(
            searchState = state,
            selectedGroup = updatedSelected,
            sourceSelection = updatedSelection,
        )
    }
}

@HiltViewModel
internal class OnlineSearchViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val onlineBookRepository: OnlineBookRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineSearchUiState())
    val uiState: StateFlow<OnlineSearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null
    private var searchGeneration: Long = 0L
    private var nextEventId: Long = 1L

    /**
     * Opens a search session from Discovery.
     * - A new [sessionId] clears previous results, sheet, selection, and errors, and searches [initialKeyword].
     * - The same [sessionId] (recomposition / rotation) preserves edited [inputQuery] and resumes
     *   an interrupted [submittedQuery] search if needed.
     */
    fun openSession(sessionId: Long, initialKeyword: String) {
        val current = _uiState.value
        if (current.activeSessionId != sessionId) {
            searchJob?.cancel()
            searchJob = null
            searchGeneration++
            _uiState.value = current.withNewSession(sessionId, initialKeyword)
            if (initialKeyword.isNotBlank()) {
                launchSearchFor(initialKeyword.trim())
            }
            return
        }
        if (current.submittedQuery.isNotBlank() && !current.searchState.finished && searchJob?.isActive != true) {
            launchSearchFor(current.submittedQuery)
        }
    }

    /**
     * Called when the user explicitly exits OnlineSearchPage (top bar back or system back).
     * Cancels active search and clears session state so the next entry starts cleanly.
     */
    fun resetSearchSession() {
        searchJob?.cancel()
        searchJob = null
        searchGeneration++
        _uiState.value = OnlineSearchUiState()
    }

    fun updateInputQuery(query: String) {
        _uiState.update { it.copy(inputQuery = query) }
    }

    fun startSearch(keyword: String) {
        val trimmed = keyword.trim()
        searchJob?.cancel()
        searchJob = null
        searchGeneration++
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
                    submittedQuery = "",
                    selectedGroup = null,
                    sourceSelection = SourceSelectionState(),
                    addError = null,
                    searchState = OnlineSearchState(
                        keyword = "",
                        groups = emptyList(),
                        doneSources = 0,
                        totalSources = 0,
                        failedSources = 0,
                        finished = true,
                    ),
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                submittedQuery = trimmed,
                selectedGroup = null,
                sourceSelection = SourceSelectionState(),
                addError = null,
                searchState = OnlineSearchState(
                    keyword = trimmed,
                    groups = emptyList(),
                    doneSources = 0,
                    totalSources = 0,
                    failedSources = 0,
                    finished = false,
                ),
            )
        }
        launchSearchFor(trimmed)
    }

    private fun launchSearchFor(trimmed: String) {
        val generation = ++searchGeneration
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            onlineBookRepository.search(trimmed).collect { state ->
                if (generation != searchGeneration) return@collect
                _uiState.update { current -> current.withSearchUpdate(state) }
            }
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
    }

    fun consumeAddedToast(eventId: Long) {
        _uiState.update { state ->
            if (state.pendingAddedToastEventId == eventId) {
                state.copy(pendingAddedToastEventId = null)
            } else {
                state
            }
        }
    }

    fun openDetail(group: OnlineSearchGroup) {
        _uiState.update {
            it.copy(
                selectedGroup = group,
                sourceSelection = SourceSelectionState(),
                isAdding = false,
                addError = null,
            )
        }
    }

    fun dismissDetail() {
        if (_uiState.value.isAdding) return
        _uiState.update {
            it.copy(
                selectedGroup = null,
                sourceSelection = SourceSelectionState(),
                addError = null,
            )
        }
    }

    fun selectHit(hit: OnlineSearchHit) {
        if (_uiState.value.isAdding) return
        _uiState.update {
            it.copy(
                sourceSelection = it.sourceSelection.onUserSelect(hit),
                addError = null,
            )
        }
    }

    fun addOrRead(
        openReaderAfterAdd: Boolean,
        onOpenReader: (String) -> Unit,
    ) {
        val snapshot = _uiState.value
        if (snapshot.isAdding) return
        val group = snapshot.selectedGroup ?: return
        val existingId = group.shelfBookId
        if (existingId != null && openReaderAfterAdd) {
            _uiState.update { it.copy(selectedGroup = null, addError = null) }
            onOpenReader(existingId)
            return
        }
        if (snapshot.selectedHitMissing) return
        val hit = snapshot.activeHit ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isAdding = true, addError = null) }
            try {
                val bookId = onlineBookRepository.addToShelf(hit)
                val toastEventId = if (openReaderAfterAdd) null else nextEventId++
                _uiState.update { current ->
                    val updatedGroups = current.searchState.groups.map { item ->
                        if (item.bookKey == group.bookKey) item.copy(shelfBookId = bookId) else item
                    }
                    val updatedSelected = if (openReaderAfterAdd) {
                        null
                    } else {
                        current.selectedGroup?.copy(shelfBookId = bookId)
                    }
                    current.copy(
                        searchState = current.searchState.copy(groups = updatedGroups),
                        selectedGroup = updatedSelected,
                        isAdding = false,
                        addError = null,
                        pendingAddedToastEventId = toastEventId ?: current.pendingAddedToastEventId,
                    )
                }
                if (openReaderAfterAdd) {
                    onOpenReader(bookId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAdding = false,
                        addError = e.userMessage(appContext),
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        cancelSearch()
    }
}
