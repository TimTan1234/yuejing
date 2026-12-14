package com.yuejing.reader.feature.library

import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import com.yuejing.reader.core.designsystem.component.userMessage
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.yuejing.reader.core.data.BookDetailRepository
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.data.OnlineBookRepository
import com.yuejing.reader.core.data.onlineBookKey
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.ShelfBookDetail
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class RankedBookDetail(
    val book: RankedBook,
    val boardName: String,
)

internal data class BookDetailUiState(
    val isLoading: Boolean = true,
    val shelfDetail: ShelfBookDetail? = null,
    val rankedDetail: RankedBookDetail? = null,
    val matchedGroup: OnlineSearchGroup? = null,
    val doneSources: Int = 0,
    val totalSources: Int = 0,
    val searchFinished: Boolean = true,
    val sourceSheetOpen: Boolean = false,
    val sourceSelection: SourceSelectionState = SourceSelectionState(),
    val isAdding: Boolean = false,
) {
    val activeHit: OnlineSearchHit?
        get() = sourceSelection.resolveActiveHit(matchedGroup?.hits.orEmpty())

    val selectedHitMissing: Boolean
        get() = sourceSelection.selectedHitMissing
}

@HiltViewModel
internal class BookDetailViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    savedStateHandle: SavedStateHandle,
    private val bookDetailRepository: BookDetailRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val onlineBookRepository: OnlineBookRepository,
) : ViewModel() {
    private val route: BookDetailRoute = savedStateHandle.toRoute<BookDetailRoute>()
    private val _uiState = MutableStateFlow(BookDetailUiState())
    val uiState: StateFlow<BookDetailUiState> = _uiState.asStateFlow()

    private val _toastEvents = Channel<String>(Channel.BUFFERED)
    val toastEvents = _toastEvents.receiveAsFlow()

    private var searchJob: Job? = null

    init {
        loadDetail()
    }

    private fun loadDetail() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val bookId = route.bookId
            if (!bookId.isNullOrBlank()) {
                val detail = bookDetailRepository.load(bookId)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        shelfDetail = detail,
                    )
                }
                return@launch
            }

            val rankedId = route.rankedBookId
            if (!rankedId.isNullOrBlank()) {
                val hitPair = discoveryRepository.findRankedBook(rankedId)
                val found = hitPair?.let { (board, book) ->
                    RankedBookDetail(book = book, boardName = board.name)
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        rankedDetail = found,
                    )
                }
                // Only auto-search book sources for Qidian; JJWXC remote details keep original-site reading entry.
                if (found != null && found.book.platform == DiscoveryPlatform.QIDIAN) {
                    startAutoSourceSearch(found.book)
                }
            } else {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    /**
     * Silently refreshes the shelf book detail (e.g. when returning from ReaderScreen)
     * so updated reading progress and current chapter appear immediately.
     */
    fun refreshShelfDetail() {
        val state = _uiState.value
        val bookId = state.shelfDetail?.book?.id
            ?: state.matchedGroup?.shelfBookId
            ?: route.bookId?.takeIf { it.isNotBlank() }
            ?: return
        viewModelScope.launch {
            val refreshed = bookDetailRepository.load(bookId)
            _uiState.update { current ->
                current.copy(shelfDetail = refreshed ?: current.shelfDetail)
            }
        }
    }

    private fun startAutoSourceSearch(ranked: RankedBook) {
        searchJob?.cancel()
        val expectedKey = onlineBookKey(ranked.title, ranked.author)
        _uiState.update {
            it.copy(
                matchedGroup = null,
                doneSources = 0,
                totalSources = 0,
                searchFinished = false,
                sourceSheetOpen = false,
                sourceSelection = it.sourceSelection.reset(),
            )
        }
        searchJob = viewModelScope.launch {
            onlineBookRepository.search(ranked.title).collect { state ->
                val matched = state.groups.firstOrNull { group ->
                    group.bookKey == expectedKey ||
                        (group.name.trim() == ranked.title.trim() && group.author.trim() == ranked.author.trim())
                }
                _uiState.update { current ->
                    val updatedSelection = current.sourceSelection.onHitsUpdated(matched?.hits.orEmpty())
                    current.copy(
                        matchedGroup = matched,
                        doneSources = state.doneSources,
                        totalSources = state.totalSources,
                        searchFinished = state.finished,
                        sourceSelection = updatedSelection,
                    )
                }
            }
        }
    }

    fun retrySourceSearch() {
        val ranked = _uiState.value.rankedDetail?.book ?: return
        startAutoSourceSearch(ranked)
    }

    fun openSourceSheet() {
        val group = _uiState.value.matchedGroup ?: return
        if (group.hits.isEmpty()) return
        _uiState.update { it.copy(sourceSheetOpen = true) }
    }

    fun dismissSourceSheet() {
        if (_uiState.value.isAdding) return
        _uiState.update { it.copy(sourceSheetOpen = false) }
    }

    fun selectHit(hit: OnlineSearchHit) {
        if (_uiState.value.isAdding) return
        _uiState.update { it.copy(sourceSelection = it.sourceSelection.onUserSelect(hit)) }
    }

    fun addFirstAndRead(onOpenReader: (String) -> Unit) {
        addSelectedToShelf(openReaderAfter = true, onOpenReader = onOpenReader)
    }

    fun addSelectedToShelf(openReaderAfter: Boolean, onOpenReader: (String) -> Unit) {
        val state = _uiState.value
        if (state.isAdding) return
        val group = state.matchedGroup ?: return
        val existingId = group.shelfBookId
        if (existingId != null && openReaderAfter) {
            onOpenReader(existingId)
            return
        }
        if (state.selectedHitMissing) {
            _toastEvents.trySend(SOURCE_INVALID_SIGNAL)
            if (group.hits.isNotEmpty()) {
                _uiState.update { it.copy(sourceSheetOpen = true) }
            }
            return
        }
        val hit = state.activeHit ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isAdding = true) }
            try {
                val newBookId = onlineBookRepository.addToShelf(hit)
                val loaded = bookDetailRepository.load(newBookId)
                _uiState.update {
                    it.copy(
                        isAdding = false,
                        sourceSheetOpen = false,
                        shelfDetail = loaded ?: it.shelfDetail,
                        matchedGroup = it.matchedGroup?.copy(shelfBookId = newBookId),
                    )
                }
                if (openReaderAfter) {
                    onOpenReader(newBookId)
                } else {
                    _toastEvents.trySend(ADDED_SIGNAL)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isAdding = false) }
                _toastEvents.trySend(e.userMessage(appContext))
            }
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
    }

    override fun onCleared() {
        super.onCleared()
        cancelSearch()
    }

    companion object {
        const val ADDED_SIGNAL = "__ADDED_TO_SHELF__"
        const val SOURCE_INVALID_SIGNAL = "__SELECTED_SOURCE_INVALID__"
    }
}
