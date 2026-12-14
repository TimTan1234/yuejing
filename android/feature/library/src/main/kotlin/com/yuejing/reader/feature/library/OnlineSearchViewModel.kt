package com.yuejing.reader.feature.library

import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import com.yuejing.reader.core.designsystem.component.userMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.OnlineBookRepository
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class OnlineSearchUiState(
    val searchState: OnlineSearchState = OnlineSearchState(
        keyword = "",
        groups = emptyList(),
        doneSources = 0,
        totalSources = 0,
        failedSources = 0,
        finished = true,
    ),
    val selectedGroup: OnlineSearchGroup? = null,
    val selectedHitIndex: Int = 0,
    val isAdding: Boolean = false,
    val addError: String? = null,
    val addedToShelfEventCount: Int = 0,
)

@HiltViewModel
internal class OnlineSearchViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val onlineBookRepository: OnlineBookRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(OnlineSearchUiState())
    val uiState: StateFlow<OnlineSearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    fun startSearch(keyword: String) {
        val trimmed = keyword.trim()
        searchJob?.cancel()
        if (trimmed.isEmpty()) {
            _uiState.update {
                it.copy(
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
        searchJob = viewModelScope.launch {
            onlineBookRepository.search(trimmed).collect { state ->
                _uiState.update { current ->
                    val updatedSelected = current.selectedGroup?.let { sel ->
                        state.groups.find { it.bookKey == sel.bookKey } ?: sel
                    }
                    // Hits re-sort as sources arrive; keep the same source selected, not the same index.
                    val selectedSourceId = current.selectedGroup?.hits?.getOrNull(current.selectedHitIndex)?.sourceId
                    val updatedIndex = updatedSelected?.hits
                        ?.indexOfFirst { it.sourceId == selectedSourceId }
                        ?.takeIf { it >= 0 } ?: current.selectedHitIndex
                    current.copy(
                        searchState = state,
                        selectedGroup = updatedSelected,
                        selectedHitIndex = updatedIndex,
                    )
                }
            }
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
    }

    fun openDetail(group: OnlineSearchGroup) {
        _uiState.update {
            it.copy(
                selectedGroup = group,
                selectedHitIndex = 0,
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
                addError = null,
            )
        }
    }

    fun selectHit(index: Int) {
        if (_uiState.value.isAdding) return
        _uiState.update {
            it.copy(
                selectedHitIndex = index,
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
        val hit = group.hits.getOrNull(snapshot.selectedHitIndex) ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isAdding = true, addError = null) }
            try {
                val bookId = onlineBookRepository.addToShelf(hit)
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
                        addedToShelfEventCount = if (openReaderAfterAdd) {
                            current.addedToShelfEventCount
                        } else {
                            current.addedToShelfEventCount + 1
                        },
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
