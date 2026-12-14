package com.yuejing.reader.feature.library

import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import com.yuejing.reader.core.designsystem.component.userMessage
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookSourceRepository
import com.yuejing.reader.core.data.SourceDebugEvent
import com.yuejing.reader.core.data.SourceDebugRepository
import com.yuejing.reader.core.model.BookSourceItem
import com.yuejing.reader.core.model.SourceImportResult
import com.yuejing.reader.core.model.SourceSubscription
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal sealed interface SourceFilter {
    data object All : SourceFilter
    data object Enabled : SourceFilter
    data object Disabled : SourceFilter
    data class Group(val name: String) : SourceFilter
}

internal sealed interface SourceSnackbarMessage {
    data class ImportSummary(val result: SourceImportResult) : SourceSnackbarMessage
    data class SubscriptionSummary(val result: SourceImportResult) : SourceSnackbarMessage
    data class ImportFailed(val reason: String) : SourceSnackbarMessage
    data class SubscriptionFailed(val reason: String) : SourceSnackbarMessage
    data object ClipboardEmpty : SourceSnackbarMessage
}

internal data class SourceDebugUiState(
    val sourceId: String = "",
    val sourceName: String = "",
    val keyword: String = DEFAULT_DEBUG_KEYWORD,
    val isRunning: Boolean = false,
    val events: List<SourceDebugEvent> = emptyList(),
)

internal data class BookSourceUiState(
    val sources: List<BookSourceItem> = emptyList(),
    val groups: List<String> = emptyList(),
    val subscriptions: List<SourceSubscription> = emptyList(),
    val filter: SourceFilter = SourceFilter.All,
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isSelecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val isImporting: Boolean = false,
    val refreshingSubscriptionIds: Set<String> = emptySet(),
    val isAddingSubscription: Boolean = false,
    val debugState: SourceDebugUiState = SourceDebugUiState(),
    val pendingSnackbar: SourceSnackbarMessage? = null,
) {
    val totalCount: Int get() = sources.size
    val enabledCount: Int get() = sources.count { it.enabled && it.supported }

    val filteredSources: List<BookSourceItem>
        get() {
            val query = searchQuery.trim()
            return sources.filter { item ->
                val matchesFilter = when (val f = filter) {
                    SourceFilter.All -> true
                    SourceFilter.Enabled -> item.enabled
                    SourceFilter.Disabled -> !item.enabled
                    is SourceFilter.Group -> item.splitGroups().contains(f.name)
                }
                if (!matchesFilter) return@filter false
                if (query.isEmpty()) return@filter true
                item.name.contains(query, ignoreCase = true) ||
                    item.url.contains(query, ignoreCase = true)
            }
        }
}

private const val DEFAULT_DEBUG_KEYWORD = "斗罗大陆"

private fun BookSourceItem.splitGroups(): List<String> {
    val raw = group ?: return emptyList()
    return raw.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
}

