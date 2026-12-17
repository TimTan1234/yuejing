package com.yuejing.reader.feature.library

import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import com.yuejing.reader.core.designsystem.component.userMessage
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookSourceRepository
import com.yuejing.reader.core.data.SourceBatchCheckProgress
import com.yuejing.reader.core.data.SourceCheckRepository
import com.yuejing.reader.core.data.SourceDebugEvent
import com.yuejing.reader.core.data.SourceDebugRepository
import com.yuejing.reader.core.model.BookSourceItem
import com.yuejing.reader.core.model.SourceCheckStatus
import com.yuejing.reader.core.model.SourceImportResult
import com.yuejing.reader.core.model.SourceSubscription
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
    data object Normal : SourceFilter
    data object Abnormal : SourceFilter
    data object Invalid : SourceFilter
    data class Group(val name: String) : SourceFilter
}

internal enum class SourceSortOrder {
    DEFAULT,
    SEARCH_LATENCY_ASC,
}

internal enum class SourceCheckScope {
    ALL,
    ENABLED,
    SELECTED,
    ABNORMAL,
}

internal data class SourceCheckProgressUiState(
    val isRunning: Boolean = false,
    val isCancelling: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val abnormalCount: Int = 0,
    val internalErrorCount: Int = 0,
) {
    val isBusy: Boolean get() = isRunning || isCancelling
}

internal sealed interface SourceSnackbarMessage {
    data class ImportSummary(val result: SourceImportResult) : SourceSnackbarMessage
    data class SubscriptionSummary(val result: SourceImportResult) : SourceSnackbarMessage
    data class ImportFailed(val reason: String) : SourceSnackbarMessage
    data class SubscriptionFailed(val reason: String) : SourceSnackbarMessage
    data object ClipboardEmpty : SourceSnackbarMessage
    data class NetworkSkipped(val count: Int) : SourceSnackbarMessage
    data class CheckFinished(
        val completed: Int,
        val total: Int,
        val abnormalCount: Int,
        val internalErrorCount: Int = 0,
    ) : SourceSnackbarMessage
    data class CheckCancelled(val completed: Int, val total: Int) : SourceSnackbarMessage
    data object CheckFailed : SourceSnackbarMessage
    data class InvalidDisabled(val disabledCount: Int) : SourceSnackbarMessage
    data object DisableInvalidFailed : SourceSnackbarMessage
    data class BatchEnabled(val count: Int) : SourceSnackbarMessage
    data class BatchDisabled(val count: Int) : SourceSnackbarMessage
    data class BatchDeleted(val count: Int) : SourceSnackbarMessage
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
    val sortOrder: SourceSortOrder = SourceSortOrder.DEFAULT,
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isSelecting: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val isImporting: Boolean = false,
    val refreshingSubscriptionIds: Set<String> = emptySet(),
    val isAddingSubscription: Boolean = false,
    val addSubscriptionError: String? = null,
    val addSubscriptionSuccessId: Long = 0L,
    val checkProgress: SourceCheckProgressUiState = SourceCheckProgressUiState(),
    val debugState: SourceDebugUiState = SourceDebugUiState(),
    val pendingSnackbar: SourceSnackbarMessage? = null,
) {
    val totalCount: Int get() = sources.size
    val enabledCount: Int get() = sources.count { it.enabled && it.supported }

    val filteredSources: List<BookSourceItem>
        get() {
            val query = searchQuery.trim()
            val filtered = sources.filter { item ->
                val matchesFilter = when (val f = filter) {
                    SourceFilter.All -> true
                    SourceFilter.Enabled -> item.enabled
                    SourceFilter.Disabled -> !item.enabled
                    SourceFilter.Normal -> item.checkInfo.status == SourceCheckStatus.OK
                    SourceFilter.Abnormal -> item.checkInfo.isAbnormal
                    SourceFilter.Invalid -> item.checkInfo.status == SourceCheckStatus.INVALID
                    is SourceFilter.Group -> item.splitGroups().contains(f.name)
                }
                if (!matchesFilter) return@filter false
                if (query.isEmpty()) return@filter true
                item.name.contains(query, ignoreCase = true) ||
                    item.url.contains(query, ignoreCase = true)
            }
            return when (sortOrder) {
                SourceSortOrder.DEFAULT -> filtered
                SourceSortOrder.SEARCH_LATENCY_ASC -> filtered.sortedWith(
                    compareBy<BookSourceItem> { it.checkInfo.searchLatencyMs == null }
                        .thenBy { it.checkInfo.searchLatencyMs ?: Long.MAX_VALUE },
                )
            }
        }

    fun targetIdsFor(scope: SourceCheckScope): List<String> = when (scope) {
        SourceCheckScope.ALL -> sources.map { it.id }
        SourceCheckScope.ENABLED -> sources.filter { it.enabled }.map { it.id }
        SourceCheckScope.SELECTED -> sources.filter { it.id in selectedIds }.map { it.id }
        SourceCheckScope.ABNORMAL -> sources.filter { it.checkInfo.isAbnormal }.map { it.id }
    }

    val disableableInvalidIdsInFiltered: List<String>
        get() = filteredSources
            .filter { it.enabled && it.supported && it.checkInfo.canDisableAsInvalid }
            .map { it.id }

    val invalidOrUnsupportedIdsInFiltered: List<String>
        get() = filteredSources
            .filter { !it.supported || it.checkInfo.status == SourceCheckStatus.INVALID || it.checkInfo.status == SourceCheckStatus.UNSUPPORTED }
            .map { it.id }

    val abnormalIdsInFiltered: List<String>
        get() = filteredSources
            .filter { it.checkInfo.isAbnormal }
            .map { it.id }

    val slowSearchIdsInFiltered: List<String>
        get() = filteredSources
            .filter { (it.checkInfo.searchLatencyMs ?: -1L) >= SLOW_SEARCH_THRESHOLD_MS }
            .map { it.id }
}

