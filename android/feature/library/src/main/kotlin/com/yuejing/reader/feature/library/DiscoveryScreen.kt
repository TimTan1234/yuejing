package com.yuejing.reader.feature.library

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.IconButton
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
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

private val FINISHED_BOOK_STATUSES = setOf("完结", "完本", "已完结")
private const val BANNER_ROTATE_INTERVAL_MS = 5_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoveryScreen(
    onLibrary: () -> Unit,
    onSearchSources: (String) -> Unit,
    onOpenBookDetail: (bookId: String?, rankedBookId: String?) -> Unit,
) {
    val vm: DiscoveryViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        vm.refreshIfStale()
    }
    val holder = rememberSaveableStateHolder()
    holder.SaveableStateProvider(uiState.selectedPlatform.id) {
        DiscoveryPlatformContent(uiState, vm, onLibrary, onSearchSources, onOpenBookDetail)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DiscoveryPlatformContent(
    uiState: DiscoveryUiState,
    vm: DiscoveryViewModel,
    onLibrary: () -> Unit,
    onSearchSources: (String) -> Unit,
    onOpenBookDetail: (String?, String?) -> Unit,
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

    fun openDetail(book: RankedBook) {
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
                board.copy(books = board.books.filter { it.status in FINISHED_BOOK_STATUSES })
            } else {
                board
            }
        }.filter { it.books.isNotEmpty() }
    }
    val channelBooks = remember(sections) {
        sections.flatMap { it.books }.distinctBy { it.id }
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

    val oneLiners = remember(channelBooks) {
        channelBooks.filter { it.intro.isNotBlank() }.take(8)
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

    var tickerIndex by remember { mutableIntStateOf(0) }
    LaunchedEffect(all.size) {
        if (all.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(BANNER_ROTATE_INTERVAL_MS)
            tickerIndex++
        }
    }

    val focused = boards.find { it.slug == expanded }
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
                channel != DiscoveryChannel.FINISHED || it.status in FINISHED_BOOK_STATUSES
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
    val listKeys = if (isResultMode) rows.map { "book:${it.compositeId}" } else buildList {
        if (bannerEntries.isNotEmpty()) add("banner_${channel.name}")
        add("quick_actions")
        if (sections.isEmpty()) add("empty_channel")
        addAll(sections.map { it.slug })
        if (batchBooks.isNotEmpty()) add("everyone_watching")
    }
    LaunchedEffect(positionContext, listKeys, uiState.isInitialLoading) {
        if (uiState.isInitialLoading || listKeys.isEmpty()) return@LaunchedEffect
        val (index, offset) = vm.restorePosition(positionContext, listKeys)
        activeList.scrollToItem(index, offset)
        snapshotFlow {
            val first = activeList.layoutInfo.visibleItemsInfo.firstOrNull()
            Triple(first?.key?.toString(), activeList.firstVisibleItemScrollOffset, activeList.firstVisibleItemIndex)
        }.distinctUntilChanged().collect { (key, offset, index) ->
            if (key != null && key in listKeys) vm.savePosition(positionContext, key, offset, index)
        }
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val exitResultMode: () -> Unit = {
        keyboardController?.hide()
        query = ""
        category = ""
        expanded = ""
    }
    BackHandler(enabled = isResultMode) { exitResultMode() }

    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val metaSeparator = stringResource(R.string.discovery_meta_separator)

    Column(Modifier.fillMaxSize().background(tokens.pageBackground)) {
        // 顶栏：胶囊搜索框（占位文字轮播书名）+ 图标文字书库入口
        Row(
            Modifier
                .fillMaxWidth()
                .background(tokens.pageBackground)
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it; expanded = "" },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = TextStyle(color = colors.onSurface, fontSize = 14.sp),
                cursorBrush = Brush.linearGradient(listOf(colors.primary, colors.primary)),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    val trimmed = query.trim()
                    if (trimmed.isNotEmpty()) {
                        keyboardController?.hide()
                        onSearchSources(trimmed)
                    }
                }),
                decorationBox = { innerTextField ->
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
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
            Spacer(Modifier.width(6.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable {
                        keyboardController?.hide()
                        onLibrary()
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = null,
                    tint = colors.onSurface,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.discovery_library_entry),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                )
            }
        }

        if (isResultMode) {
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
                                modifier = if (category.isEmpty()) {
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
                                    text = category.ifEmpty {
                                        focused?.name ?: stringResource(R.string.discovery_search_results)
                                    },
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (category.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = stringResource(R.string.discovery_action_category),
                                        tint = colors.onSurfaceVariant,
                                    )
                                }
                            }
                            focused?.let {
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
        } else {
            // 平台切换（仅在配置了晋江地址时显示）
            if (availablePlatforms.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    availablePlatforms.forEach { platform ->
                        val selected = platform == selectedPlatform
                        val labelRes = if (platform == DiscoveryPlatform.JJWXC) {
                            R.string.discovery_platform_jjwxc
                        } else {
                            R.string.discovery_platform_qidian
                        }
                        Surface(
                            color = if (selected) colors.primary else tokens.cardSurface,
                            shape = CircleShape,
                            modifier = Modifier
                                .clip(CircleShape)
                                .selectable(
                                    selected = selected,
                                    role = Role.Tab,
                                    onClick = {
                                        keyboardController?.hide()
                                        vm.selectPlatform(platform)
                                    },
                                )
                                .heightIn(min = 36.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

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
                state = if (filtering || focused != null) resultsList else featuredList,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (filtering || focused != null) 0.dp else 10.dp),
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
            } else if (isResultMode) {
                if (rows.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.discovery_empty_search),
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                        )
                    }
                }
                itemsIndexed(rows, key = { _, book -> "book:${book.compositeId}" }) { index, book ->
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
                            showRankNumber = focused != null && !filtering,
                            onClick = { openDetail(book) },
                        )
                    }
                }
            } else {
                if (bannerEntries.isNotEmpty()) {
                    item(key = "banner_${channel.name}") {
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
                    val channelKey = when (channel) {
                        DiscoveryChannel.ROMANCE -> "romance"
                        DiscoveryChannel.DANMEI -> "danmei"
                        else -> ""
                    }
                    val sectionSlugs = remember(sections) { sections.map(BookBoard::slug).toSet() }
                    val visibleQuickActions = remember(selectedPlatform, channelKey, sectionSlugs) {
                        if (selectedPlatform == DiscoveryPlatform.JJWXC) {
                            QuickAction.entries.filter { action ->
                                action == QuickAction.CATEGORY ||
                                    jjwxcQuickActionTargetSlug(channelKey, action.name) in sectionSlugs
                            }
                        } else {
                            QuickAction.entries
                        }
                    }
                    QuickActionAndTickerCard(
                        platform = selectedPlatform,
                        actions = visibleQuickActions,
                        oneLinerBook = oneLiners.getOrNull(if (oneLiners.isEmpty()) 0 else tickerIndex % oneLiners.size),
                        onAction = { action ->
                            keyboardController?.hide()
                            if (action == QuickAction.CATEGORY) {
                                pickCategory = true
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
                                    QuickAction.CATEGORY -> ""
                                }
                                expanded = (sections.firstOrNull { it.slug.contains(keyword) }
                                    ?: boards.firstOrNull { it.slug.contains(keyword) })?.slug.orEmpty()
                            }
                        },
                        onOneLinerClick = ::openDetail,
                    )
                }

                if (sections.isEmpty()) {
                    item(key = "empty_channel") {
                        Text(
                            text = stringResource(R.string.discovery_empty_channel),
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }

                items(sections, key = { it.slug }) { board ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(tokens.cardSurface)
                            .padding(bottom = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = board.name,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                )
                                Text(
                                    text = formatCompactBoardDateLabel(board),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = stringResource(R.string.discovery_more),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { expanded = board.slug }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                        val previewBooks = board.books.take(3)
                        previewBooks.forEachIndexed { index, book ->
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
                                showRankNumber = false,
                                showRankTag = true,
                                onClick = { openDetail(book) },
                            )
                        }
                    }
                }

                if (batchBooks.isNotEmpty()) {
                    item(key = "everyone_watching") {
                        EveryoneWatchingCard(
                            books = batchBooks,
                            canRefresh = channelBooks.size > 4,
                            onBookClick = ::openDetail,
                            onRefresh = { batchSeed++ },
                        )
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
private fun DiscoveryBannerPager(
    entries: List<BannerEntry>,
    onBoardClick: (String) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val fontScale = LocalDensity.current.fontScale
    val lifecycleOwner = LocalLifecycleOwner.current
    val pagerState = rememberPagerState(pageCount = { entries.size })

    LaunchedEffect(entries) {
        if (entries.isNotEmpty() && pagerState.currentPage >= entries.size) {
            pagerState.scrollToPage(0)
        }
    }

    // Pause auto-scroll when lifecycle is not RESUMED and disable when only 1 banner exists.
    LaunchedEffect(entries.size, lifecycleOwner) {
        if (entries.size <= 1) return@LaunchedEffect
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
            .clip(RoundedCornerShape(12.dp)),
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
private fun QuickActionAndTickerCard(
    platform: DiscoveryPlatform,
    actions: List<QuickAction>,
    oneLinerBook: RankedBook?,
    onAction: (QuickAction) -> Unit,
    onOneLinerClick: (RankedBook) -> Unit,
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
        if (oneLinerBook != null) {
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                thickness = 0.5.dp,
                color = tokens.divider,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOneLinerClick(oneLinerBook) }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (oneLinerBook.category.isNotBlank()) {
                    Text(
                        text = oneLinerBook.category,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.tagChipText,
                        modifier = Modifier
                            .background(tokens.tagChipBackground, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Text(
                    text = firstSentence(oneLinerBook.intro),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

// All artwork shares a 40-unit viewport. Cache paths across ticker updates.
@Composable
private fun QuickActionArt(action: QuickAction, tint: Color) {
    val silhouette = remember(action) {
        val path = when (action) {
            QuickAction.CATEGORY -> "M5 12a7 7 0 1 0 14 0a7 7 0 1 0 -14 0 " +
                "M25 5h6q4 0 4 4v6q0 4 -4 4h-6q-4 0 -4 -4v-6q0 -4 4 -4 " +
                "M9 21h6q4 0 4 4v6q0 4 -4 4h-6q-4 0 -4 -4v-6q0 -4 4 -4 " +
                "M25 21h6q4 0 4 4v6q0 4 -4 4h-6q-4 0 -4 -4v-6q0 -4 4 -4"
            QuickAction.YUEPIAO -> "M5 10L29 5Q33 4 34 8L36 14Q30 19 37 22L38 26Q39 30 35 31L10 36Q6 37 5 33L4 28Q10 23 3 20L2 15Q1 11 5 10Z"
            QuickAction.HOTSALES -> "M4 13Q3 11 6 12L13 17L19 6Q20 4 21 6L27 17L34 12Q37 11 36 14L33 30Q32 34 28 34H12Q8 34 7 30Z"
            QuickAction.NEWBOOK -> "M11 5H30Q34 5 34 9V32Q34 35 31 35H11Q6 35 6 30V10Q6 5 11 5Z"
        }
        PathParser().parsePathString(path).toPath()
    }
    val highlight = when (action) {
        QuickAction.CATEGORY -> Color(0xFFFFB18F)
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
                        DiscoveryCover(book, Modifier.fillMaxWidth())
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
        DiscoveryCover(book, Modifier.width(62.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = book.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = remember(book.intro, book.title) { cleanIntro(book.intro, book.title) },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = colors.onSurfaceVariant,
            )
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

private fun firstSentence(intro: String): String {
    val trimmed = cleanIntro(intro)
    val endIdx = trimmed.indexOfFirst { it == '。' || it == '！' || it == '？' || it == '\n' }
    return if (endIdx >= 0) trimmed.substring(0, endIdx + 1) else trimmed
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
private fun formatCompactBoardDateLabel(board: BookBoard): String {
    val isHistorical = remember(board.date) { DiscoveryBoardDatePolicy.isHistorical(board.date) }
    val isFetched = board.dateMeaning == "fetched_date"
    return when {
        isFetched && isHistorical -> stringResource(R.string.discovery_board_fetched_compact_historical, board.date)
        isFetched -> stringResource(R.string.discovery_board_fetched_date, board.date)
        isHistorical -> stringResource(R.string.discovery_board_date_compact_historical, board.date)
        else -> board.date
    }
}

@Composable
private fun coverModel(book: RankedBook): String {
    if (book.platform == DiscoveryPlatform.QIDIAN) {
        val context = LocalContext.current
        val covers = remember(context) { context.assets.list("qidian/covers").orEmpty().toSet() }
        if ("${book.id}.jpg" in covers) {
            return "file:///android_asset/qidian/covers/${book.id}.jpg"
        }
    }
    return book.cover
}

@Composable
private fun DiscoveryCover(book: RankedBook, modifier: Modifier) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier
            .aspectRatio(0.75f)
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
            model = coverModel(book),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
