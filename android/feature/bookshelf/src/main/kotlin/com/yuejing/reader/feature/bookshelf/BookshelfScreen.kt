package com.yuejing.reader.feature.bookshelf

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.ShelfCoverResult
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.ShelfViewMode
import com.yuejing.reader.core.model.SourceType

@Composable
fun BookshelfScreen(
    onOpenBook: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenDetails: (String) -> Unit = {},
) {
    val viewModel: BookshelfViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.updateEvents.collect { summary ->
            val base = if (summary.updatedBooks > 0) {
                context.getString(R.string.bookshelf_update_found, summary.updatedBooks)
            } else {
                context.getString(R.string.bookshelf_update_none)
            }
            val message = if (summary.failed > 0) {
                base + context.getString(R.string.bookshelf_update_failed_suffix, summary.failed)
            } else {
                base
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.cachingAlreadyEvents.collect {
            Toast.makeText(
                context,
                context.getString(R.string.bookshelf_drawer_caching_already),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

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
        onBookClick = { onOpenBook(it.id) },
        onOpenDetails = onOpenDetails,
        onOpenGroup = viewModel::openGroup,
        onCloseGroup = viewModel::closeGroup,
        onCreateGroupAndMove = viewModel::createGroupAndMove,
        onMoveToGroup = viewModel::moveToGroup,
        onRemoveFromGroup = viewModel::removeFromGroup,
        onRenameGroup = viewModel::renameGroup,
        onSetBooksPinned = viewModel::setBooksPinned,
        onSetGroupPinned = viewModel::setGroupPinned,
        onSetReadStatus = viewModel::setReadStatus,
        onRemoveFromShelf = viewModel::removeFromShelf,
        onScrapeCover = viewModel::scrapeCover,
        onRefreshUpdates = viewModel::refreshUpdates,
        onCacheAll = viewModel::startCacheAll,
        onCancelCaching = viewModel::cancelCaching,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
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
    onOpenDetails: (String) -> Unit = {},
    onOpenGroup: (String) -> Unit,
    onCloseGroup: () -> Unit,
    onCreateGroupAndMove: (String, Collection<String>) -> Unit,
    onMoveToGroup: (Collection<String>, String) -> Unit,
    onRemoveFromGroup: (Collection<String>) -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onSetBooksPinned: (Collection<String>, Boolean) -> Unit,
    onSetGroupPinned: (String, Boolean) -> Unit,
    onSetReadStatus: (Collection<String>, ReadStatus) -> Unit,
    onRemoveFromShelf: (Collection<String>, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onScrapeCover: suspend (String, String) -> ShelfCoverResult = { _, _ -> ShelfCoverResult.NOT_FOUND },
    onRefreshUpdates: () -> Unit = {},
    onCacheAll: (String) -> Unit = {},
    onCancelCaching: (String) -> Unit = {},
) {
    var moreMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var menuBook by remember { mutableStateOf<Pair<ShelfItem.BookItem, Boolean>?>(null) }
    var menuGroup by remember { mutableStateOf<ShelfItem.GroupItem?>(null) }
    var moveTargetBookIds by remember { mutableStateOf<Collection<String>?>(null) }
    var renameTargetGroup by remember { mutableStateOf<ShelfItem.GroupItem?>(null) }
    var coverBook by remember { mutableStateOf<Book?>(null) }
    var removeTargetBookIds by remember { mutableStateOf<Collection<String>?>(null) }

    val shelfListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val gridRows = remember(uiState.shelfItems) { uiState.shelfItems.chunked(3) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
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
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = YueJingThemeTokens.extendedColors.divider,
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (uiState.shelfItems.isEmpty()) {
                        BookshelfEmptyContent()
                    } else if (uiState.viewMode == ShelfViewMode.GRID) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            itemsIndexed(
                                items = gridRows,
                                key = { index, row -> gridRowKey(index, row) },
                            ) { _, rowItems ->
                                BookshelfGridRow(
                                    rowItems = rowItems,
                                    isManaging = true,
                                    selectedBookIds = uiState.selectedBookIds,
                                    onBookClick = onBookClick,
                                    onBookLongClick = {},
                                    onGroupClick = {},
                                    onGroupLongClick = {},
                                    onToggleBookSelection = onToggleBookSelection,
                                    onToggleGroupSelection = onToggleGroupSelection,
                                    onBookMoreClick = { item -> menuBook = item to false },
                                )
                            }
                        }
                    } else {
                        BookshelfListView(
                            items = uiState.shelfItems,
                            isManaging = true,
                            selectedBookIds = uiState.selectedBookIds,
                            onBookClick = onBookClick,
                            onBookLongClick = {},
                            onGroupClick = {},
                            onGroupLongClick = {},
                            onToggleBookSelection = onToggleBookSelection,
                            onToggleGroupSelection = onToggleGroupSelection,
                        )
                    }
                }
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

            uiState.isSearching -> {
                SearchTopAppBar(
                    query = uiState.searchQuery,
                    onQueryChange = onSearchQueryChange,
                    onClose = onCloseSearch,
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = YueJingThemeTokens.extendedColors.divider,
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (uiState.searchQuery.isNotBlank()) {
                        BookshelfSearchResultList(
                            results = uiState.searchResults,
                            onBookClick = onBookClick,
                            onBookLongClick = { item ->
                                menuBook = item to (item.book.groupId != null)
                            },
                        )
                    } else if (uiState.shelfItems.isEmpty()) {
                        BookshelfEmptyContent()
                    } else if (uiState.viewMode == ShelfViewMode.GRID) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            itemsIndexed(
                                items = gridRows,
                                key = { index, row -> gridRowKey(index, row) },
                            ) { _, rowItems ->
                                BookshelfGridRow(
                                    rowItems = rowItems,
                                    isManaging = false,
                                    selectedBookIds = emptySet(),
                                    onBookClick = onBookClick,
                                    onBookLongClick = { item -> menuBook = item to false },
                                    onGroupClick = { group -> onOpenGroup(group.group.id) },
                                    onGroupLongClick = { group -> menuGroup = group },
                                    onToggleBookSelection = onToggleBookSelection,
                                    onToggleGroupSelection = onToggleGroupSelection,
                                    onBookMoreClick = { item -> menuBook = item to false },
                                )
                            }
                        }
                    } else {
                        BookshelfListView(
                            items = uiState.shelfItems,
                            isManaging = false,
                            selectedBookIds = emptySet(),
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

            else -> {
                val recentBook = if (uiState.openGroup == null) uiState.recentReadingBook else null
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = onRefreshUpdates,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LazyColumn(
                        state = shelfListState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surface),
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                    item(key = "top_brand_bar") {
                        BookshelfBrandHeader(
                            viewMode = uiState.viewMode,
                            recentBook = recentBook,
                            onContinueReading = { recentBook?.let { onBookClick(it.book) } },
                            moreMenuExpanded = moreMenuExpanded,
                            onOpenSearch = onOpenSearch,
                            onOpenMoreMenu = { moreMenuExpanded = true },
                            onDismissMoreMenu = { moreMenuExpanded = false },
                            onToggleViewMode = {
                                moreMenuExpanded = false
                                onToggleViewMode()
                            },
                        )
                    }

                    stickyHeader(key = "shelf_action_bar") {
                        BookshelfActionBar(
                            sortOrder = uiState.sortOrder,
                            sortMenuExpanded = sortMenuExpanded,
                            canManage = uiState.shelfItems.isNotEmpty(),
                            onOpenSortMenu = { sortMenuExpanded = true },
                            onDismissSortMenu = { sortMenuExpanded = false },
                            onSelectSortOrder = { order ->
                                sortMenuExpanded = false
                                onSelectSortOrder(order)
                            },
                            onEnterManageMode = onEnterManageMode,
                        )
                    }

                    when {
                        uiState.shelfItems.isEmpty() -> {
                            item(key = "empty_shelf") {
                                Box(
                                    modifier = Modifier
                                        .fillParentMaxHeight(0.68f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BookshelfEmptyContent()
                                }
                            }
                        }

                        uiState.viewMode == ShelfViewMode.GRID -> {
                            itemsIndexed(
                                items = gridRows,
                                key = { index, row -> gridRowKey(index, row) },
                            ) { _, rowItems ->
                                BookshelfGridRow(
                                    rowItems = rowItems,
                                    isManaging = false,
                                    selectedBookIds = emptySet(),
                                    onBookClick = onBookClick,
                                    onBookLongClick = { item -> menuBook = item to false },
                                    onGroupClick = { group -> onOpenGroup(group.group.id) },
                                    onGroupLongClick = { group -> menuGroup = group },
                                    onToggleBookSelection = onToggleBookSelection,
                                    onToggleGroupSelection = onToggleGroupSelection,
                                    onBookMoreClick = { item -> menuBook = item to false },
                                )
                            }
                        }

                        else -> {
                            items(
                                items = uiState.shelfItems,
                                key = { item ->
                                    when (item) {
                                        is ShelfItem.BookItem -> "book:${item.book.id}"
                                        is ShelfItem.GroupItem -> "group:${item.group.id}"
                                    }
                                },
                            ) { item ->
                                when (item) {
                                    is ShelfItem.BookItem -> {
                                        ShelfListBookRow(
                                            item = item,
                                            isManaging = false,
                                            isSelected = false,
                                            onClick = { onBookClick(item.book) },
                                            onLongClick = { menuBook = item to false },
                                        )
                                    }

                                    is ShelfItem.GroupItem -> {
                                        ShelfListGroupRow(
                                            item = item,
                                            isManaging = false,
                                            isSelected = false,
                                            onClick = { onOpenGroup(item.group.id) },
                                            onLongClick = { menuGroup = item },
                                        )
                                    }
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 88.dp),
                                    thickness = 0.5.dp,
                                    color = YueJingThemeTokens.extendedColors.divider,
                                )
                            }
                        }
                    }
                }
                }
            }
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
            onContinueReading = { onBookClick(bookItem.book) },
            onTogglePin = { onSetBooksPinned(listOf(bookItem.book.id), !bookItem.book.isPinned) },
            onMoveToGroup = { moveTargetBookIds = listOf(bookItem.book.id) },
            onRemoveFromGroup = { onRemoveFromGroup(listOf(bookItem.book.id)) },
            onSetReadStatus = { status -> onSetReadStatus(listOf(bookItem.book.id), status) },
            onOpenDetails = { onOpenDetails(bookItem.book.id) },
            onScrapeCover = { coverBook = bookItem.book },
            onCacheAll = { onCacheAll(bookItem.book.id) },
            onCancelCaching = { onCancelCaching(bookItem.book.id) },
            onCheckUpdates = onRefreshUpdates,
            onRequestRemove = { removeTargetBookIds = listOf(bookItem.book.id) },
        )
    }

    // 文件夹长按菜单
    coverBook?.let { book ->
        BookshelfCoverDialog(
            book = book,
            onScrape = onScrapeCover,
            onDismiss = { coverBook = null },
        )
    }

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

    // 移出书架确认弹窗
    removeTargetBookIds?.let { bookIds ->
        RemoveFromShelfDialog(
            bookCount = bookIds.size,
            onDismiss = { removeTargetBookIds = null },
            onConfirm = { deleteFiles -> onRemoveFromShelf(bookIds, deleteFiles) },
        )
    }
}

private fun gridRowKey(index: Int, row: List<ShelfItem>): String {
    val firstKey = when (val first = row.firstOrNull()) {
        is ShelfItem.BookItem -> "b:${first.book.id}"
        is ShelfItem.GroupItem -> "g:${first.group.id}"
        null -> "empty"
    }
    return "row:$index:$firstKey"
}

@Composable
private fun BookshelfBrandHeader(
    viewMode: ShelfViewMode,
    recentBook: ShelfItem.BookItem?,
    onContinueReading: () -> Unit,
    moreMenuExpanded: Boolean,
    onOpenSearch: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onDismissMoreMenu: () -> Unit,
    onToggleViewMode: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val ink = tokens.shelfWallpaperBackdrop
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(ink),
    ) {
        Image(
            painter = painterResource(R.drawable.shelf_reading_wallpaper),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopEnd,
            modifier = Modifier.matchParentSize(),
        )
        Box(
            modifier = Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to ink.copy(alpha = 0.16f),
                    0.55f to ink.copy(alpha = 0.30f),
                    1f to ink,
                ),
            ),
        )
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_brand_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.shelfHeaderText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(tokens.shelfHeaderActionBackdrop)
                        .clickable(onClick = onOpenSearch),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.bookshelf_action_search),
                        tint = tokens.shelfHeaderText,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Box {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(tokens.shelfHeaderActionBackdrop)
                            .clickable(onClick = onOpenMoreMenu),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.bookshelf_action_more),
                            tint = tokens.shelfHeaderText,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = moreMenuExpanded,
                        onDismissRequest = onDismissMoreMenu,
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        val isGrid = viewMode == ShelfViewMode.GRID
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(
                                        if (isGrid) {
                                            R.string.bookshelf_action_switch_to_list
                                        } else {
                                            R.string.bookshelf_action_switch_to_grid
                                        },
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (isGrid) BookshelfIcons.ListView else BookshelfIcons.GridView,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            },
                            onClick = onToggleViewMode,
                        )
                    }
                }
            }
            if (recentBook != null) {
                RecentReadingSection(recentBook, onContinueReading)
            } else {
                Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp)) {
                    Text(
                        text = stringResource(R.string.bookshelf_header_welcome),
                        color = tokens.shelfHeaderText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.bookshelf_header_welcome_hint),
                        color = tokens.shelfHeaderSubtext,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentReadingSection(
    bookItem: ShelfItem.BookItem,
    onContinueReading: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val chapterTitle = bookItem.lastChapterTitle?.trim()?.takeIf { it.isNotEmpty() }
    val statusText = bookReadStatusText(bookItem.book.readStatus, bookItem.progressPercent)

    Surface(
        color = tokens.shelfRecentCardBackground,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                title = bookItem.book.title,
                author = bookItem.book.author,
                coverPath = bookItem.coverPath,
                modifier = Modifier.width(42.dp),
                compact = true,
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = bookItem.book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.shelfHeaderText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (chapterTitle != null) {
                        Text(
                            text = chapterTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.shelfHeaderSubtext,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(
                            text = " · ",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.shelfHeaderSubtext,
                        )
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.shelfHeaderSubtext,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onContinueReading,
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.shelfRecentButtonContainer,
                    contentColor = tokens.shelfRecentButtonContent,
                ),
                contentPadding = PaddingValues(horizontal = 12.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_continue_reading),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun BookshelfActionBar(
    sortOrder: ShelfSortOrder,
    sortMenuExpanded: Boolean,
    canManage: Boolean,
    onOpenSortMenu: () -> Unit,
    onDismissSortMenu: () -> Unit,
    onSelectSortOrder: (ShelfSortOrder) -> Unit,
    onEnterManageMode: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.shelfWallpaperBackdrop),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(R.string.bookshelf_title),
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(20.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                Box {
                    TextButton(
                        onClick = onOpenSortMenu,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = sortOrderLabel(sortOrder),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDropDown,
                            contentDescription = stringResource(R.string.bookshelf_action_sort),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    SortDropdownMenu(
                        expanded = sortMenuExpanded,
                        currentOrder = sortOrder,
                        onDismiss = onDismissSortMenu,
                        onSelect = onSelectSortOrder,
                    )
                }
                TextButton(
                    enabled = canManage,
                    onClick = onEnterManageMode,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(R.string.bookshelf_action_manage),
                        fontSize = 13.sp,
                        color = if (canManage) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun sortOrderLabel(order: ShelfSortOrder): String = when (order) {
    ShelfSortOrder.RECENT_READ -> stringResource(R.string.bookshelf_sort_recent_read)
    ShelfSortOrder.ADDED -> stringResource(R.string.bookshelf_sort_added)
    ShelfSortOrder.TITLE -> stringResource(R.string.bookshelf_sort_title)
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
        readStatus = ReadStatus.READING,
        groupId = null,
        isPinned = true,
        pinnedAt = 100L,
        lastReadAt = 1_700_000_000_000L,
        addedAt = 1_700_000_000_000L,
        updatedAt = 1_700_000_000_000L,
        isDeleted = false,
    )
    val bookItem = ShelfItem.BookItem(
        book = sampleBook,
        coverPath = null,
        progressPercent = 36f,
        lastChapterTitle = "第5章 大地惊雷",
    )
    YueJingTheme(darkTheme = false) {
        BookshelfScreenContent(
            uiState = BookshelfUiState(
                shelfItems = listOf(bookItem),
                recentReadingBook = bookItem,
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
            onOpenGroup = {},
            onCloseGroup = {},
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
