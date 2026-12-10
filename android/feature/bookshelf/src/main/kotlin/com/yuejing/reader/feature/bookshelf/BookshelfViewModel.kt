package com.yuejing.reader.feature.bookshelf

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yuejing.reader.core.data.BookshelfRepository
import com.yuejing.reader.core.data.searchShelf
import com.yuejing.reader.core.data.sortShelf
import com.yuejing.reader.core.datastore.BookshelfPreferencesDataSource
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfGroup
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.ShelfViewMode
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VolumeChapterGroup(
    val volumeTitle: String?,
    val chapters: List<Chapter>,
)

data class BookshelfUiState(
    val shelfItems: List<ShelfItem> = emptyList(),
    val searchResults: List<ShelfItem.BookItem> = emptyList(),
    val allGroups: List<ShelfGroup> = emptyList(),
    val allBookIds: Set<String> = emptySet(),
    val viewMode: ShelfViewMode = ShelfViewMode.GRID,
    val sortOrder: ShelfSortOrder = ShelfSortOrder.RECENT_READ,
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isManaging: Boolean = false,
    val selectedBookIds: Set<String> = emptySet(),
    val allSelectedPinned: Boolean = false,
    val openGroup: ShelfItem.GroupItem? = null,
    val tocBook: Book? = null,
    val tocVolumeGroups: List<VolumeChapterGroup> = emptyList(),
)

private data class InteractionState(
    val isSearching: Boolean = false,
    val searchQuery: String = "",
    val isManaging: Boolean = false,
    val selectedBookIds: Set<String> = emptySet(),
    val openGroupId: String? = null,
    val tocBook: Book? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class BookshelfViewModel @Inject constructor(
    private val bookshelfRepository: BookshelfRepository,
    private val preferencesDataSource: BookshelfPreferencesDataSource,
) : ViewModel() {

    private val interaction = MutableStateFlow(InteractionState())

    private val tocChapters = interaction.flatMapLatest { state ->
        val book = state.tocBook
        if (book == null) flowOf(emptyList()) else bookshelfRepository.observeChapters(book.id)
    }

    val uiState: StateFlow<BookshelfUiState> = combine(
        bookshelfRepository.observeShelfItems(),
        preferencesDataSource.viewMode,
        preferencesDataSource.sortOrder,
        interaction,
        tocChapters,
    ) { rawItems, viewMode, sortOrder, ui, chapters ->
        val sortedItems = sortShelf(rawItems, sortOrder)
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
            searchResults = searchResults,
            allGroups = allGroups,
            allBookIds = allBookIds,
            viewMode = viewMode,
            sortOrder = sortOrder,
            isSearching = ui.isSearching,
            searchQuery = ui.searchQuery,
            isManaging = ui.isManaging,
            selectedBookIds = validSelection,
            allSelectedPinned = allSelectedPinned,
            openGroup = openGroup,
            tocBook = ui.tocBook,
            tocVolumeGroups = groupChaptersByVolume(chapters),
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BookshelfUiState(),
    )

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

    fun openToc(book: Book) {
        interaction.update { it.copy(tocBook = book) }
    }

    fun closeToc() {
        interaction.update { it.copy(tocBook = null) }
    }

    fun mergeIntoNewGroup(draggedBookId: String, targetBookId: String) {
        if (draggedBookId == targetBookId) return
        viewModelScope.launch {
            bookshelfRepository.mergeIntoNewGroup(draggedBookId, targetBookId)
        }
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

internal fun groupChaptersByVolume(chapters: List<Chapter>): List<VolumeChapterGroup> {
    if (chapters.isEmpty()) return emptyList()
    val groups = mutableListOf<VolumeChapterGroup>()
    var currentVolume = chapters.first().volumeTitle?.takeIf { it.isNotBlank() }
    var currentList = mutableListOf<Chapter>()

    for (chapter in chapters) {
        val vol = chapter.volumeTitle?.takeIf { it.isNotBlank() }
        if (vol != currentVolume && currentList.isNotEmpty()) {
            groups += VolumeChapterGroup(currentVolume, currentList)
            currentVolume = vol
            currentList = mutableListOf()
        }
        currentList += chapter
    }
    if (currentList.isNotEmpty()) {
        groups += VolumeChapterGroup(currentVolume, currentList)
    }
    return groups
}
