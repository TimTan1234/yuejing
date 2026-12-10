package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.ShelfViewMode
import com.yuejing.reader.core.model.SourceType

@Composable
fun BookshelfScreen(modifier: Modifier = Modifier) {
    val viewModel: BookshelfViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    BookshelfScreenContent(
        uiState = uiState,
        onToggleViewMode = viewModel::toggleViewMode,
        onSelectSortOrder = viewModel::setSortOrder,
        onOpenSearch = viewModel::openSearch,
        onSearchQueryChange = viewModel::updateSearchQuery,
        onCloseSearch = viewModel::closeSearch,
        onEnterManageMode = viewModel::enterManageMode,
        onExitManageMode = viewModel::exitManageMode,
        onToggleSelectAll = viewModel::toggleSelectAll,
        onToggleBookSelection = viewModel::toggleBookSelection,
        onToggleGroupSelection = viewModel::toggleGroupSelection,
        onBookClick = viewModel::openToc,
        onCloseToc = viewModel::closeToc,
        onOpenGroup = viewModel::openGroup,
        onCloseGroup = viewModel::closeGroup,
        onMergeIntoNewGroup = viewModel::mergeIntoNewGroup,
        onCreateGroupAndMove = viewModel::createGroupAndMove,
        onMoveToGroup = viewModel::moveToGroup,
        onRemoveFromGroup = viewModel::removeFromGroup,
        onRenameGroup = viewModel::renameGroup,
        onSetBooksPinned = viewModel::setBooksPinned,
        onSetGroupPinned = viewModel::setGroupPinned,
        onSetReadStatus = viewModel::setReadStatus,
        onRemoveFromShelf = viewModel::removeFromShelf,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookshelfScreenContent(
    uiState: BookshelfUiState,
    onToggleViewMode: () -> Unit,
    onSelectSortOrder: (ShelfSortOrder) -> Unit,
    onOpenSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onEnterManageMode: () -> Unit,
    onExitManageMode: () -> Unit,
    onToggleSelectAll: () -> Unit,
    onToggleBookSelection: (String) -> Unit,
    onToggleGroupSelection: (ShelfItem.GroupItem) -> Unit,
    onBookClick: (Book) -> Unit,
    onCloseToc: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onCloseGroup: () -> Unit,
    onMergeIntoNewGroup: (String, String) -> Unit,
    onCreateGroupAndMove: (String, Collection<String>) -> Unit,
    onMoveToGroup: (Collection<String>, String) -> Unit,
    onRemoveFromGroup: (Collection<String>) -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onSetBooksPinned: (Collection<String>, Boolean) -> Unit,
    onSetGroupPinned: (String, Boolean) -> Unit,
    onSetReadStatus: (Collection<String>, ReadStatus) -> Unit,
    onRemoveFromShelf: (Collection<String>, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var menuBook by remember { mutableStateOf<Pair<ShelfItem.BookItem, Boolean>?>(null) }
    var menuGroup by remember { mutableStateOf<ShelfItem.GroupItem?>(null) }
    var moveTargetBookIds by remember { mutableStateOf<Collection<String>?>(null) }
    var renameTargetGroup by remember { mutableStateOf<ShelfItem.GroupItem?>(null) }
    var detailsBook by remember { mutableStateOf<Book?>(null) }
    var removeTargetBookIds by remember { mutableStateOf<Collection<String>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        when {
            uiState.isManaging -> {
                val allSelected = uiState.allBookIds.isNotEmpty() &&
                    uiState.selectedBookIds.size == uiState.allBookIds.size
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.bookshelf_selected_count, uiState.selectedBookIds.size),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    actions = {
                        TextButton(onClick = onToggleSelectAll) {
                            Text(
                                text = stringResource(
                                    if (allSelected) {
                                        R.string.bookshelf_action_unselect_all
                                    } else {
                                        R.string.bookshelf_action_select_all
                                    },
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        TextButton(onClick = onExitManageMode) {
                            Text(
                                text = stringResource(R.string.bookshelf_action_done),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            }

            uiState.isSearching -> {
                SearchTopAppBar(
                    query = uiState.searchQuery,
                    onQueryChange = onSearchQueryChange,
                    onClose = onCloseSearch,
                )
            }

            else -> {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.bookshelf_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    actions = {
                        IconButton(onClick = onOpenSearch) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(R.string.bookshelf_action_search),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        IconButton(onClick = onToggleViewMode) {
                            val isGrid = uiState.viewMode == ShelfViewMode.GRID
                            Icon(
                                imageVector = if (isGrid) BookshelfIcons.ListView else BookshelfIcons.GridView,
                                contentDescription = stringResource(
                                    if (isGrid) {
                                        R.string.bookshelf_action_switch_to_list
                                    } else {
                                        R.string.bookshelf_action_switch_to_grid
                                    },
                                ),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenuExpanded = true }) {
                                Icon(
                                    imageVector = BookshelfIcons.Sort,
                                    contentDescription = stringResource(R.string.bookshelf_action_sort),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            SortDropdownMenu(
                                expanded = sortMenuExpanded,
                                currentOrder = uiState.sortOrder,
                                onDismiss = { sortMenuExpanded = false },
                                onSelect = { order ->
                                    sortMenuExpanded = false
                                    onSelectSortOrder(order)
                                },
                            )
                        }
                        TextButton(
                            enabled = uiState.shelfItems.isNotEmpty(),
                            onClick = onEnterManageMode,
                        ) {
                            Text(
                                text = stringResource(R.string.bookshelf_action_manage),
                                color = if (uiState.shelfItems.isNotEmpty()) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    },
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                )
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        Box(modifier = Modifier.weight(1f)) {
            when {
                uiState.isSearching && uiState.searchQuery.isNotBlank() -> {
                    BookshelfSearchResultList(
                        results = uiState.searchResults,
                        onBookClick = onBookClick,
                        onBookLongClick = { item ->
                            menuBook = item to (item.book.groupId != null)
                        },
                    )
                }

                uiState.shelfItems.isEmpty() -> {
                    BookshelfEmptyContent()
                }

                uiState.viewMode == ShelfViewMode.GRID -> {
                    BookshelfGridView(
                        items = uiState.shelfItems,
                        isManaging = uiState.isManaging,
                        selectedBookIds = uiState.selectedBookIds,
                        onBookClick = onBookClick,
                        onBookLongClick = { item -> menuBook = item to false },
                        onGroupClick = { group -> onOpenGroup(group.group.id) },
                        onGroupLongClick = { group -> menuGroup = group },
                        onToggleBookSelection = onToggleBookSelection,
                        onToggleGroupSelection = onToggleGroupSelection,
                        onMergeIntoNewGroup = onMergeIntoNewGroup,
                        onMoveToGroup = { bookId, groupId -> onMoveToGroup(listOf(bookId), groupId) },
                    )
                }

                else -> {
                    BookshelfListView(
                        items = uiState.shelfItems,
                        isManaging = uiState.isManaging,
                        selectedBookIds = uiState.selectedBookIds,
                        onBookClick = onBookClick,
                        onBookLongClick = { item -> menuBook = item to false },
                        onGroupClick = { group -> onOpenGroup(group.group.id) },
                        onGroupLongClick = { group -> menuGroup = group },
                        onToggleBookSelection = onToggleBookSelection,
                        onToggleGroupSelection = onToggleGroupSelection,
                    )
                }
            }
        }

        if (uiState.isManaging) {
            BatchActionBottomBar(
                hasSelection = uiState.selectedBookIds.isNotEmpty(),
                allSelectedPinned = uiState.allSelectedPinned,
                onMoveToGroup = { moveTargetBookIds = uiState.selectedBookIds },
                onTogglePin = {
                    onSetBooksPinned(uiState.selectedBookIds, !uiState.allSelectedPinned)
                },
                onMarkFinished = {
                    onSetReadStatus(uiState.selectedBookIds, ReadStatus.FINISHED)
                },
                onRemove = { removeTargetBookIds = uiState.selectedBookIds },
            )
        }
    }

    // 文件夹半屏面板
    uiState.openGroup?.let { groupItem ->
        FolderDetailSheet(
            groupItem = groupItem,
            onDismiss = onCloseGroup,
            onRenameGroup = onRenameGroup,
            onBookClick = onBookClick,
            onBookLongClick = { bookItem -> menuBook = bookItem to true },
        )
    }

    // 书籍长按菜单
    menuBook?.let { (bookItem, isInGroup) ->
        BookActionMenuSheet(
            bookItem = bookItem,
            isInGroup = isInGroup,
            onDismiss = { menuBook = null },
            onTogglePin = { onSetBooksPinned(listOf(bookItem.book.id), !bookItem.book.isPinned) },
            onMoveToGroup = { moveTargetBookIds = listOf(bookItem.book.id) },
            onRemoveFromGroup = { onRemoveFromGroup(listOf(bookItem.book.id)) },
            onSetReadStatus = { status -> onSetReadStatus(listOf(bookItem.book.id), status) },
            onShowDetails = { detailsBook = bookItem.book },
            onRequestRemove = { removeTargetBookIds = listOf(bookItem.book.id) },
        )
    }

    // 文件夹长按菜单
    menuGroup?.let { groupItem ->
        GroupActionMenuSheet(
            groupItem = groupItem,
            onDismiss = { menuGroup = null },
            onTogglePin = { onSetGroupPinned(groupItem.group.id, !groupItem.group.isPinned) },
            onRequestRename = { renameTargetGroup = groupItem },
        )
    }

    // 移入分组弹窗
    moveTargetBookIds?.let { bookIds ->
        MoveToGroupDialog(
            groups = uiState.allGroups,
            onDismiss = { moveTargetBookIds = null },
            onSelectGroup = { groupId -> onMoveToGroup(bookIds, groupId) },
            onCreateGroup = { name -> onCreateGroupAndMove(name, bookIds) },
        )
    }

    // 重命名分组弹窗
    renameTargetGroup?.let { groupItem ->
        RenameGroupDialog(
            initialName = groupItem.group.name,
            onDismiss = { renameTargetGroup = null },
            onConfirm = { newName -> onRenameGroup(groupItem.group.id, newName) },
        )
    }

    // 书籍详情弹窗
    detailsBook?.let { book ->
        BookDetailsDialog(
            book = book,
            onDismiss = { detailsBook = null },
        )
    }

    // 移出书架确认弹窗
    removeTargetBookIds?.let { bookIds ->
        RemoveFromShelfDialog(
            bookCount = bookIds.size,
            onDismiss = { removeTargetBookIds = null },
            onConfirm = { deleteFiles -> onRemoveFromShelf(bookIds, deleteFiles) },
        )
    }

    // 目录面板（点击书仍打开现有目录面板）
    uiState.tocBook?.let { selectedBook ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onCloseToc,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            BookTocSheetContent(
                book = selectedBook,
                volumeGroups = uiState.tocVolumeGroups,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopAppBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    TopAppBar(
        title = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.bookshelf_search_placeholder),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
        },
        navigationIcon = {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp),
            )
        },
        actions = {
            IconButton(
                onClick = {
                    if (query.isNotEmpty()) onQueryChange("") else onClose()
                },
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.bookshelf_action_close),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

@Composable
private fun SortDropdownMenu(
    expanded: Boolean,
    currentOrder: ShelfSortOrder,
    onDismiss: () -> Unit,
    onSelect: (ShelfSortOrder) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        val options = listOf(
            ShelfSortOrder.RECENT_READ to R.string.bookshelf_sort_recent_read,
            ShelfSortOrder.ADDED to R.string.bookshelf_sort_added,
            ShelfSortOrder.TITLE to R.string.bookshelf_sort_title,
        )
        for ((order, labelRes) in options) {
            val selected = order == currentOrder
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(labelRes),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                },
                trailingIcon = {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                onClick = { onSelect(order) },
            )
        }
    }
}

@Composable
private fun BatchActionBottomBar(
    hasSelection: Boolean,
    allSelectedPinned: Boolean,
    onMoveToGroup: () -> Unit,
    onTogglePin: () -> Unit,
    onMarkFinished: () -> Unit,
    onRemove: () -> Unit,
) {
    HorizontalDivider(
        thickness = 0.5.dp,
        color = YueJingThemeTokens.extendedColors.divider,
    )
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(enabled = hasSelection, onClick = onMoveToGroup) {
                Text(text = stringResource(R.string.bookshelf_batch_move_to_group))
            }
            TextButton(enabled = hasSelection, onClick = onTogglePin) {
                Text(
                    text = stringResource(
                        if (allSelectedPinned) R.string.bookshelf_batch_unpin else R.string.bookshelf_batch_pin,
                    ),
                )
            }
            TextButton(enabled = hasSelection, onClick = onMarkFinished) {
                Text(text = stringResource(R.string.bookshelf_batch_mark_finished))
            }
            TextButton(enabled = hasSelection, onClick = onRemove) {
                Text(
                    text = stringResource(R.string.bookshelf_batch_remove),
                    color = if (hasSelection) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun BookshelfEmptyContent() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.bookshelf_empty_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(R.string.bookshelf_empty_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun BookshelfGridPreview() {
    val sampleBook = Book(
        id = "book-1",
        bookKey = "sha256:abc",
        title = "山海异闻录",
        author = "青衣客",
        sourceType = SourceType.LOCAL_EPUB,
        totalChapters = 128,
        tocRegex = null,
        readStatus = ReadStatus.UNREAD,
        groupId = null,
        isPinned = true,
        pinnedAt = 100L,
        lastReadAt = null,
        addedAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
        isDeleted = false,
    )
    YueJingTheme(darkTheme = false) {
        BookshelfScreenContent(
            uiState = BookshelfUiState(
                shelfItems = listOf(ShelfItem.BookItem(sampleBook, null, null)),
            ),
            onToggleViewMode = {},
            onSelectSortOrder = {},
            onOpenSearch = {},
            onSearchQueryChange = {},
            onCloseSearch = {},
            onEnterManageMode = {},
            onExitManageMode = {},
            onToggleSelectAll = {},
            onToggleBookSelection = {},
            onToggleGroupSelection = {},
            onBookClick = {},
            onCloseToc = {},
            onOpenGroup = {},
            onCloseGroup = {},
            onMergeIntoNewGroup = { _, _ -> },
            onCreateGroupAndMove = { _, _ -> },
            onMoveToGroup = { _, _ -> },
            onRemoveFromGroup = {},
            onRenameGroup = { _, _ -> },
            onSetBooksPinned = { _, _ -> },
            onSetGroupPinned = { _, _ -> },
            onSetReadStatus = { _, _ -> },
            onRemoveFromShelf = { _, _ -> },
        )
    }
}
