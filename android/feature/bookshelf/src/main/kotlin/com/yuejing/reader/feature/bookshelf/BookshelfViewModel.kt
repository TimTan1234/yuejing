package com.yuejing.reader.feature.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookDetailRepository
import com.yuejing.reader.core.data.BookshelfCoverRepository
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.data.OnlineBookRepository
import com.yuejing.reader.core.data.DiscoveryRepository
import com.yuejing.reader.core.data.serialUnreadCount
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.SourceType
import kotlinx.coroutines.flow.onStart
import com.yuejing.reader.core.data.searchShelf
import com.yuejing.reader.core.data.sortShelf
import com.yuejing.reader.core.datastore.BookshelfPreferencesDataSource
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfGroup
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.ShelfViewMode
import com.yuejing.reader.core.model.ShelfWallpaper
import com.yuejing.reader.core.model.UpdateSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BookshelfUiState(
    val shelfItems: List<ShelfItem> = emptyList(),
    val recentReadingBook: ShelfItem.BookItem? = null,
    val searchResults: List<ShelfItem.BookItem> = emptyList(),
    val allGroups: List<ShelfGroup> = emptyList(),
    val allBookIds: Set<String> = emptySet(),
    val viewMode: ShelfViewMode = ShelfViewMode.GRID,
    val sortOrder: ShelfSortOrder = ShelfSortOrder.RECENT_READ,
    val wallpaper: ShelfWallpaper = ShelfWallpaper.STARLIGHT,
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isManaging: Boolean = false,
    val selectedBookIds: Set<String> = emptySet(),
    val allSelectedPinned: Boolean = false,
    val openGroup: ShelfItem.GroupItem? = null,
    val isRefreshing: Boolean = false,
)

private data class ShelfPrefs(
    val viewMode: ShelfViewMode = ShelfViewMode.GRID,
    val sortOrder: ShelfSortOrder = ShelfSortOrder.RECENT_READ,
    val wallpaper: ShelfWallpaper = ShelfWallpaper.STARLIGHT,
)

private data class InteractionState(
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isManaging: Boolean = false,
    val selectedBookIds: Set<String> = emptySet(),
    val openGroupId: String? = null,
)

