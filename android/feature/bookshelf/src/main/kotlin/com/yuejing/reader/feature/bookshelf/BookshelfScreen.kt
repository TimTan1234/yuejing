package com.yuejing.reader.feature.bookshelf

import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Edit
import com.yuejing.reader.core.designsystem.component.YueJingBatchAction
import com.yuejing.reader.core.designsystem.component.YueJingBatchActionBar
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import com.yuejing.reader.core.designsystem.theme.ReportBottomBarHidden
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.ShelfCoverResult
import com.yuejing.reader.core.designsystem.theme.ReportStatusBarAppearance
import com.yuejing.reader.core.designsystem.theme.SystemBarRouteKeys
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.ShelfSortOrder
import com.yuejing.reader.core.model.ShelfViewMode
import com.yuejing.reader.core.model.ShelfWallpaper
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.readingProgressDisplay

private fun shelfFilterMatches(item: ShelfItem.BookItem, filter: String): Boolean {
    val state = readingProgressDisplay(item.progressPercent, item.book.readStatus, item.book.lastReadAt != null).state
    return when (filter) {
        "reading" -> state != BookReadingProgressState.UNREAD && state != BookReadingProgressState.FINISHED
        "updates" -> item.newChapterCount > 0
        "finished" -> state == BookReadingProgressState.FINISHED
        else -> true
    }
}

