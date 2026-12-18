package com.yuejing.reader.feature.library

import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import com.yuejing.reader.core.designsystem.component.userMessage
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.yuejing.reader.core.data.BookDetailRepository
import com.yuejing.reader.core.data.AnnotationRepository
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.data.OnlineBookRepository
import com.yuejing.reader.core.data.ReaderComment
import com.yuejing.reader.core.data.ReaderCommentsRepository
import com.yuejing.reader.core.data.DetailSearchGate
import com.yuejing.reader.core.data.InsightBook
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.isLocalFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject

internal data class RankedBookDetail(
    val book: RankedBook,
    val boardName: String,
    val related: List<RankedBook> = emptyList(),
    val sameAuthor: List<RankedBook> = emptyList(),
)

internal fun RankedBook.matchesShelfWork(title: String, writer: String): Boolean =
    author.isNotBlank() && author.trim() == writer.trim() && this.title.trim() == title.trim()

internal fun relatedBoardBooks(book: RankedBook, books: List<RankedBook>): List<RankedBook> =
    books.filter { it.platform == book.platform && it.id != book.id }
        .distinctBy { it.compositeId }
        .sortedByDescending { book.category.isNotBlank() && it.category == book.category }
        .take(4)

internal sealed interface ReaderCommentsState {
    data object Collapsed : ReaderCommentsState
    data object Loading : ReaderCommentsState
    data object Failed : ReaderCommentsState
    data class Loaded(val items: List<ReaderComment>) : ReaderCommentsState
}

internal enum class SourceSearchOutcome { NOT_STARTED, SEARCHING, STOPPED, SEARCH_FAILED, NO_SOURCES, ALL_REQUESTS_FAILED, NO_MATCH }

internal enum class DetailActionState { ON_SHELF, ADDING, RESELECT, READY, SEARCHING, TERMINAL }

internal data class LocalBookEdit(val original: Book, val saving: Boolean = false, val failed: Boolean = false) {
    fun canSave(title: String, author: String) =
        !saving && original.sourceType.isLocalFile && title.isNotBlank() &&
            (title.trim() != original.title || author.trim() != original.author)
}