internal const val SLOW_SEARCH_THRESHOLD_MS = 3_000L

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
    private val sourceCheckRepository: SourceCheckRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(BookSourceUiState())
    val uiState: StateFlow<BookSourceUiState> = _uiState.asStateFlow()

    private var debugJob: Job? = null
    private val batchCoordinator = SourceBatchCheckCoordinator(
        scope = viewModelScope,
        stateFlow = _uiState,
        runCheck = sourceCheckRepository::checkSources,
        runDisable = sourceCheckRepository::disableInvalidSources,
    )

    init {
        viewModelScope.launch {
            bookSourceRepository.observeSources().collect { list ->
                _uiState.update { state ->
                    val existingIds = list.mapTo(HashSet()) { it.id }
                    val keptSelection = state.selectedIds.filterTo(HashSet()) { it in existingIds }
                    state.copy(
                        sources = list,
                        selectedIds = keptSelection,
                        isSelecting = if (list.isEmpty()) false else state.isSelecting,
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

    fun selectSortOrder(sortOrder: SourceSortOrder) {
        _uiState.update { it.copy(sortOrder = sortOrder) }
    }

    fun startBatchCheck(scope: SourceCheckScope) {
        batchCoordinator.startBatchCheck(scope)
    }

    fun cancelBatchCheck() {
        batchCoordinator.cancelBatchCheck()
    }

    fun disableInvalidSources(snapshotCandidateIds: List<String>) {
        batchCoordinator.disableInvalidSources(snapshotCandidateIds)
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

    fun enterBatchManageMode() {
        if (_uiState.value.sources.isEmpty()) return
        _uiState.update {
            it.copy(
                isSelecting = true,
                selectedIds = emptySet(),
            )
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

    fun selectInvalidFiltered() {
        _uiState.update { state ->
            val ids = state.invalidOrUnsupportedIdsInFiltered
            if (ids.isEmpty()) state else state.copy(isSelecting = true, selectedIds = ids.toSet())
        }
    }

    fun selectAbnormalFiltered() {
        _uiState.update { state ->
            val ids = state.abnormalIdsInFiltered
            if (ids.isEmpty()) state else state.copy(isSelecting = true, selectedIds = ids.toSet())
        }
    }

    fun selectSlowSearchFiltered() {
        _uiState.update { state ->
            val ids = state.slowSearchIdsInFiltered
            if (ids.isEmpty()) state else state.copy(isSelecting = true, selectedIds = ids.toSet())
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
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
            _uiState.update {
                it.copy(
                    pendingSnackbar = if (enabled) {
                        SourceSnackbarMessage.BatchEnabled(supportedIds.size)
                    } else {
                        SourceSnackbarMessage.BatchDisabled(supportedIds.size)
                    },
                )
            }
        }
    }

    fun batchDeleteSelected() {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            bookSourceRepository.delete(ids)
            exitSelectionMode()
            _uiState.update {
                it.copy(pendingSnackbar = SourceSnackbarMessage.BatchDeleted(ids.size))
            }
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

    fun clearAddSubscriptionError() {
        _uiState.update { it.copy(addSubscriptionError = null) }
    }

    fun addSubscription(name: String, url: String) {
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()
        if (trimmedName.isEmpty() || trimmedUrl.isEmpty() || _uiState.value.isAddingSubscription) return
        viewModelScope.launch {
            _uiState.update { it.copy(isAddingSubscription = true, addSubscriptionError = null) }
            try {
                val result = bookSourceRepository.addSubscription(trimmedName, trimmedUrl)
                _uiState.update {
                    it.copy(
                        pendingSnackbar = SourceSnackbarMessage.SubscriptionSummary(result),
                        addSubscriptionError = null,
                        addSubscriptionSuccessId = it.addSubscriptionSuccessId + 1L,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.userMessage(appContext)
                _uiState.update {
                    it.copy(
                        addSubscriptionError = msg,
                        pendingSnackbar = SourceSnackbarMessage.SubscriptionFailed(msg),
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
        batchCoordinator.onCleared()
        super.onCleared()
    }
}

internal class SourceBatchCheckCoordinator(
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<BookSourceUiState>,
    private val runCheck: suspend (List<String>, (SourceBatchCheckProgress) -> Unit) -> SourceBatchCheckProgress,
    private val runDisable: suspend (List<String>) -> Int,
) {
    private val lock = Any()
    private var activeJob: Job? = null
    private var activeToken: Long = 0L
    private var nextToken: Long = 0L
    private var cancelRequestedByUser: Boolean = false
    private var cleared: Boolean = false

    fun startBatchCheck(checkScope: SourceCheckScope): Boolean {
        val targetIds: List<String>
        val token: Long
        val job: Job
        synchronized(lock) {
            // activeJob is cleared only by the owning batch's finally, so a cancelling batch still blocks restart.
            if (cleared || activeJob != null || stateFlow.value.checkProgress.isBusy) {
                return false
            }
            targetIds = stateFlow.value.targetIdsFor(checkScope).distinct()
            if (targetIds.isEmpty()) return false
            token = ++nextToken
            activeToken = token
            cancelRequestedByUser = false
            stateFlow.update {
                it.copy(
                    checkProgress = SourceCheckProgressUiState(
                        isRunning = true,
                        isCancelling = false,
                        completed = 0,
                        total = targetIds.size,
                        abnormalCount = 0,
                        internalErrorCount = 0,
                    ),
                )
            }
            job = scope.launch(start = CoroutineStart.LAZY) {
                executeBatch(token, targetIds)
            }
            activeJob = job
        }
        job.start()
        return true
    }

    fun cancelBatchCheck(): Boolean {
        val jobToCancel: Job?
        synchronized(lock) {
            val currentJob = activeJob
            if (currentJob == null || !currentJob.isActive || cancelRequestedByUser) {
                return false
            }
            cancelRequestedByUser = true
            stateFlow.update { state ->
                if (!state.checkProgress.isRunning) {
                    state
                } else {
                    state.copy(checkProgress = state.checkProgress.copy(isCancelling = true))
                }
            }
            jobToCancel = currentJob
        }
        jobToCancel?.cancel()
        return true
    }

    fun disableInvalidSources(snapshotCandidateIds: List<String>) {
        if (stateFlow.value.checkProgress.isBusy) return
        val currentDisableable = stateFlow.value.disableableInvalidIdsInFiltered.toSet()
        val narrowedIds = snapshotCandidateIds.distinct().filter { it in currentDisableable }
        if (narrowedIds.isEmpty()) {
            stateFlow.update { it.copy(pendingSnackbar = SourceSnackbarMessage.InvalidDisabled(0)) }
            return
        }
        scope.launch {
            try {
                val disabledCount = runDisable(narrowedIds)
                if (!isCleared()) {
                    stateFlow.update {
                        it.copy(pendingSnackbar = SourceSnackbarMessage.InvalidDisabled(disabledCount))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (!isCleared()) {
                    stateFlow.update {
                        it.copy(pendingSnackbar = SourceSnackbarMessage.DisableInvalidFailed)
                    }
                }
            }
        }
    }

    fun onCleared() {
        val jobToCancel: Job?
        synchronized(lock) {
            cleared = true
            jobToCancel = activeJob
        }
        jobToCancel?.cancel()
    }

    private fun isCleared(): Boolean = synchronized(lock) { cleared }

    private suspend fun executeBatch(token: Long, targetIds: List<String>) {
        var finalResult: SourceBatchCheckProgress? = null
        var cancelled = false
        var failed = false
        try {
            finalResult = runCheck(targetIds) { progress ->
                onWorkerProgress(token, progress)
            }
        } catch (e: CancellationException) {
            cancelled = true
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            synchronized(lock) {
                if (activeToken == token) {
                    activeJob = null
                    val userCancelled = cancelRequestedByUser
                    val isVmCleared = cleared
                    cancelRequestedByUser = false
                    stateFlow.update { state ->
                        val prev = state.checkProgress
                        val completed = maxOf(prev.completed, finalResult?.completed ?: 0)
                        val total = finalResult?.total ?: prev.total
                        val abnormal = maxOf(prev.abnormalCount, finalResult?.abnormalCount ?: 0)
                        val internalErrors = maxOf(prev.internalErrorCount, finalResult?.internalErrorCount ?: 0)
                        val snackbar = when {
                            isVmCleared -> state.pendingSnackbar
                            cancelled && userCancelled -> SourceSnackbarMessage.CheckCancelled(completed, total)
                            cancelled -> state.pendingSnackbar
                            failed -> SourceSnackbarMessage.CheckFailed
                            (finalResult?.networkSkipped ?: 0) > 0 ->
                                SourceSnackbarMessage.NetworkSkipped(finalResult!!.networkSkipped)
                            else -> SourceSnackbarMessage.CheckFinished(
                                completed = completed,
                                total = total,
                                abnormalCount = abnormal,
                                internalErrorCount = internalErrors,
                            )
                        }
                        state.copy(
                            checkProgress = SourceCheckProgressUiState(
                                isRunning = false,
                                isCancelling = false,
                                completed = completed,
                                total = total,
                                abnormalCount = abnormal,
                                internalErrorCount = internalErrors,
                            ),
                            pendingSnackbar = snackbar,
                        )
                    }
                }
            }
        }
    }

    private fun onWorkerProgress(token: Long, progress: SourceBatchCheckProgress) {
        synchronized(lock) {
            if (activeToken != token || cancelRequestedByUser || cleared) return
            stateFlow.update { state ->
                val prev = state.checkProgress
                if (!prev.isRunning || prev.isCancelling) {
                    state
                } else {
                    state.copy(
                        checkProgress = prev.copy(
                            completed = maxOf(prev.completed, progress.completed),
                            total = progress.total,
                            abnormalCount = maxOf(prev.abnormalCount, progress.abnormalCount),
                            internalErrorCount = maxOf(prev.internalErrorCount, progress.internalErrorCount),
                        ),
                    )
                }
            }
        }
    }
}
