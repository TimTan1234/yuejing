package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.YueJingPageTransition
import com.yuejing.reader.core.designsystem.component.LocalPageActive
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material3.IconButton
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.LazyListState
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.data.InsightBook
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import kotlinx.coroutines.delay

private enum class DiscoveryChannel(@StringRes val labelRes: Int) {
    NEW(R.string.discovery_channel_new),
    MALE(R.string.discovery_channel_male),
    FEMALE(R.string.discovery_channel_female),
    FINISHED(R.string.discovery_channel_finished),
    ROMANCE(R.string.discovery_channel_romance),
    DANMEI(R.string.discovery_channel_danmei),
}

private fun channelsFor(platform: DiscoveryPlatform): List<DiscoveryChannel> = when (platform) {
    DiscoveryPlatform.QIDIAN -> listOf(
        DiscoveryChannel.NEW,
        DiscoveryChannel.MALE,
        DiscoveryChannel.FEMALE,
        DiscoveryChannel.FINISHED,
    )
    DiscoveryPlatform.JJWXC -> listOf(
        DiscoveryChannel.ROMANCE,
        DiscoveryChannel.DANMEI,
    )
}

private fun defaultChannelFor(platform: DiscoveryPlatform): DiscoveryChannel = when (platform) {
    DiscoveryPlatform.QIDIAN -> DiscoveryChannel.MALE
    DiscoveryPlatform.JJWXC -> DiscoveryChannel.ROMANCE
}

private enum class QuickAction(
    @StringRes val qidianLabelRes: Int,
    @StringRes val jjwxcLabelRes: Int,
) {
    CATEGORY(R.string.discovery_action_category, R.string.discovery_action_category),
    FIND(R.string.discovery_action_find, R.string.discovery_action_find),
    YUEPIAO(R.string.discovery_action_yuepiao, R.string.discovery_action_jjwxc_month),
    HOTSALES(R.string.discovery_action_hotsales, R.string.discovery_action_jjwxc_gold),
    NEWBOOK(R.string.discovery_action_newbook, R.string.discovery_action_jjwxc_finished),
}

internal fun jjwxcQuickActionTargetSlug(channel: String, actionName: String): String? = when (channel) {
    "romance" -> when (actionName) {
        "YUEPIAO" -> "romance-month"
        "HOTSALES" -> "romance-gold-modern"
        "NEWBOOK" -> "romance-finished-modern"
        else -> null
    }
    "danmei" -> when (actionName) {
        "YUEPIAO" -> "danmei-month"
        "HOTSALES" -> "danmei-gold-urban"
        "NEWBOOK" -> "danmei-finished-urban"
        else -> null
    }
    else -> null
}

private data class BannerEntry(
    val board: BookBoard,
    val book: RankedBook,
)

private const val BANNER_ROTATE_INTERVAL_MS = 5_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoveryScreen(
    onLibrary: () -> Unit,
    onSearchSources: (String) -> Unit,
    onOpenBookDetail: (bookId: String?, rankedBookId: String?) -> Unit,
    onOpenWork: (InsightBook) -> Unit,
    onCatalogBack: (() -> Unit)?,
) {
    val vm: DiscoveryViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        vm.refreshIfStale()
    }
    val holder = rememberSaveableStateHolder()
    val catalog = when {
        !vm.catalog.open -> null
        vm.boards.open -> vm.boards
        vm.bookLists.open -> vm.bookLists
        else -> vm.catalog
    }
    YueJingPageTransition(catalog, depth = { if (it == null) 0 else 1 }) { state ->
        if (state == null) {
            holder.SaveableStateProvider(uiState.selectedPlatform.id) {
                DiscoveryPlatformContent(uiState, vm, onLibrary, onSearchSources, onOpenBookDetail, onOpenWork) { vm.catalog.open = true }
            }
        } else {
            fun show(action: String) {
                vm.boards.open = action == "board"
                vm.bookLists.open = action == "favorites"
            }
            CatalogScreen(vm, onOpenWork, state, if (onCatalogBack == null) ::show else null) {
                onCatalogBack?.invoke() ?: run {
                    show("catalog")
                    vm.catalog.open = false
                }
            }
        }
    }
}