internal data class BookDetailUiState(
    val comments: ReaderCommentsState = ReaderCommentsState.Collapsed,
    val isLoading: Boolean = true,
    val shelfDetail: ShelfBookDetail? = null,
    val bookmarks: List<Bookmark> = emptyList(),
    val highlightNotes: List<HighlightNote> = emptyList(),
    val rankedDetail: RankedBookDetail? = null,
    /** A DaoSearch work that is not on our boards. */
    val work: InsightBook? = null,
    /** The other name that led to [matchedGroup]. */
    val matchedAlias: String? = null,
    val matchedGroup: OnlineSearchGroup? = null,
    val doneSources: Int = 0,
    val totalSources: Int = 0,
    val failedSources: Int = 0,
    val searchFinished: Boolean = true,
    val searchPaused: Boolean = false,
    val searchAttempted: Boolean = false,
    /** The search itself threw; distinct from sources that answered with errors. */
    val searchFailed: Boolean = false,
    val searchStopped: Boolean = false,
    val searchSlow: Boolean = false,
    val addError: String? = null,
    val sourceSheetOpen: Boolean = false,
    val sourceSelection: SourceSelectionState = SourceSelectionState(),
    val isAdding: Boolean = false,
    val tocSheetOpen: Boolean = false,
    val tocLoading: Boolean = false,
    val tocChapters: List<Chapter> = emptyList(),
    val tocError: String? = null,
    val changeSourceSheetOpen: Boolean = false,
    val changeSourceSearchState: OnlineSearchState? = null,
    val currentSourceId: String? = null,
    val isChangingSource: Boolean = false,
    val changeSourceError: String? = null,
    val editor: LocalBookEdit? = null,
) {
    fun identityChanged(detail: ShelfBookDetail): Boolean = shelfDetail?.let {
        it.book.title != detail.book.title || it.book.author != detail.book.author ||
            (it.platformKey != detail.platformKey && detail.platformKey != null &&
                rankedDetail != null && rankedDetail.book.compositeId != detail.platformKey)
    } == true

    // Remove every fallback associated with the previous work in the same frame as the edit.
    fun withShelfDetail(detail: ShelfBookDetail): BookDetailUiState = if (identityChanged(detail)) {
        copy(shelfDetail = detail, rankedDetail = null, work = null, comments = ReaderCommentsState.Collapsed)
    } else copy(shelfDetail = detail)

    val existingBookId: String?
        get() = shelfDetail?.book?.id ?: matchedGroup?.shelfBookId

    val actionState: DetailActionState
        get() = when {
            existingBookId != null -> DetailActionState.ON_SHELF
            isAdding -> DetailActionState.ADDING
            selectedHitMissing -> DetailActionState.RESELECT
            activeHit != null -> DetailActionState.READY
            !searchFinished -> DetailActionState.SEARCHING
            else -> DetailActionState.TERMINAL
        }
    val activeHit: OnlineSearchHit?
        get() = sourceSelection.resolveActiveHit(matchedGroup?.hits.orEmpty())

    val selectedHitMissing: Boolean
        get() = sourceSelection.selectedHitMissing

    /**
     * Keep the platform link in the source row when local reading occupies the bottom bar.
     */
    val originalSiteInSourceRow: Boolean
        get() = rankedDetail != null && actionState in setOf(DetailActionState.ON_SHELF, DetailActionState.READY)

    /** The bottom bar offers the original site (with retry) only when the remote search ended without a match. */
    val originalSiteInBottomBar: Boolean
        get() = rankedDetail != null && !originalSiteInSourceRow

    /** What the source row says when there is no candidate; checked top-down. */
    val sourceSearchOutcome: SourceSearchOutcome
        get() = when {
            !searchAttempted -> SourceSearchOutcome.NOT_STARTED
            !searchFinished -> SourceSearchOutcome.SEARCHING
            searchStopped -> SourceSearchOutcome.STOPPED
            searchFailed -> SourceSearchOutcome.SEARCH_FAILED
            totalSources == 0 -> SourceSearchOutcome.NO_SOURCES
            failedSources >= totalSources -> SourceSearchOutcome.ALL_REQUESTS_FAILED
            else -> SourceSearchOutcome.NO_MATCH
        }

    val canStartSourceSearch: Boolean
        get() = (rankedDetail != null || work != null) && searchFinished && !isAdding && existingBookId == null

    fun withSearchEnded(stopped: Boolean = false): BookDetailUiState = copy(
        searchFinished = true, searchSlow = false, searchPaused = false, searchStopped = stopped,
    )

    /** Start or retry: clears progress, candidates, choice and the failure flag. */
    fun withSearchStarted(): BookDetailUiState = copy(
        matchedGroup = null,
        matchedAlias = null,
        doneSources = 0,
        totalSources = 0,
        failedSources = 0,
        searchFinished = false,
        searchPaused = false,
        searchAttempted = true,
        searchFailed = false,
        searchStopped = false,
        searchSlow = false,
        addError = null,
        sourceSheetOpen = false,
        sourceSelection = sourceSelection.reset(),
    )

    /** The search threw; candidates already received and the manual choice stay usable. */
    fun withSearchFailed(): BookDetailUiState = withSearchEnded().copy(searchFailed = true)

    /** Applies one search update; a manual selection stays locked to its sourceId + bookUrl. */
    fun withSearchUpdate(matched: OnlineSearchGroup?, state: OnlineSearchState): BookDetailUiState = copy(
        matchedGroup = matched,
        matchedAlias = state.alias,
        doneSources = state.doneSources,
        totalSources = state.totalSources,
        failedSources = state.failedSources,
        searchFinished = state.finished,
        searchPaused = state.paused,
        sourceSelection = sourceSelection.onHitsUpdated(matched?.hits.orEmpty()),
    )
}