@HiltViewModel
internal class BookSourceViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val bookSourceRepository: BookSourceRepository,
    private val sourceDebugRepository: SourceDebugRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BookSourceUiState())
    val uiState: StateFlow<BookSourceUiState> = _uiState.asStateFlow()

    private var debugJob: Job? = null

    init {
        viewModelScope.launch {
            bookSourceRepository.observeSources().collect { list ->
                _uiState.update { state ->
                    val existingIds = list.mapTo(HashSet()) { it.id }
                    val keptSelection = state.selectedIds.filterTo(HashSet()) { it in existingIds }
                    state.copy(
                        sources = list,
                        selectedIds = keptSelection,
                        isSelecting = if (keptSelection.isEmpty()) false else state.isSelecting,
                    )
                }
            }
        }
        viewModelScope.launch {
            bookSourceRepository.observeGroups().collect { groupList ->
                _uiState.update { state ->
                    val currentFilter = state.filter
                    val nextFilter = if (currentFilter is SourceFilter.Group && currentFilter.name !in groupList) {
                        SourceFilter.All
                    } else {
                        currentFilter
                    }
                    state.copy(groups = groupList, filter = nextFilter)
                }
            }
        }
        viewModelScope.launch {
            bookSourceRepository.observeSubscriptions().collect { subs ->
                _uiState.update { it.copy(subscriptions = subs) }
            }
        }
    }

    // ---- 筛选与搜索 ----

    fun selectFilter(filter: SourceFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun openSearch() {
        _uiState.update { it.copy(isSearching = true) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun closeSearch() {
        _uiState.update { it.copy(isSearching = false, searchQuery = "") }
    }

    // ---- 单条开关与批量管理 ----

    fun setSourceEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch {
            bookSourceRepository.setEnabled(listOf(id), enabled)
        }
    }

    fun enterSelectionMode(initialId: String) {
        _uiState.update {
            it.copy(
                isSelecting = true,
                selectedIds = setOf(initialId),
            )
        }
    }

    fun toggleSelection(id: String) {
        _uiState.update { state ->
            val next = if (id in state.selectedIds) {
                state.selectedIds - id
            } else {
                state.selectedIds + id
            }
            state.copy(
                selectedIds = next,
                isSelecting = next.isNotEmpty(),
            )
        }
    }

    fun toggleSelectAllFiltered() {
        _uiState.update { state ->
            val visibleIds = state.filteredSources.map { it.id }
            val allSelected = visibleIds.isNotEmpty() && visibleIds.all { it in state.selectedIds }
            val next = if (allSelected) {
                state.selectedIds - visibleIds.toSet()
            } else {
                state.selectedIds + visibleIds
            }
            state.copy(selectedIds = next)
        }
    }

    fun exitSelectionMode() {
        _uiState.update { it.copy(isSelecting = false, selectedIds = emptySet()) }
    }

    fun batchSetEnabled(enabled: Boolean) {
        val ids = _uiState.value.selectedIds
        if (ids.isEmpty()) return
        val supportedIds = _uiState.value.sources
            .filter { it.id in ids && (!enabled || it.supported) }
            .map { it.id }
        viewModelScope.launch {
            if (supportedIds.isNotEmpty()) {
                bookSourceRepository.setEnabled(supportedIds, enabled)
            }
            exitSelectionMode()
        }
    }

    fun batchDeleteSelected() {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            bookSourceRepository.delete(ids)
            exitSelectionMode()
        }
    }

    // ---- 导入书源 ----

    fun importFromUri(uri: Uri) {
        if (_uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = bookSourceRepository.importFromUri(uri)
                _uiState.update {
                    it.copy(pendingSnackbar = SourceSnackbarMessage.ImportSummary(result))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.ImportFailed(
                            e.userMessage(appContext),
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    fun importFromClipboardText(text: String?) {
        if (text.isNullOrBlank()) {
            _uiState.update { it.copy(pendingSnackbar = SourceSnackbarMessage.ClipboardEmpty) }
            return
        }
        if (_uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = bookSourceRepository.importFromText(text)
                _uiState.update {
                    it.copy(pendingSnackbar = SourceSnackbarMessage.ImportSummary(result))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.ImportFailed(
                            e.userMessage(appContext),
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    fun importFromUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty() || _uiState.value.isImporting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isImporting = true) }
            try {
                val result = bookSourceRepository.importFromUrl(trimmed)
                _uiState.update {
                    it.copy(pendingSnackbar = SourceSnackbarMessage.ImportSummary(result))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.ImportFailed(
                            e.userMessage(appContext),
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isImporting = false) }
            }
        }
    }

    // ---- 订阅管理 ----

    fun addSubscription(name: String, url: String) {
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()
        if (trimmedName.isEmpty() || trimmedUrl.isEmpty() || _uiState.value.isAddingSubscription) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingSubscription = true) }
            try {
                val result = bookSourceRepository.addSubscription(trimmedName, trimmedUrl)
                _uiState.update {
                    it.copy(pendingSnackbar = SourceSnackbarMessage.SubscriptionSummary(result))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.SubscriptionFailed(
                            e.userMessage(appContext),
                        ),
                    )
                }
            } finally {
                _uiState.update { it.copy(isAddingSubscription = false) }
            }
        }
    }

    fun refreshSubscription(id: String) {
        if (id in _uiState.value.refreshingSubscriptionIds) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(refreshingSubscriptionIds = it.refreshingSubscriptionIds + id)
            }
            try {
                val result = bookSourceRepository.refreshSubscription(id)
                _uiState.update {
                    it.copy(pendingSnackbar = SourceSnackbarMessage.SubscriptionSummary(result))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.SubscriptionFailed(
                            e.userMessage(appContext),
                        ),
                    )
                }
            } finally {
                _uiState.update {
                    it.copy(refreshingSubscriptionIds = it.refreshingSubscriptionIds - id)
                }
            }
        }
    }

    fun deleteSubscription(id: String, deleteSources: Boolean) {
        viewModelScope.launch {
            try {
                bookSourceRepository.deleteSubscription(id, deleteSources)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.SubscriptionFailed(
                            e.userMessage(appContext),
                        ),
                    )
                }
            }
        }
    }

    // ---- 书源调试 ----

    fun prepareDebug(sourceId: String, sourceName: String) {
        stopDebug()
        _uiState.update {
            it.copy(
                debugState = SourceDebugUiState(
                    sourceId = sourceId,
                    sourceName = sourceName,
                    keyword = DEFAULT_DEBUG_KEYWORD,
                    isRunning = false,
                    events = emptyList(),
                ),
            )
        }
    }

    fun updateDebugKeyword(keyword: String) {
        _uiState.update {
            it.copy(debugState = it.debugState.copy(keyword = keyword))
        }
    }

    fun startDebug() {
        val debug = _uiState.value.debugState
        val keyword = debug.keyword.trim()
        if (debug.sourceId.isEmpty() || keyword.isEmpty()) return
        stopDebug()
        _uiState.update {
            it.copy(
                debugState = it.debugState.copy(
                    isRunning = true,
                    events = emptyList(),
                ),
            )
        }
        debugJob = viewModelScope.launch {
            try {
                sourceDebugRepository.debug(debug.sourceId, keyword).collect { event ->
                    _uiState.update { state ->
                        state.copy(
                            debugState = state.debugState.copy(
                                events = state.debugState.events + event,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        debugState = state.debugState.copy(
                            events = state.debugState.events + SourceDebugEvent.Failed(
                                step = "调试",
                                message = e.userMessage(appContext),
                            ),
                        ),
                    )
                }
            } finally {
                _uiState.update { state ->
                    state.copy(debugState = state.debugState.copy(isRunning = false))
                }
            }
        }
    }

    fun stopDebug() {
        debugJob?.cancel()
        debugJob = null
        _uiState.update { state ->
            if (state.debugState.isRunning) {
                state.copy(debugState = state.debugState.copy(isRunning = false))
            } else {
                state
            }
        }
    }

    fun onSnackbarShown() {
        _uiState.update { it.copy(pendingSnackbar = null) }
    }

    override fun onCleared() {
        debugJob?.cancel()
        debugJob = null
        super.onCleared()
    }
}