@HiltViewModel
class BookshelfViewModel @Inject constructor(
    discovery: DiscoveryRepository,
    private val bookshelfRepository: BookshelfRepository,
    private val coverRepository: BookshelfCoverRepository,
    private val onlineBookRepository: OnlineBookRepository,
    private val bookDetailRepository: BookDetailRepository,
    private val preferencesDataSource: BookshelfPreferencesDataSource,
) : ViewModel() {

    val platformKeys = bookshelfRepository.platformKeys(discovery).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())
    private val interaction = MutableStateFlow(InteractionState())
    private val _isRefreshing = MutableStateFlow(false)
    private val _updateEvents = Channel<UpdateSummary>(Channel.BUFFERED)
    val updateEvents = _updateEvents.receiveAsFlow()
    private val _cachingAlreadyEvents = Channel<Unit>(Channel.BUFFERED)
    val cachingAlreadyEvents = _cachingAlreadyEvents.receiveAsFlow()

    private val shelfPrefs = combine(
        preferencesDataSource.viewMode,
        preferencesDataSource.sortOrder,
        preferencesDataSource.wallpaper,
        ::ShelfPrefs,
    )

    private val serialStatuses = combine(
        DiscoveryPlatform.entries.map { discovery.observeBoards(it) },
    ) { platforms ->
        platforms.flatMap { boards -> boards.flatMap { it.books } }
            .filter { it.author.isNotBlank() && it.status.isNotBlank() }
            .associate { (it.title.trim() to it.author.trim()) to it.status }
    }.onStart { emit(emptyMap()) }

    private val shelfItems = bookshelfRepository.observeShelfItems().combine(serialStatuses) { items, statuses ->
        fun withUnread(item: ShelfItem.BookItem): ShelfItem.BookItem {
            val book = item.book
            if (book.sourceType != SourceType.BOOK_SOURCE) return item
            val status = statuses[book.title.trim() to book.author.trim()] ?: item.sourceKind
            return item.copy(unreadChapters = serialUnreadCount(
                status, book.totalChapters, item.progressChapterIndex, book.readStatus == ReadStatus.FINISHED,
            ))
        }
        items.map { item ->
            when (item) {
                is ShelfItem.BookItem -> withUnread(item)
                is ShelfItem.GroupItem -> item.copy(books = item.books.map(::withUnread))
            }
        }
    }

    val uiState: StateFlow<BookshelfUiState> = combine(
        shelfItems,
        shelfPrefs,
        interaction,
        _isRefreshing,
    ) { rawItems, prefs, ui, isRefreshing ->
        val sortedItems = sortShelf(rawItems, prefs.sortOrder)
        val allBookItems = sortedItems.flatMap { item ->
            when (item) {
                is ShelfItem.BookItem -> listOf(item)
                is ShelfItem.GroupItem -> item.books
            }
        }
        val allBookIds = allBookItems.mapTo(LinkedHashSet()) { it.book.id }
        val validSelection = ui.selectedBookIds.intersect(allBookIds)
        val allSelectedPinned = validSelection.isNotEmpty() && allBookItems
            .filter { it.book.id in validSelection }
            .all { it.book.isPinned }

        val recentReadingBook = allBookItems
            .filter { it.book.lastReadAt != null && it.progressPercent != null }
            .maxByOrNull { it.book.lastReadAt!! }

        val allGroups = sortedItems.filterIsInstance<ShelfItem.GroupItem>().map { it.group }
        val openGroup = ui.openGroupId?.let { id ->
            sortedItems.filterIsInstance<ShelfItem.GroupItem>().firstOrNull { it.group.id == id }
        }
        val searchResults = if (ui.isSearching && ui.searchQuery.isNotBlank()) {
            searchShelf(sortedItems, ui.searchQuery)
        } else {
            emptyList()
        }

        BookshelfUiState(
            shelfItems = sortedItems,
            recentReadingBook = recentReadingBook,
            searchResults = searchResults,
            allGroups = allGroups,
            allBookIds = allBookIds,
            viewMode = prefs.viewMode,
            sortOrder = prefs.sortOrder,
            wallpaper = prefs.wallpaper,
            isSearching = ui.isSearching,
            searchQuery = ui.searchQuery,
            isManaging = ui.isManaging,
            selectedBookIds = validSelection,
            allSelectedPinned = allSelectedPinned,
            openGroup = openGroup,
            isRefreshing = isRefreshing,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BookshelfUiState(),
    )

    fun refreshUpdates() {
        if (_isRefreshing.value) return
        viewModelScope.launch {
            _isRefreshing.value = true
            try {
                val summary = onlineBookRepository.checkUpdates(force = true)
                _updateEvents.send(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _updateEvents.send(UpdateSummary(checked = 0, updatedBooks = 0, failed = 1))
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    fun startCacheAll(bookId: String) {
        viewModelScope.launch {
            val from = bookDetailRepository.load(bookId)?.progressChapterIndex ?: 0
            if (!onlineBookRepository.startCaching(bookId, from, null)) {
                _cachingAlreadyEvents.send(Unit)
            }
        }
    }

    fun cancelCaching(bookId: String) {
        onlineBookRepository.cancelCaching(bookId)
    }

    suspend fun scrapeCover(bookId: String, bookLink: String) = coverRepository.scrape(bookId, bookLink)

    fun toggleViewMode() {
        val next = when (uiState.value.viewMode) {
            ShelfViewMode.GRID -> ShelfViewMode.LIST
            ShelfViewMode.LIST -> ShelfViewMode.GRID
        }
        viewModelScope.launch {
            preferencesDataSource.setViewMode(next)
        }
    }

    fun setSortOrder(order: ShelfSortOrder) {
        viewModelScope.launch {
            preferencesDataSource.setSortOrder(order)
        }
    }

    fun setWallpaper(wallpaper: ShelfWallpaper) {
        viewModelScope.launch {
            preferencesDataSource.setWallpaper(wallpaper)
        }
    }

    fun openSearch() {
        interaction.update {
            it.copy(
                isSearching = true,
                isManaging = false,
                selectedBookIds = emptySet(),
            )
        }
    }

    fun updateSearchQuery(query: String) {
        interaction.update { it.copy(searchQuery = query) }
    }

    fun closeSearch() {
        interaction.update { it.copy(isSearching = false, searchQuery = "") }
    }

    fun enterManageMode() {
        interaction.update {
            it.copy(
                isManaging = true,
                isSearching = false,
                searchQuery = "",
                selectedBookIds = emptySet(),
                openGroupId = null,
            )
        }
    }

    fun exitManageMode() {
        interaction.update { it.copy(isManaging = false, selectedBookIds = emptySet()) }
    }

    fun toggleBookSelection(bookId: String) {
        interaction.update { state ->
            val next = state.selectedBookIds.toMutableSet()
            if (!next.add(bookId)) next.remove(bookId)
            state.copy(selectedBookIds = next)
        }
    }

    fun toggleGroupSelection(groupItem: ShelfItem.GroupItem) {
        val memberIds = groupItem.books.map { it.book.id }
        interaction.update { state ->
            val next = state.selectedBookIds.toMutableSet()
            val allSelected = memberIds.all { it in next }
            if (allSelected) {
                next.removeAll(memberIds.toSet())
            } else {
                next.addAll(memberIds)
            }
            state.copy(selectedBookIds = next)
        }
    }

    fun toggleSelectAll() {
        val allIds = uiState.value.allBookIds
        interaction.update { state ->
            val allSelected = allIds.isNotEmpty() && state.selectedBookIds.size == allIds.size
            state.copy(selectedBookIds = if (allSelected) emptySet() else allIds)
        }
    }

    fun openGroup(groupId: String) {
        interaction.update { it.copy(openGroupId = groupId) }
    }

    fun closeGroup() {
        interaction.update { it.copy(openGroupId = null) }
    }

    fun createGroupAndMove(name: String, bookIds: Collection<String>) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || bookIds.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.createGroup(trimmed, bookIds)
            exitManageModeIfActive()
        }
    }

    fun moveToGroup(bookIds: Collection<String>, groupId: String) {
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.moveToGroup(bookIds, groupId)
            exitManageModeIfActive()
        }
    }

    fun removeFromGroup(bookIds: Collection<String>) {
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.removeFromGroup(bookIds)
        }
    }

    fun renameGroup(groupId: String, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.renameGroup(groupId, trimmed)
        }
    }

    fun setBooksPinned(bookIds: Collection<String>, pinned: Boolean) {
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.setBooksPinned(bookIds, pinned)
            exitManageModeIfActive()
        }
    }

    fun setGroupPinned(groupId: String, pinned: Boolean) {
        viewModelScope.launch {
            bookshelfRepository.setGroupPinned(groupId, pinned)
        }
    }

    fun setReadStatus(bookIds: Collection<String>, status: ReadStatus) {
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.setReadStatus(bookIds, status)
            exitManageModeIfActive()
        }
    }

    fun removeFromShelf(bookIds: Collection<String>, deleteFiles: Boolean) {
        if (bookIds.isEmpty()) return
        viewModelScope.launch {
            bookshelfRepository.removeFromShelf(bookIds, deleteFiles)
            exitManageModeIfActive()
        }
    }

    private fun exitManageModeIfActive() {
        if (interaction.value.isManaging) {
            exitManageMode()
        }
    }
}