@HiltViewModel
internal class BookDetailViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    savedStateHandle: SavedStateHandle,
    private val bookDetailRepository: BookDetailRepository,
    private val annotationRepository: AnnotationRepository,
    private val discoveryRepository: DiscoveryRepository,
    val insights: com.yuejing.reader.core.data.DiscoveryInsights,
    private val onlineBookRepository: OnlineBookRepository,
    private val commentsRepository: ReaderCommentsRepository,
) : ViewModel() {
    private var editionKey: Triple<Long, String?, String?>? = null
    private var editionState = androidx.compose.runtime.mutableStateOf(InlineEdition())

    fun edition(revision: Long, source: String?, id: String?): androidx.compose.runtime.MutableState<InlineEdition> {
        val key = Triple(revision, source, id)
        if (editionKey != key) {
            editionKey = key
            editionState = androidx.compose.runtime.mutableStateOf(InlineEdition())
        }
        return editionState
    }
    private val route: BookDetailRoute = savedStateHandle.toRoute<BookDetailRoute>()
    private val _uiState = MutableStateFlow(BookDetailUiState())
    val uiState: StateFlow<BookDetailUiState> = _uiState.asStateFlow()

    private val _toastEvents = Channel<String>(Channel.BUFFERED)
    val toastEvents = _toastEvents.receiveAsFlow()

    private var searchGate: DetailSearchGate? = null
    private var searchJob: Job? = null
    private var slowSearchJob: Job? = null
    private var searchGeneration = 0
    private var changeSourceJob: Job? = null
    private var shelfRankingJob: Job? = null

    init {
        loadDetail()
        viewModelScope.launch {
            uiState.map { it.shelfDetail?.book?.id }.distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest
                bookDetailRepository.observeDetail(id).collect { detail ->
                    if (detail == null) return@collect
                    if (_uiState.value.shelfDetail?.book?.id == id) updateShelfDetail(detail)
                }
            }
        }
    }

    private var commentsJob: Job? = null
    private var bookmarkJob: Job? = null
    private var highlightJob: Job? = null

    fun editLocalBook() {
        val book = _uiState.value.shelfDetail?.book?.takeIf { it.sourceType.isLocalFile } ?: return
        _uiState.update { it.copy(editor = LocalBookEdit(book)) }
    }

    fun dismissEditor() {
        _uiState.update { if (it.editor?.saving == true) it else it.copy(editor = null) }
    }

    fun saveLocalBook(title: String, author: String) {
        val edit = _uiState.value.editor ?: return
        if (!edit.canSave(title, author)) return
        _uiState.update { it.copy(editor = edit.copy(saving = true, failed = false)) }
        viewModelScope.launch {
            val saved = try {
                bookDetailRepository.editLocalBook(edit.original, title, author)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            _uiState.update { it.copy(editor = if (saved) null else edit.copy(failed = true)) }
        }
    }

    fun setCommentsExpanded(expanded: Boolean) {
        val book = _uiState.value.rankedDetail?.book ?: return
        if (!expanded) {
            commentsJob?.cancel()
            _uiState.update { it.copy(comments = ReaderCommentsState.Collapsed) }
            return
        }
        if (commentsJob?.isActive == true) return
        _uiState.update { it.copy(comments = ReaderCommentsState.Loading) }
        commentsJob = viewModelScope.launch {
            val result = try {
                ReaderCommentsState.Loaded(commentsRepository.load(book))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ReaderCommentsState.Failed
            }
            _uiState.update {
                if (it.rankedDetail?.book?.compositeId == book.compositeId) it.copy(comments = result) else it
            }
        }
    }

    private fun loadDetail() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true) }
            val bookId = route.bookId
            val shelf = bookId?.takeIf(String::isNotBlank)?.let { bookDetailRepository.load(it) }
            if (shelf != null) {
                _uiState.update { it.copy(isLoading = false, shelfDetail = shelf) }
                loadShelfExtras(shelf.book.id)
                matchShelfRanking(shelf)
                return@launch
            }
            val work = route.work?.let { runCatching { Json.decodeFromString<InsightBook>(it) }.getOrNull() }
            // Works on our own boards keep the richer page.
            val rankedId = route.rankedBookId ?: work?.takeIf { w -> DiscoveryPlatform.entries.any { it.id == w.source } }
                ?.let { "${it.source}:${it.id}" }
            if (!rankedId.isNullOrBlank()) {
                val found = discoveryRepository.findRankedBook(rankedId)?.let { (board, book) ->
                    showIfOnShelf(book.title, book.author)
                    rankedDetail(board, book)
                }
                _uiState.update {
                    it.copy(
                        isLoading = found == null && work != null,
                        rankedDetail = found,
                    )
                }
                // Source lookup fans out across many providers; wait for an explicit tap.
            }
            if (work != null && _uiState.value.rankedDetail == null) {
                showIfOnShelf(work.title, work.author)
                _uiState.update { it.copy(isLoading = false, work = work) }
            } else {
                _uiState.update { it.copy(isLoading = false) }
            }
        }
    }

    private fun updateShelfDetail(detail: ShelfBookDetail) {
        val current = _uiState.getAndUpdate { it.withShelfDetail(detail) }
        if (current.identityChanged(detail)) {
            commentsJob?.cancel()
            matchShelfRanking(detail)
        }
    }

    private fun matchShelfRanking(shelf: ShelfBookDetail) {
        shelfRankingJob?.cancel()
        shelfRankingJob = viewModelScope.launch {
            val found = DiscoveryPlatform.entries.firstNotNullOfOrNull { platform ->
                discoveryRepository.observeBoards(platform).first().firstNotNullOfOrNull { board ->
                    board.books.firstOrNull {
                        (shelf.platformKey == null || it.compositeId == shelf.platformKey) &&
                            it.matchesShelfWork(shelf.book.title, shelf.book.author)
                    }?.let { rankedDetail(board, it) }
                }
            }
            _uiState.update { current ->
                val visible = current.shelfDetail
                if (visible?.book?.id != shelf.book.id || current.identityChanged(shelf) ||
                    (visible.platformKey != null && visible.platformKey != found?.book?.compositeId)
                ) current else current.copy(rankedDetail = found)
            }
        }
    }

    private suspend fun rankedDetail(board: BookBoard, book: RankedBook): RankedBookDetail {
        val pool = discoveryRepository.observeBoards(book.platform).first().flatMap { it.books }
            .distinctBy { it.compositeId }.filterNot { it.compositeId == book.compositeId }
        val authorBooks = pool.filter { book.author.isNotBlank() && book.author !in setOf("未知", "佚名") &&
            it.author.trim() == book.author.trim() }.take(4)
        val sameGenre = pool.filter { it !in authorBooks && book.category.isNotBlank() && it.category == book.category }
            .sortedByDescending { it.tags.intersect(book.tags.toSet()).size }
        val related = if (sameGenre.size >= 4) sameGenre.take(4)
            else relatedBoardBooks(book, board.books.filterNot { it in authorBooks })
        return RankedBookDetail(book, board.name, related, authorBooks)
    }

    private suspend fun showIfOnShelf(title: String, author: String) {
        val loaded = bookDetailRepository.findOnShelf(title, author) ?: return
        _uiState.update { it.copy(shelfDetail = loaded) }
        loadShelfExtras(loaded.book.id)
    }

    /** Other names known for the book; none without a connection, so the search simply ends as before. */
    private suspend fun aliases(source: String, id: String): List<String> = try {
        insights.load("book", mapOf("source" to source, "id" to id, "prefetch" to "true")).book?.aliases.orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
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
            val refreshed = bookDetailRepository.load(bookId) ?: return@launch
            if (_uiState.value.shelfDetail == state.shelfDetail) {
                updateShelfDetail(refreshed)
                loadShelfExtras(bookId)
            }
        }
    }

    private fun loadShelfExtras(bookId: String) {
        bookmarkJob?.cancel()
        bookmarkJob = viewModelScope.launch {
            annotationRepository.observeBookmarks(bookId).collect { list ->
                _uiState.update { it.copy(bookmarks = list.filterNot { item -> item.isDeleted }) }
            }
        }
        highlightJob?.cancel()
        highlightJob = viewModelScope.launch {
            annotationRepository.observeHighlights(bookId).collect { list ->
                _uiState.update { it.copy(highlightNotes = list.filterNot { item -> item.isDeleted }) }
            }
        }
    }

    private fun startSourceSearch(title: String, author: String, source: String, id: String) {
        val generation = ++searchGeneration
        searchJob?.cancel()
        slowSearchJob?.cancel()
        _uiState.update { it.withSearchStarted() }
        slowSearchJob = viewModelScope.launch {
            delay(8_000)
            if (generation == searchGeneration) _uiState.update {
                it.copy(searchSlow = !it.searchFinished && it.activeHit == null)
            }
        }
        val gate = DetailSearchGate()
        searchGate = gate
        searchJob = viewModelScope.launch {
            onlineBookRepository.searchDetail(title, author, source == DiscoveryPlatform.JJWXC.id, gate) { aliases(source, id) }
                .map { it.groups.firstOrNull() to it }
                // Only search errors land here; shelf loading below is handled on its own.
                .catch { e ->
                    if (e is CancellationException) throw e
                    if (generation == searchGeneration) _uiState.update { it.withSearchFailed() }
                }
                .collect { (matched, state) ->
                    if (generation != searchGeneration) return@collect
                    _uiState.update { it.withSearchUpdate(matched, state) }
                    val shelfBookId = matched?.shelfBookId
                    if (shelfBookId != null && _uiState.value.shelfDetail == null) {
                        // Already on the shelf: show it as such and stop searching instead of adding again.
                        // A failed load keeps the candidates; "开始阅读" still opens the existing shelf id.
                        val loaded = try {
                            bookDetailRepository.load(shelfBookId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        if (loaded != null && generation == searchGeneration) {
                            _uiState.update { it.copy(shelfDetail = loaded, sourceSheetOpen = false) }
                            loadShelfExtras(shelfBookId)
                            finishSearch()
                        }
                    }
                }
        }
    }

    fun continueSearch() {
        if (_uiState.value.searchPaused && !_uiState.value.isAdding) searchGate?.continueAll()
    }

    fun retrySourceSearch() {
        if (!_uiState.value.canStartSourceSearch) return
        _uiState.value.rankedDetail?.book?.let { startSourceSearch(it.title, it.author, it.platform.id, it.id) }
            ?: _uiState.value.work?.let { startSourceSearch(it.title, it.author, it.source, it.id) }
    }

    fun stopSourceSearch() {
        val state = _uiState.value
        if (state.searchFinished || state.isAdding) return
        finishSearch(stopped = true)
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

    fun openTocSheet() {
        val bookId = _uiState.value.shelfDetail?.book?.id ?: return
        _uiState.update {
            it.copy(
                tocSheetOpen = true,
                tocLoading = it.tocChapters.isEmpty(),
                tocError = null,
            )
        }
        viewModelScope.launch {
            try {
                val chapters = bookDetailRepository.loadChapters(bookId)
                _uiState.update {
                    it.copy(
                        tocLoading = false,
                        tocChapters = chapters,
                        tocError = null,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        tocLoading = false,
                        tocError = e.userMessage(appContext),
                    )
                }
            }
        }
    }

    fun dismissTocSheet() {
        _uiState.update { it.copy(tocSheetOpen = false, tocError = null) }
    }

    fun openChangeSource() {
        val shelf = _uiState.value.shelfDetail ?: return
        if (shelf.book.sourceType != SourceType.BOOK_SOURCE) return
        val bookId = shelf.book.id
        changeSourceJob?.cancel()
        _uiState.update {
            it.copy(
                changeSourceSheetOpen = true,
                isChangingSource = false,
                changeSourceError = null,
                changeSourceSearchState = OnlineSearchState(
                    keyword = shelf.book.title,
                    groups = emptyList(),
                    doneSources = 0,
                    totalSources = 0,
                    failedSources = 0,
                    finished = false,
                ),
            )
        }
        viewModelScope.launch {
            val currentId = runCatching { onlineBookRepository.currentSourceId(bookId) }.getOrNull()
            _uiState.update { it.copy(currentSourceId = currentId) }
        }
        changeSourceJob = viewModelScope.launch {
            onlineBookRepository.findSources(bookId)
                .catch { e ->
                    if (e is CancellationException) throw e
                    _uiState.update { state ->
                        state.copy(
                            changeSourceError = e.userMessage(appContext),
                            changeSourceSearchState = state.changeSourceSearchState?.copy(finished = true),
                        )
                    }
                }
                .collect { searchState ->
                    _uiState.update { it.copy(changeSourceSearchState = searchState) }
                }
        }
    }

    fun dismissChangeSource() {
        if (_uiState.value.isChangingSource) return
        changeSourceJob?.cancel()
        changeSourceJob = null
        _uiState.update {
            it.copy(
                changeSourceSheetOpen = false,
                changeSourceError = null,
            )
        }
    }

    fun selectChangeSource(hit: OnlineSearchHit) {
        val state = _uiState.value
        val bookId = state.shelfDetail?.book?.id ?: return
        if (state.isChangingSource || hit.sourceId == state.currentSourceId) return
        viewModelScope.launch {
            _uiState.update { it.copy(isChangingSource = true, changeSourceError = null) }
            try {
                onlineBookRepository.changeSource(bookId, hit)
                changeSourceJob?.cancel()
                changeSourceJob = null
                val refreshed = bookDetailRepository.load(bookId)
                _uiState.update { current ->
                    current.copy(
                        changeSourceSheetOpen = false,
                        isChangingSource = false,
                        changeSourceError = null,
                        currentSourceId = hit.sourceId,
                        shelfDetail = refreshed ?: current.shelfDetail,
                        tocChapters = emptyList(),
                    )
                }
                refreshed?.let { loadShelfExtras(bookId) }
                _toastEvents.trySend(SOURCE_CHANGED_SIGNAL)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isChangingSource = false,
                        changeSourceError = e.userMessage(appContext),
                    )
                }
            }
        }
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
            finishSearch()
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

        // Lock the source and URL before yielding; late results and rapid taps cannot change it.
        _uiState.update { it.copy(isAdding = true, addError = null, sourceSelection = it.sourceSelection.onUserSelect(hit)) }
        viewModelScope.launch {
            try {
                val newBookId = onlineBookRepository.addToShelf(hit)
                // Late search results must not overwrite the shelved state.
                finishSearch()
                _uiState.update { it.copy(matchedGroup = group.copy(shelfBookId = newBookId)) }
                val loaded = try {
                    bookDetailRepository.load(newBookId)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                _uiState.update {
                    it.copy(
                        isAdding = false,
                        sourceSheetOpen = false,
                        shelfDetail = loaded ?: it.shelfDetail,
                        matchedGroup = it.matchedGroup?.copy(shelfBookId = newBookId),
                    )
                }
                loaded?.let { loadShelfExtras(newBookId) }
                if (openReaderAfter) {
                    onOpenReader(newBookId)
                } else {
                    _toastEvents.trySend(ADDED_SIGNAL)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isAdding = false, addError = e.userMessage(appContext)) }
                _toastEvents.trySend(e.userMessage(appContext))
            }
        }
    }

    /** Stops the search and drops its late results; the UI never stays in "searching". */
    private fun finishSearch(stopped: Boolean = false) {
        searchGeneration++
        slowSearchJob?.cancel()
        slowSearchJob = null
        searchJob?.cancel()
        searchJob = null
        searchGate = null
        _uiState.update { it.withSearchEnded(stopped) }
    }

    override fun onCleared() {
        searchJob?.cancel()
        changeSourceJob?.cancel()
        commentsJob?.cancel()
        bookmarkJob?.cancel()
        highlightJob?.cancel()
        super.onCleared()
    }

    companion object {
        const val ADDED_SIGNAL = "__ADDED_TO_SHELF__"
        const val SOURCE_INVALID_SIGNAL = "__SELECTED_SOURCE_INVALID__"
        const val SOURCE_CHANGED_SIGNAL = "__SOURCE_CHANGED__"
    }
}