@Composable
fun BookshelfScreen(
    onOpenBook: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenDetails: (String) -> Unit = {},
    onFindBooks: (String) -> Unit = {},
    onImportLocal: () -> Unit = {},
    onDiscover: () -> Unit = {},
) {
    val viewModel: BookshelfViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val keys by viewModel.platformKeys.collectAsStateWithLifecycle()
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
        onImportLocal = onImportLocal,
        onDiscover = onDiscover,
        onToggleViewMode = viewModel::toggleViewMode,
        onSelectSortOrder = viewModel::setSortOrder,
        onSelectWallpaper = viewModel::setWallpaper,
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
        platformKeys = keys, onFindBooks = onFindBooks,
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
    platformKeys: Map<String, String> = emptyMap(),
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
    onFindBooks: (String) -> Unit = {},
    onImportLocal: () -> Unit = {},
    onDiscover: () -> Unit = {},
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
    onSelectWallpaper: (ShelfWallpaper) -> Unit = {},
) {
    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val isOverlayBar = uiState.isSearching || uiState.isManaging
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    var shelfFilter by rememberSaveable { mutableStateOf("all") }
    val filteredItems = remember(uiState.shelfItems, shelfFilter) {
        if (shelfFilter == "all") uiState.shelfItems else uiState.shelfItems.mapNotNull { item ->
            when (item) {
                is ShelfItem.BookItem -> item.takeIf { shelfFilterMatches(it, shelfFilter) }
                is ShelfItem.GroupItem -> item.copy(books = item.books.filter { shelfFilterMatches(it, shelfFilter) })
                    .takeIf { it.books.isNotEmpty() }
            }
        }
    }
    val filteredBookCount = remember(filteredItems) {
        filteredItems.sumOf { if (it is ShelfItem.GroupItem) it.books.size else 1 }
    }

    var moreMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var menuBook by remember { mutableStateOf<Pair<ShelfItem.BookItem, Boolean>?>(null) }
    var menuGroup by remember { mutableStateOf<ShelfItem.GroupItem?>(null) }
    var moveTargetBookIds by remember { mutableStateOf<Collection<String>?>(null) }
    var renameTargetGroup by remember { mutableStateOf<ShelfItem.GroupItem?>(null) }
    var coverBook by remember { mutableStateOf<Book?>(null) }
    var removeTargetBookIds by remember { mutableStateOf<Collection<String>?>(null) }

    val shelfListState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    BackHandler(enabled = isOverlayBar) {
        if (uiState.isManaging) onExitManageMode() else onCloseSearch()
    }

    val isActionBarPinned by remember(statusBarTopPx) {
        derivedStateOf {
            val visible = shelfListState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) return@derivedStateOf false
            val headerItem = visible.firstOrNull { it.key == "top_brand_bar" }
            if (headerItem == null) {
                shelfListState.firstVisibleItemIndex >= 1
            } else {
                (headerItem.offset + headerItem.size) <= statusBarTopPx
            }
        }
    }

    ReportStatusBarAppearance(
        routeKey = SystemBarRouteKeys.BOOKSHELF,
        darkIcons = if (isOverlayBar || isActionBarPinned) isLightSurface else false,
    )
    ReportBottomBarHidden(
        routeKey = SystemBarRouteKeys.BOOKSHELF,
        hidden = uiState.isManaging,
    )

    BoxWithConstraints(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val gridWidth = if (isOverlayBar) maxWidth.coerceAtMost(YueJingSpacing.SubPageMaxWidth) else maxWidth
        val columns = computeBookshelfColumns(gridWidth, fontScale = density.fontScale)
        val headerHeight = if (maxHeight < 420.dp) 168.dp else (maxWidth / 2f).coerceIn(224.dp, 264.dp)
        val gridRows = remember(uiState.shelfItems, columns) { uiState.shelfItems.chunked(columns) }
        val visibleGridRows = remember(filteredItems, columns) { filteredItems.chunked(columns) }
        when {
            uiState.isManaging -> YueJingSubPageScaffold {
                val allSelected = uiState.allBookIds.isNotEmpty() &&
                    uiState.selectedBookIds.size == uiState.allBookIds.size
                YueJingTopBar(
                    onBack = onExitManageMode,
                    title = stringResource(R.string.bookshelf_selected_count, uiState.selectedBookIds.size),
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
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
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
                                    columns = columns,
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

            uiState.isSearching -> YueJingSubPageScaffold {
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
                                    columns = columns,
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
                val pullToRefreshState = rememberPullToRefreshState()
                Box(
                    modifier = Modifier.fillMaxSize(),
                ) {
                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = onRefreshUpdates,
                    state = pullToRefreshState,
                    indicator = {
                        PullToRefreshDefaults.Indicator(
                            state = pullToRefreshState,
                            isRefreshing = uiState.isRefreshing,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .statusBarsPadding(),
                        )
                    },
                    modifier = Modifier.fillMaxSize(),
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
                            headerHeight = headerHeight,
                            viewMode = uiState.viewMode,
                            wallpaper = uiState.wallpaper,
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
                            onSelectWallpaper = { selected ->
                                moreMenuExpanded = false
                                onSelectWallpaper(selected)
                            },
                        )
                    }

                    item(key = "shelf_action_bar") {
                        BookshelfActionBar(
                            sortOrder = uiState.sortOrder,
                            sortMenuExpanded = !isActionBarPinned && sortMenuExpanded,
                            canManage = uiState.shelfItems.isNotEmpty(),
                            pinned = false,
                            onOpenSortMenu = { sortMenuExpanded = true },
                            onDismissSortMenu = { sortMenuExpanded = false },
                            onSelectSortOrder = { order ->
                                sortMenuExpanded = false
                                onSelectSortOrder(order)
                            },
                            onEnterManageMode = onEnterManageMode,
                        )
                    }
                    if (uiState.shelfItems.isNotEmpty()) item(key = "shelf_filters") {
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(bottom = 8.dp)) {
                            Row(
                                Modifier.fillMaxWidth().selectableGroup().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                listOf("all", "reading", "updates", "finished").forEach { key ->
                                    val selected = shelfFilter == key
                                    val label = stringResource(when (key) {
                                        "reading" -> R.string.bookshelf_filter_reading
                                        "updates" -> R.string.bookshelf_filter_updates
                                        "finished" -> R.string.bookshelf_filter_finished
                                        else -> R.string.bookshelf_filter_all
                                    })
                                    Text(
                                        text = label,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier
                                            .clip(androidx.compose.foundation.shape.CircleShape)
                                            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                            .selectable(selected, role = Role.Tab) { shelfFilter = key }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.bookshelf_filter_count, filteredBookCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                        }
                    }

                    when {
                        filteredItems.isEmpty() -> {
                            item(key = "empty_shelf") {
                                Box(
                                    modifier = Modifier
                                        .fillParentMaxHeight(0.68f)
                                        .fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (uiState.shelfItems.isEmpty()) {
                                        BookshelfEmptyContent(onImportLocal, onDiscover)
                                    } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(stringResource(R.string.bookshelf_filter_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        TextButton(onClick = { shelfFilter = "all" }) { Text(stringResource(R.string.bookshelf_filter_clear)) }
                                    }
                                }
                            }
                        }

                        uiState.viewMode == ShelfViewMode.GRID -> {
                                itemsIndexed(
                                items = visibleGridRows,
                                key = { index, row -> gridRowKey(index, row) },
                            ) { _, rowItems ->
                                BookshelfGridRow(
                                    columns = columns,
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
                                items = filteredItems,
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

                if (isActionBarPinned) {
                    BookshelfActionBar(
                        sortOrder = uiState.sortOrder,
                        sortMenuExpanded = sortMenuExpanded,
                        canManage = uiState.shelfItems.isNotEmpty(),
                        pinned = true,
                        onOpenSortMenu = { sortMenuExpanded = true },
                        onDismissSortMenu = { sortMenuExpanded = false },
                        onSelectSortOrder = { order ->
                            sortMenuExpanded = false
                            onSelectSortOrder(order)
                        },
                        onEnterManageMode = onEnterManageMode,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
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
            onSimilar = platformKeys[bookItem.book.id]?.let { key ->
                { onFindBooks(com.yuejing.reader.core.data.relatedQuery(key, bookItem.book.title)) }
            },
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

    YueJingTopBar(
        onBack = onClose,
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
    )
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
    YueJingBatchActionBar(
        actions = listOf(
            YueJingBatchAction(
                label = stringResource(R.string.bookshelf_batch_move_to_group),
                icon = Icons.Default.Edit,
                enabled = hasSelection,
                onClick = onMoveToGroup,
            ),
            YueJingBatchAction(
                label = stringResource(
                    if (allSelectedPinned) R.string.bookshelf_batch_unpin else R.string.bookshelf_batch_pin,
                ),
                icon = if (allSelectedPinned) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                enabled = hasSelection,
                onClick = onTogglePin,
            ),
            YueJingBatchAction(
                label = stringResource(R.string.bookshelf_batch_mark_finished),
                icon = Icons.Default.Check,
                enabled = hasSelection,
                onClick = onMarkFinished,
            ),
            YueJingBatchAction(
                label = stringResource(R.string.bookshelf_batch_remove),
                icon = Icons.Default.Delete,
                enabled = hasSelection,
                destructive = true,
                onClick = onRemove,
            ),
        ),
    )
}

@Composable
private fun BookshelfEmptyContent(
    onImportLocal: (() -> Unit)? = null,
    onDiscover: (() -> Unit)? = null,
) {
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
            if (onImportLocal != null && onDiscover != null) {
                Button(onClick = onImportLocal) { Text(stringResource(R.string.bookshelf_import_local)) }
                TextButton(onClick = onDiscover) { Text(stringResource(R.string.bookshelf_go_featured)) }
            } else {
                Text(
                    text = stringResource(R.string.bookshelf_empty_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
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