@Composable
private fun PlatformPicker(
    current: DiscoveryPlatform,
    platforms: List<DiscoveryPlatform>,
    onSelect: (DiscoveryPlatform) -> Unit,
) {
    fun label(platform: DiscoveryPlatform) = when (platform) {
        DiscoveryPlatform.JJWXC -> R.string.discovery_platform_jjwxc
        DiscoveryPlatform.QIDIAN -> R.string.discovery_platform_qidian
    }
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget)
                .clip(CircleShape)
                .then(if (platforms.size > 1) Modifier.clickable(role = Role.Button) { open = true } else Modifier)
                .padding(start = 4.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(label(current)), style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
            if (platforms.size > 1) {
                Icon(Icons.Default.ArrowDropDown, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            platforms.forEach { platform ->
                DropdownMenuItem(
                    text = { Text(stringResource(label(platform))) },
                    trailingIcon = {
                        if (platform == current) {
                            Icon(Icons.Default.Check, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    },
                    onClick = {
                        open = false
                        if (platform != current) onSelect(platform)
                    },
                )
            }
        }
    }
}

private data class DiscoveryResults(
    val list: LazyListState,
    val rows: List<RankedBook>,
    val board: BookBoard?,
    val category: String,
    val hasQuery: Boolean,
) {
    val filtering get() = hasQuery || category.isNotEmpty()
    val finished get() = board?.slug == FINISHED_COLLECTION
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun DiscoveryPlatformContent(
    uiState: DiscoveryUiState,
    vm: DiscoveryViewModel,
    onLibrary: () -> Unit,
    onSearchSources: (String) -> Unit,
    onOpenBookDetail: (String?, String?) -> Unit,
    onOpenWork: (InsightBook) -> Unit,
    onCatalog: () -> Unit,
) {
    val selectedPlatform = uiState.selectedPlatform
    val availablePlatforms = uiState.availablePlatforms
    val loaded = uiState.boards
    val boards = remember(loaded, selectedPlatform) {
        loaded.orEmpty().filter { it.platform == selectedPlatform }
    }
    val platformChannels = remember(selectedPlatform) { channelsFor(selectedPlatform) }
    var channel by rememberSaveable { mutableStateOf(defaultChannelFor(selectedPlatform)) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var pickCategory by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf("") }
    var searchFocused by remember(selectedPlatform) { mutableStateOf(false) }
    var expandSearchFromCompact by remember { mutableStateOf(false) }
    var recentSearchMenuOpen by remember { mutableStateOf(false) }
    var showInsights by rememberSaveable { mutableStateOf(false) }
    if (showInsights) InsightPanel(vm.insights, query, onDismiss = { showInsights = false },
        onSources = onSearchSources, onOpen = onOpenWork)
    val searchFocusRequester = remember(selectedPlatform) { FocusRequester() }

    val origin = LocalOrigin.current
    fun openDetail(book: RankedBook, slot: String = "row") {
        origin?.slot = slot
        val localBookId = uiState.matchedLocalBookIds[book.compositeId]
        onOpenBookDetail(localBookId, if (localBookId == null) book.compositeId else null)
    }

    val all = remember(boards) { boards.flatMap { it.books }.distinctBy { it.compositeId } }
    val sections = remember(boards, channel) {
        boards.filter {
            when (channel) {
                DiscoveryChannel.MALE -> it.channel == "male"
                DiscoveryChannel.FEMALE -> it.channel == "female"
                DiscoveryChannel.NEW -> it.slug.contains("new")
                DiscoveryChannel.FINISHED -> true
                DiscoveryChannel.ROMANCE -> it.channel == "romance"
                DiscoveryChannel.DANMEI -> it.channel == "danmei"
            }
        }.map { board ->
            if (channel == DiscoveryChannel.FINISHED) {
                board.copy(books = board.books.filter(RankedBook::isFinishedDiscoveryBook))
            } else {
                board
            }
        }.filter { it.books.isNotEmpty() }
    }
    val channelOffset = remember { androidx.compose.animation.core.Animatable(0f) }
    var previousChannel by remember(selectedPlatform) { mutableStateOf(channel) }
    LaunchedEffect(channel) {
        if (previousChannel != channel) {
            val direction = if (platformChannels.indexOf(channel) > platformChannels.indexOf(previousChannel)) 1f else -1f
            previousChannel = channel
            if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                channelOffset.snapTo(direction)
                channelOffset.animateTo(0f, androidx.compose.animation.core.tween(220))
            } else channelOffset.snapTo(0f)
        }
    }
    val channelBooks = remember(sections) {
        sections.flatMap { it.books }.distinctBy { it.id }
    }
    val picks = remember(uiState.picks, channelBooks) {
        val ids = channelBooks.mapTo(hashSetOf()) { it.compositeId }
        uiState.picks.filter { it.book.compositeId in ids }
    }
    val recent = remember(channelBooks) {
        val dated = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}.*""")
        channelBooks.filter { it.lastChapterUpdatedAt.matches(dated) }
            .sortedByDescending { it.lastChapterUpdatedAt }.take(12)
            .map { PersonalPick(it, it.lastChapterUpdatedAt.take(10)) }
    }
    val bannerEntries = remember(sections) {
        val firstPerBoard = sections.mapNotNull { board ->
            board.books.firstOrNull()?.let { BannerEntry(board, it) }
        }
        val result = firstPerBoard.distinctBy { it.book.id }.toMutableList()
        if (result.size < 3) {
            for (board in sections) {
                for (book in board.books) {
                    if (result.size >= 3) break
                    if (result.none { it.book.id == book.id }) {
                        result += BannerEntry(board, book)
                    }
                }
                if (result.size >= 3) break
            }
        }
        result.take(3)
    }
    val previewSections = remember(sections) {
        discoveryPreviewSections(sections, bannerEntries.firstOrNull()?.book?.compositeId)
    }

    var batchSeed by remember(channel, channelBooks) { mutableIntStateOf(0) }
    val batchBooks = remember(channelBooks, batchSeed) {
        if (channelBooks.size <= 4) {
            channelBooks
        } else {
            val offset = (batchSeed * 4) % channelBooks.size
            (0 until 4).map { idx -> channelBooks[(offset + idx) % channelBooks.size] }
        }
    }

    val isFinishedCollection = expanded == FINISHED_COLLECTION
    val finishedLabel = stringResource(R.string.discovery_finished_books)
    val focused = if (isFinishedCollection) {
        remember(sections, finishedLabel) {
            sections.firstOrNull()?.copy(slug = FINISHED_COLLECTION, name = finishedLabel, books = finishedCollection(sections))
        }
    } else boards.find { it.slug == expanded }
    val filtering = query.isNotBlank() || category.isNotEmpty()
    val rows: List<RankedBook> = remember(filtering, all, category, query, focused, channel) {
        if (filtering) {
            val trimmed = query.trim()
            all.filter {
                (category.isEmpty() || it.category == category) &&
                    (it.title.contains(trimmed, true) || it.author.contains(trimmed, true))
            }
        } else {
            focused?.books.orEmpty().filter {
                channel != DiscoveryChannel.FINISHED || it.isFinishedDiscoveryBook()
            }
        }
    }

    val isResultMode = filtering || focused != null
    val featuredContext = "${selectedPlatform.id}/${channel.name}/featured"
    val resultsContext = "${selectedPlatform.id}/${channel.name}/$expanded/$category/$query"
    val featuredList = rememberSaveable(featuredContext, saver = LazyListState.Saver) { LazyListState() }
    val resultsList = rememberSaveable(resultsContext, saver = LazyListState.Saver) { LazyListState() }
    val positionContext = if (isResultMode) resultsContext else featuredContext
    val activeList = if (isResultMode) resultsList else featuredList
    val listKeys = when {
        uiState.isInitialLoading -> listOf("initial_loading")
        boards.isEmpty() && (uiState.lastRefreshFailed || selectedPlatform == DiscoveryPlatform.JJWXC) ->
            listOf("platform_empty_offline")
        isResultMode -> buildList {
            if (uiState.lastRefreshFailed) add("refresh_warning")
            if (rows.isEmpty()) add("empty_results")
            addAll(rows.map { "book:${it.compositeId}" })
        }
        else -> buildList {
            if (uiState.lastRefreshFailed) add("refresh_warning")
            if (bannerEntries.isNotEmpty()) add("banner_${channel.name}")
            add("quick_actions")
            if (picks.isNotEmpty()) add("personal_picks")
            if (sections.isEmpty()) add("empty_channel")
            previewSections.forEach { section ->
                add(section.headerKey)
                if (section.coverGrid) section.books.chunked(3).forEach { row ->
                    add("cover-row:${section.key}:${row.first().compositeId}")
                } else section.books.forEach { add(section.bookKey(it)) }
            }
            if (recent.isNotEmpty()) add("recent_updates")
            if (batchBooks.isNotEmpty()) add("everyone_watching")
        }
    }
    val coversByKey = remember(isResultMode, rows, previewSections) {
        buildMap {
            if (isResultMode) rows.forEach { put("book:${it.compositeId}", listOf(it)) }
            else previewSections.forEach { section ->
                if (section.coverGrid) section.books.chunked(3).forEach { row ->
                    put("cover-row:${section.key}:${row.first().compositeId}", row)
                } else section.books.forEach { put(section.bookKey(it), listOf(it)) }
            }
        }
    }
    PrefetchCovers(activeList, listKeys, coversByKey)
    var compactHeader by rememberSaveable(selectedPlatform.id) { mutableStateOf(false) }
    val latestSearchFocused by androidx.compose.runtime.rememberUpdatedState(searchFocused)
    val headerCollapseThreshold = with(LocalDensity.current) { 72.dp.roundToPx() }
    LaunchedEffect(activeList, headerCollapseThreshold) {
        var previousVisible = emptyList<Pair<Any, Int>>()
        var upwardDistance = 0
        var downwardDistance = 0
        snapshotFlow { activeList.layoutInfo.visibleItemsInfo.map { it.key to it.offset } }
            .collect { visible ->
                if (latestSearchFocused || isResultMode || visible.isEmpty()) {
                    previousVisible = visible
                    return@collect
                }
                val shared = previousVisible.firstNotNullOfOrNull { (key, oldOffset) ->
                    visible.firstOrNull { it.first == key }?.let { oldOffset - it.second }
                }
                if (shared != null && shared != 0) {
                    if (shared > 0) {
                        upwardDistance += shared
                        downwardDistance = 0
                        if (upwardDistance >= headerCollapseThreshold) {
                            compactHeader = true
                            upwardDistance = 0
                        }
                    } else {
                        downwardDistance += -shared
                        upwardDistance = 0
                        if (downwardDistance >= headerCollapseThreshold) {
                            compactHeader = false
                            expandSearchFromCompact = false
                            downwardDistance = 0
                        }
                    }
                }
                previousVisible = visible
            }
    }
    LaunchedEffect(expandSearchFromCompact) {
        if (expandSearchFromCompact) searchFocusRequester.requestFocus()
    }
    val isCompactTopBar = compactHeader && !searchFocused && !expandSearchFromCompact && !isResultMode
    LaunchedEffect(positionContext, listKeys, uiState.isInitialLoading) {
        if (uiState.isInitialLoading || listKeys.isEmpty()) return@LaunchedEffect
        val groupFallbacks = buildMap {
            if (isResultMode) {
                sections.forEach { board ->
                    rows.firstOrNull { result -> board.books.any { it.compositeId == result.compositeId } }
                        ?.let { put(board.slug, "book:${it.compositeId}") }
                }
            } else {
                previewSections.forEach { section ->
                    put(section.key, section.headerKey)
                    if (section.board.slug !in this) put(section.board.slug, section.headerKey)
                }
            }
        }
        val (index, offset) = vm.restorePosition(positionContext, listKeys, groupFallbacks)
        activeList.scrollToItem(index, offset)
        snapshotFlow {
            val first = activeList.layoutInfo.visibleItemsInfo.firstOrNull()
            Triple(first?.key?.toString(), activeList.firstVisibleItemScrollOffset, activeList.firstVisibleItemIndex)
        }.distinctUntilChanged().collect { (key, offset, index) ->
            if (key != null && key in listKeys) {
                val bookId = key.removePrefix("book:")
                val groupKey = if (key.startsWith("book:")) {
                    sections.firstOrNull { board -> board.books.any { it.compositeId == bookId } }?.slug.orEmpty()
                } else previewSections.firstOrNull { section ->
                    section.headerKey == key || section.books.any { section.bookKey(it) == key } ||
                        key.startsWith("cover-row:${section.key}:")
                }?.let { it.key } ?: key
                vm.savePosition(positionContext, key, offset, index, groupKey)
            }
        }
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    fun searchBySource() {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        keyboardController?.hide()
        vm.recordSearch(trimmed)
        onSearchSources(trimmed)
    }
    val exitResultMode: () -> Unit = {
        keyboardController?.hide()
        query = ""
        category = ""
        expanded = ""
    }
    BackHandler(enabled = LocalPageActive.current && isResultMode) { exitResultMode() }

    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val metaSeparator = stringResource(R.string.discovery_meta_separator)

    Column(Modifier.fillMaxSize().background(tokens.pageBackground)) {
        if (!isCompactTopBar) Box(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
        ) {
            val searchTools: @Composable () -> Unit = {
                TextButton(onClick = { keyboardController?.hide(); showInsights = true }) { Text(stringResource(R.string.discovery_all_platforms)) }
                if (uiState.recentSearches.isNotEmpty() && (searchFocused || recentSearchMenuOpen)) {
                    Box {
                        TextButton(onClick = { recentSearchMenuOpen = true }) {
                            Text(stringResource(R.string.discovery_recent_searches), maxLines = 1)
                        }
                        DropdownMenu(expanded = recentSearchMenuOpen, onDismissRequest = { recentSearchMenuOpen = false }) {
                            uiState.recentSearches.forEach { recent ->
                                DropdownMenuItem(
                                    text = { Text(recent, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    onClick = {
                                        query = recent
                                        category = ""
                                        expanded = ""
                                        recentSearchMenuOpen = false
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.discovery_clear_recent_searches)) },
                                onClick = { vm.clearRecentSearches(); recentSearchMenuOpen = false },
                            )
                        }
                    }
                }
            }
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (availablePlatforms.size > 1) {
                        PlatformPicker(selectedPlatform, availablePlatforms) {
                            keyboardController?.hide()
                            vm.selectPlatform(it)
                        }
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it; expanded = "" },
                        modifier = Modifier.weight(1f).focusRequester(searchFocusRequester)
                            .onFocusChanged { state ->
                                searchFocused = state.isFocused
                                if (state.isFocused) expandSearchFromCompact = false
                            },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.onSurface, fontSize = 14.sp),
                        cursorBrush = Brush.linearGradient(listOf(colors.primary, colors.primary)),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = {
                            searchBySource()
                        }),
                        decorationBox = { innerTextField ->
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = YueJingSpacing.MinTouchTarget)
                                    .background(tokens.cardSurface, CircleShape)
                                    .padding(horizontal = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null,
                                    tint = colors.onSurfaceVariant, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(8.dp))
                                Box(Modifier.weight(1f)) {
                                    if (query.isEmpty()) {
                                        val hint = stringResource(R.string.discovery_search_placeholder)
                                        Text(hint, fontSize = 14.sp, color = colors.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    innerTextField()
                                }
                            }
                        },
                    )
                    IconButton(onClick = { keyboardController?.hide(); onLibrary() }) {
                        Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.discovery_library_entry),
                            tint = colors.onSurface)
                    }
                }
                // Other ways to search matter only while searching.
                if (searchFocused || recentSearchMenuOpen || query.isNotBlank()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) { searchTools() }
                }
            }
        }

        YueJingPageTransition(
            target = if (isResultMode) DiscoveryResults(resultsList, rows, focused, category, query.isNotBlank()) else null,
            pageKey = { it != null },
            depth = { if (it == null) 0 else 1 },
            modifier = Modifier.weight(1f),
        ) { results ->
            Column(Modifier.fillMaxSize()) {
                if (results != null) {
                    // 榜单/分类/筛选结果固定顶栏（不随列表滚走）
                    Surface(
                        color = tokens.pageBackground,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .padding(start = 4.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(onClick = exitResultMode) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                        contentDescription = stringResource(R.string.discovery_back_to_featured),
                                        tint = colors.onSurface,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = if (results.category.isEmpty()) {
                                            Modifier
                                        } else {
                                            Modifier
                                                .heightIn(min = YueJingSpacing.MinTouchTarget)
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { pickCategory = true }
                                                .padding(horizontal = 4.dp)
                                        },
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = results.category.ifEmpty {
                                                results.board?.name ?: stringResource(R.string.discovery_search_results)
                                            },
                                            modifier = Modifier.weight(1f, fill = false),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (results.category.isNotEmpty()) {
                                            Icon(
                                                imageVector = Icons.Default.ArrowDropDown,
                                                contentDescription = stringResource(R.string.discovery_action_category),
                                                tint = colors.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    results.board?.takeUnless { results.finished }?.let {
                                        Text(
                                            text = formatFocusedBoardDateLabel(it),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                        }
                    }
                } else if (isCompactTopBar) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = YueJingSpacing.MinTouchTarget)
                            .clickable { compactHeader = false; expandSearchFromCompact = false }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PlatformPicker(selectedPlatform, availablePlatforms, vm::selectPlatform)
                        Row(
                            Modifier.weight(1f).horizontalScroll(rememberScrollState()).selectableGroup(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            platformChannels.forEach { tab ->
                                val selected = channel == tab
                                Text(
                                    text = stringResource(tab.labelRes),
                                    modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget).clickable {
                                        channel = tab
                                        category = ""
                                        query = ""
                                        expanded = ""
                                        compactHeader = false
                                    }.wrapContentHeight(Alignment.CenterVertically).padding(horizontal = 3.dp),
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                        IconButton(onClick = { expandSearchFromCompact = true }) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.discovery_search_placeholder))
                        }
                        IconButton(onClick = onLibrary) {
                            Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.discovery_library_entry))
                        }
                    }
                } else {
                    // 频道 Tab
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectableGroup()
                            .padding(horizontal = 8.dp),
                    ) {
                        platformChannels.forEach { tab ->
                            val active = channel == tab
                            Column(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = YueJingSpacing.MinTouchTarget)
                                    .selectable(
                                        selected = active,
                                        role = Role.Tab,
                                        onClick = {
                                            keyboardController?.hide()
                                            channel = tab
                                            category = ""
                                            query = ""
                                            expanded = ""
                                        },
                                    )
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = stringResource(tab.labelRes),
                                    fontSize = if (active) 19.sp else 16.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                    color = if (active) colors.onSurface else colors.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    Modifier
                                        .size(width = 18.dp, height = 3.dp)
                                        .background(if (active) colors.primary else Color.Transparent, CircleShape),
                                )
                            }
                        }
                    }
                }

                PullToRefreshBox(
                    isRefreshing = uiState.isRefreshing,
                    onRefresh = vm::refresh,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LazyColumn(
                        state = results?.list ?: featuredList,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            translationX = 28.dp.toPx() * channelOffset.value
                            alpha = 1f - kotlin.math.abs(channelOffset.value) * 0.55f
                        },
                        contentPadding = PaddingValues(bottom = 16.dp),
                    ) {
                    if (uiState.isInitialLoading) {
                        item(key = "initial_loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    } else if (boards.isEmpty() && (uiState.lastRefreshFailed || selectedPlatform == DiscoveryPlatform.JJWXC)) {
                        item(key = "platform_empty_offline") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (uiState.lastRefreshFailed) R.string.discovery_refresh_failed
                                        else R.string.discovery_jjwxc_empty_offline,
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                Button(onClick = vm::refresh, enabled = !uiState.isRefreshing) {
                                    Text(stringResource(R.string.library_browse_retry))
                                }
                            }
                        }
                    } else if (results != null) {
                        if (uiState.lastRefreshFailed && boards.isNotEmpty()) {
                            item(key = "refresh_warning") { DiscoveryRefreshWarning(vm::refresh) }
                        }
                        if (results.rows.isEmpty()) {
                            item(key = "empty_results") {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(stringResource(R.string.discovery_empty_search), color = colors.onSurfaceVariant)
                                    if (results.hasQuery) {
                                        Button(onClick = ::searchBySource) {
                                            Text(stringResource(R.string.discovery_search_sources))
                                        }
                                    }
                                    TextButton(onClick = exitResultMode) {
                                        Text(stringResource(if (results.filtering) R.string.discovery_clear_filters
                                            else R.string.discovery_back_to_featured))
                                    }
                                }
                            }
                        }
                        itemsIndexed(results.rows, key = { _, book -> "book:${book.compositeId}" }) { index, book ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(tokens.cardSurface),
                            ) {
                                if (index > 0) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                        thickness = 0.5.dp,
                                        color = tokens.divider,
                                    )
                                }
                                DiscoveryBookRow(
                                    book = book,
                                    metaSeparator = metaSeparator,
                                    showRankNumber = results.board != null && !results.finished && !results.filtering,
                                    onClick = { openDetail(book) },
                                )
                            }
                        }
                    } else {
                        if (uiState.lastRefreshFailed && boards.isNotEmpty()) {
                            item(key = "refresh_warning") { DiscoveryRefreshWarning(vm::refresh) }
                        }
                        // Keep gaps inside existing items so scroll restoration still matches listKeys.
                        val sectionGap = Modifier.height(10.dp)
                        if (bannerEntries.isNotEmpty()) {
                            item(key = "banner_${channel.name}") {
                                if (uiState.lastRefreshFailed) Spacer(sectionGap)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                ) {
                                    DiscoveryBannerPager(
                                        entries = bannerEntries,
                                        onBoardClick = { slug -> expanded = slug },
                                    )
                                }
                            }
                        }

                        item(key = "quick_actions") {
                            if (uiState.lastRefreshFailed || bannerEntries.isNotEmpty()) Spacer(sectionGap)
                            val channelKey = when (channel) {
                                DiscoveryChannel.ROMANCE -> "romance"
                                DiscoveryChannel.DANMEI -> "danmei"
                                else -> ""
                            }
                            val sectionSlugs = remember(sections) { sections.map(BookBoard::slug).toSet() }
                            val visibleQuickActions = remember(selectedPlatform, channelKey, sectionSlugs) {
                                if (selectedPlatform == DiscoveryPlatform.JJWXC) {
                                    QuickAction.entries.filter { action ->
                                        action == QuickAction.CATEGORY || action == QuickAction.FIND ||
                                            jjwxcQuickActionTargetSlug(channelKey, action.name) in sectionSlugs
                                    }
                                } else {
                                    QuickAction.entries
                                }
                            }
                            QuickActionCard(
                                platform = selectedPlatform,
                                actions = visibleQuickActions,
                                onAction = { action ->
                                    keyboardController?.hide()
                                    if (action == QuickAction.CATEGORY) {
                                        pickCategory = true
                                    } else if (action == QuickAction.FIND) {
                                        onCatalog()
                                    } else if (selectedPlatform == DiscoveryPlatform.JJWXC) {
                                        // Strictly stay within current channel; never fall back to another channel.
                                        val targetSlug = jjwxcQuickActionTargetSlug(channelKey, action.name)
                                        if (targetSlug != null && targetSlug in sectionSlugs) {
                                            expanded = targetSlug
                                        }
                                    } else {
                                        val keyword = when (action) {
                                            QuickAction.YUEPIAO -> "yuepiao"
                                            QuickAction.HOTSALES -> "hotsales"
                                            QuickAction.NEWBOOK -> if (channel == DiscoveryChannel.FEMALE) "newsign" else "pubnewbook"
                                            QuickAction.CATEGORY, QuickAction.FIND -> ""
                                        }
                                        expanded = (sections.firstOrNull { it.slug.contains(keyword) }
                                            ?: boards.firstOrNull { it.slug.contains(keyword) })?.slug.orEmpty()
                                    }
                                },
                            )
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                val suggestions by vm.recommendations.collectAsStateWithLifecycle()
                                if (suggestions.isNotEmpty()) {
                                    Text("猜你喜欢 · 相似作品", style = MaterialTheme.typography.titleMedium)
                                    BookChoices(suggestions.take(3), onOpenWork)
                                }
                            }
                        }

                        if (picks.isNotEmpty()) item(key = "personal_picks") {
                            Spacer(sectionGap)
                            DiscoveryShelf("猜你喜欢", picks) { openDetail(it, "猜你喜欢") }
                        }
                        if (sections.isEmpty()) {
                            item(key = "empty_channel") {
                                Spacer(sectionGap)
                                Text(
                                    text = stringResource(R.string.discovery_empty_channel),
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                )
                            }
                        }

                        previewSections.forEach { section ->
                            item(key = section.headerKey) {
                                Spacer(sectionGap)
                                Row(
                                    modifier = Modifier.fillMaxWidth().background(tokens.cardSurface)
                                        .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = if (section.coverGrid) 16.dp else 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = if (section.coverGrid) stringResource(R.string.discovery_finished_books)
                                                else section.board.name,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.onSurface,
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.discovery_more),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                            expanded = if (section.coverGrid) FINISHED_COLLECTION else section.board.slug
                                        }.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            if (section.coverGrid) {
                                items(
                                    items = section.books.chunked(3),
                                    key = { row -> "cover-row:${section.key}:${row.first().compositeId}" },
                                ) { row ->
                                    Row(
                                        Modifier.fillMaxWidth().background(tokens.cardSurface).padding(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        row.forEach { book ->
                                            Column(
                                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { openDetail(book) }
                                                    .padding(bottom = 16.dp),
                                                verticalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                DiscoveryCover(book, Modifier.fillMaxWidth(), "row")
                                                Text(book.title, style = MaterialTheme.typography.bodySmall,
                                                    fontWeight = FontWeight.Medium, color = colors.onSurface,
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                                Text(book.category, style = MaterialTheme.typography.labelSmall,
                                                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                items(section.books, key = section::bookKey) { book ->
                                    Column(Modifier.fillMaxWidth().background(tokens.cardSurface)) {
                                        if (section.books.firstOrNull() != book) {
                                            HorizontalDivider(Modifier.padding(horizontal = 16.dp), 0.5.dp, tokens.divider)
                                        }
                                        DiscoveryBookRow(
                                            book = book,
                                            metaSeparator = metaSeparator,
                                            showRankNumber = false,
                                            showRankTag = true,
                                            onClick = { openDetail(book) },
                                        )
                                        // The row already includes 10 dp of bottom padding.
                                        if (book == section.books.last()) Spacer(Modifier.height(6.dp))
                                    }
                                }
                            }
                        }

                        if (recent.isNotEmpty()) item(key = "recent_updates") {
                            Spacer(sectionGap)
                            DiscoveryShelf("最近更新", recent) { openDetail(it, "最近更新") }
                        }
                        if (batchBooks.isNotEmpty()) {
                            item(key = "everyone_watching") {
                                Spacer(sectionGap)
                                EveryoneWatchingCard(
                                    books = batchBooks,
                                    canRefresh = channelBooks.size > 4,
                                    onBookClick = { openDetail(it, "everyone") },
                                    onRefresh = { batchSeed++ },
                                )
                            }
                        }
                    }
                    }
                }
            }
        }
    }

    if (pickCategory) {
        val categories = remember(all) {
            all.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
        }
        DiscoveryCategorySheet(
            categories = categories,
            selected = category,
            onDismiss = { pickCategory = false },
            onSelect = { name ->
                query = ""
                category = name
                expanded = ""
                pickCategory = false
            },
        )
    }
}

@Composable
private fun DiscoveryRefreshWarning(onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().background(colors.errorContainer).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.discovery_refresh_stale), modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall, color = colors.onErrorContainer)
        TextButton(onClick = onRetry) { Text(stringResource(R.string.library_browse_retry)) }
    }
}

@Composable
private fun DiscoveryBannerPager(
    entries: List<BannerEntry>,
    onBoardClick: (String) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val fontScale = LocalDensity.current.fontScale
    val lifecycleOwner = LocalLifecycleOwner.current
    val pagerState = rememberPagerState(pageCount = { entries.size })
    val motion = androidx.compose.ui.platform.LocalContext.current
    val touchExploration = (motion.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE)
        as android.view.accessibility.AccessibilityManager).isTouchExplorationEnabled

    LaunchedEffect(entries) {
        if (entries.isNotEmpty() && pagerState.currentPage >= entries.size) {
            pagerState.scrollToPage(0)
        }
    }

    // Pause auto-scroll when lifecycle is not RESUMED and disable when only 1 banner exists.
    LaunchedEffect(entries.size, lifecycleOwner) {
        if (entries.size <= 1 || touchExploration || !android.animation.ValueAnimator.areAnimatorsEnabled()) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(BANNER_ROTATE_INTERVAL_MS)
                if (!pagerState.isScrollInProgress && entries.size > 1) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % entries.size)
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp)),
    ) {
        // Keep 4:1 aspect ratio at standard widths, while expanding cleanly on narrow screens
        // (320dp) or enlarged font scales (1.15x/1.3x/1.5x) so 2-line titles never clip vertically.
        val ratioHeight = (maxWidth / 4f).coerceAtMost(168.dp)
        val minTextHeight = ((16f + 4f + 44f) * fontScale + 22f).dp
        val bannerHeight = if (ratioHeight >= minTextHeight) ratioHeight else minTextHeight

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val entry = entries[page]
            val bannerRes = remember(entry.book.category) {
                DiscoveryBannerMapper.bannerResFor(entry.book.category)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bannerHeight)
                    .background(tokens.discoveryHeroBackground)
                    .clickable { onBoardClick(entry.board.slug) },
            ) {
                Image(
                    painter = painterResource(bannerRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                colorStops = arrayOf(
                                    0.0f to tokens.discoveryHeroScrimStart,
                                    0.50f to tokens.discoveryHeroScrimMid,
                                    0.76f to tokens.discoveryHeroScrimEnd,
                                ),
                            ),
                        ),
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(0.62f)
                        .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = entry.board.name,
                        fontFamily = FontFamily.Serif,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 22.sp,
                        color = tokens.discoveryHeroOnBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(
                            R.string.discovery_hero_rank,
                            entry.book.title,
                            entry.book.rank,
                        ),
                        color = tokens.goldAccent.copy(alpha = 0.92f),
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (entries.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(entries.size) { index ->
                    val selected = pagerState.currentPage == index
                    Box(
                        modifier = Modifier
                            .size(width = if (selected) 12.dp else 5.dp, height = 5.dp)
                            .clip(CircleShape)
                            .background(if (selected) tokens.bannerDotActive else tokens.bannerDotInactive),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickActionCard(
    platform: DiscoveryPlatform,
    actions: List<QuickAction>,
    onAction: (QuickAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            actions.forEach { action ->
                val tint = when (action) {
                    QuickAction.CATEGORY -> tokens.discoveryCategoryBadge
                    QuickAction.FIND -> colors.primary
                    QuickAction.YUEPIAO -> tokens.discoveryYuepiaoBadge
                    QuickAction.HOTSALES -> tokens.discoveryHotsalesBadge
                    QuickAction.NEWBOOK -> tokens.discoveryNewbookBadge
                }
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onAction(action) }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    QuickActionArt(action, tint)
                    Text(
                        text = stringResource(
                            if (platform == DiscoveryPlatform.JJWXC) action.jjwxcLabelRes else action.qidianLabelRes,
                        ),
                        fontSize = 12.sp,
                        color = colors.onSurface,
                    )
                }
            }
        }
    }
}

// All artwork shares a 40-unit viewport.
@Composable
private fun QuickActionArt(action: QuickAction, tint: Color) {
    val silhouette = remember(action) {
        val path = when (action) {
            QuickAction.CATEGORY -> "M5 12a7 7 0 1 0 14 0a7 7 0 1 0 -14 0 " +
                "M25 5h6q4 0 4 4v6q0 4 -4 4h-6q-4 0 -4 -4v-6q0 -4 4 -4 " +
                "M9 21h6q4 0 4 4v6q0 4 -4 4h-6q-4 0 -4 -4v-6q0 -4 4 -4 " +
                "M25 21h6q4 0 4 4v6q0 4 -4 4h-6q-4 0 -4 -4v-6q0 -4 4 -4"
            QuickAction.FIND -> "M4 17a13 13 0 1 0 26 0a13 13 0 1 0 -26 0Z M24 29L29 24L36 31Q38 34 36 36Q34 38 31 36Z"
            QuickAction.YUEPIAO -> "M5 10L29 5Q33 4 34 8L36 14Q30 19 37 22L38 26Q39 30 35 31L10 36Q6 37 5 33L4 28Q10 23 3 20L2 15Q1 11 5 10Z"
            QuickAction.HOTSALES -> "M4 13Q3 11 6 12L13 17L19 6Q20 4 21 6L27 17L34 12Q37 11 36 14L33 30Q32 34 28 34H12Q8 34 7 30Z"
            QuickAction.NEWBOOK -> "M11 5H30Q34 5 34 9V32Q34 35 31 35H11Q6 35 6 30V10Q6 5 11 5Z"
        }
        PathParser().parsePathString(path).toPath()
    }
    val highlight = when (action) {
        QuickAction.CATEGORY -> Color(0xFFFFB18F)
        QuickAction.FIND -> androidx.compose.ui.graphics.lerp(tint, Color.White, 0.5f)
        QuickAction.YUEPIAO -> Color(0xFFC2ABFF)
        QuickAction.HOTSALES -> Color(0xFFFFE780)
        QuickAction.NEWBOOK -> Color(0xFF8AE7E3)
    }
    val ink = Color.White.copy(alpha = 0.92f)
    Canvas(Modifier.size(36.dp)) {
        scale(size.width / 40f, pivot = Offset.Zero) {
            drawCircle(
                Brush.radialGradient(
                    listOf(tint.copy(alpha = .14f), Color.Transparent),
                    Offset(20f, 30f),
                    18f,
                ),
                18f,
                Offset(20f, 30f),
            )
            drawPath(silhouette, Brush.linearGradient(listOf(highlight, tint), Offset(9f, 6f), Offset(25f, 35f)))
            when (action) {
                QuickAction.CATEGORY -> drawCircle(ink.copy(alpha = .45f), 2f, Offset(10f, 10f))
                QuickAction.FIND -> drawCircle(ink, 7.5f, Offset(17f, 17f))
                QuickAction.YUEPIAO -> {
                    drawArc(ink, 40f, 180f, false, Offset(12f, 12f),
                        androidx.compose.ui.geometry.Size(16f, 16f))
                    drawCircle(ink, 1.8f, Offset(23f, 16f))
                }
                QuickAction.HOTSALES -> {
                    drawCircle(ink, 3f, Offset(20f, 21f))
                    drawLine(ink, Offset(13f, 29f), Offset(27f, 29f), 2f, StrokeCap.Round)
                }
                QuickAction.NEWBOOK -> {
                    drawLine(ink.copy(alpha = .4f), Offset(11f, 6f), Offset(11f, 33f), 1.5f)
                    drawLine(ink, Offset(25f, 5f), Offset(25f, 17f), 7f)
                    drawLine(ink, Offset(11f, 31f), Offset(32f, 31f), 3f, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun EveryoneWatchingCard(
    books: List<RankedBook>,
    canRefresh: Boolean,
    onBookClick: (RankedBook) -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.discovery_everyone_watching),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for (i in 0 until 4) {
                val book = books.getOrNull(i)
                if (book != null) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onBookClick(book) },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        DiscoveryCover(book, Modifier.fillMaxWidth(), "everyone")
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
        if (canRefresh) {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRefresh)
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.discovery_refresh_batch),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.primary,
                )
            }
        }
    }
}

@Composable
private fun DiscoveryBookRow(
    book: RankedBook,
    metaSeparator: String,
    showRankNumber: Boolean,
    showRankTag: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showRankNumber) {
            Text(
                text = book.rank.toString(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (book.rank <= 3) FontWeight.Bold else FontWeight.Medium,
                color = if (book.rank <= 3) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier.width(28.dp),
            )
        }
        DiscoveryCover(book, Modifier.width(62.dp), "row")
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = book.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val intro = remember(book.intro, book.title) { rankedPreview(book.intro, book.title) }
            if (intro.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = intro,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = colors.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val meta = listOf(book.category, book.status)
                    .filter(String::isNotBlank)
                    .distinct()
                    .joinToString(metaSeparator)
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (showRankTag && !showRankNumber && book.rank in 1..3) {
                    Text(
                        text = "No. ${book.rank}",
                        color = tokens.onGoldAccent,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .background(tokens.goldAccentSubtle, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun formatFocusedBoardDateLabel(board: BookBoard): String {
    val isHistorical = remember(board.date) { DiscoveryBoardDatePolicy.isHistorical(board.date) }
    val isFetched = board.dateMeaning == "fetched_date"
    return when {
        isFetched && isHistorical -> stringResource(R.string.discovery_board_fetched_date_historical, board.date)
        isFetched -> stringResource(R.string.discovery_board_fetched_date, board.date)
        isHistorical -> stringResource(R.string.discovery_board_date_historical, board.date)
        else -> stringResource(R.string.discovery_board_date, board.date)
    }
}

@Composable
internal fun DiscoveryCover(book: RankedBook, modifier: Modifier, slot: String? = null) {
    val context = LocalContext.current
    Box(
        modifier
            .aspectRatio(0.75f)
            .coverTransition(book.compositeId, slot)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(com.yuejing.reader.core.model.bookCoverPlaceholderArgb(book.title))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = book.title,
            modifier = Modifier.padding(5.dp),
            color = Color.White,
            fontFamily = FontFamily.Serif,
            maxLines = 3,
            fontSize = 12.sp,
            overflow = TextOverflow.Ellipsis,
        )
        AsyncImage(
            model = remember(context, book) { thumbnail(context, book) },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun DiscoveryShelf(title: String, choices: List<PersonalPick>, open: (RankedBook) -> Unit) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    var page by remember(choices) { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().background(tokens.cardSurface).padding(horizontal = 16.dp).padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontWeight = FontWeight.Medium, fontSize = 18.sp, color = colors.onSurface)
            if (choices.size > 4) androidx.compose.material3.TextButton(onClick = { page = (page + 1) % ((choices.size + 3) / 4) }) {
                Text(stringResource(R.string.discovery_refresh_batch))
            }
        }
        androidx.compose.animation.Crossfade(page, animationSpec = androidx.compose.animation.core.tween(200),
            label = "discoveryBatch") { index ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val batch = choices.drop(index * 4).take(4)
                batch.forEach { pick ->
                    Column(Modifier.weight(1f).clickable { open(pick.book) }, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        DiscoveryCover(pick.book, Modifier.fillMaxWidth(), title)
                        Text(pick.book.title, style = MaterialTheme.typography.bodySmall, color = colors.onSurface,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(pick.reason.removePrefix("相同标签 · ").removePrefix("常读分类 · "),
                            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(4 - batch.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
