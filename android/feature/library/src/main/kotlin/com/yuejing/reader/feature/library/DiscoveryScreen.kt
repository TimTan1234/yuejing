package com.yuejing.reader.feature.library

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookBoard
import com.yuejing.reader.core.model.RankedBook
import kotlinx.coroutines.delay

private enum class DiscoveryChannel(@StringRes val labelRes: Int) {
    NEW(R.string.discovery_channel_new),
    MALE(R.string.discovery_channel_male),
    FEMALE(R.string.discovery_channel_female),
    FINISHED(R.string.discovery_channel_finished),
}

private enum class QuickAction(
    @StringRes val labelRes: Int,
    @StringRes val badgeRes: Int,
) {
    CATEGORY(R.string.discovery_action_category, R.string.discovery_badge_category),
    YUEPIAO(R.string.discovery_action_yuepiao, R.string.discovery_badge_yuepiao),
    HOTSALES(R.string.discovery_action_hotsales, R.string.discovery_badge_hotsales),
    NEWBOOK(R.string.discovery_action_newbook, R.string.discovery_badge_newbook),
}

private data class BannerEntry(
    val board: BookBoard,
    val book: RankedBook,
)

private data class RankedEntry(
    val boardName: String,
    val book: RankedBook,
)

private val FINISHED_BOOK_STATUSES = setOf("完结", "完本", "已完结")
private const val BANNER_ROTATE_INTERVAL_MS = 5_000L

@Composable
internal fun DiscoveryScreen(
    onLibrary: () -> Unit,
    onSearchSources: (String) -> Unit,
    onOpenBookDetail: (bookId: String?, rankedBookId: String?) -> Unit,
) {
    val vm: DiscoveryViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val loaded = uiState.boards
    val boards = loaded.orEmpty()
    var channel by rememberSaveable { mutableStateOf(DiscoveryChannel.MALE) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var pickCategory by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf("") }

    fun openDetail(book: RankedBook) {
        val localBookId = uiState.matchedLocalBookIds[book.id]
        onOpenBookDetail(localBookId, if (localBookId == null) book.id else null)
    }

    val all = remember(boards) { boards.flatMap { it.books }.distinctBy { it.id } }
    val boardNameByBookId = remember(boards) {
        buildMap {
            boards.forEach { board ->
                board.books.forEach { book ->
                    putIfAbsent(book.id, board.name)
                }
            }
        }
    }
    val sections = remember(boards, channel) {
        boards.filter {
            when (channel) {
                DiscoveryChannel.MALE -> it.channel == "male"
                DiscoveryChannel.FEMALE -> it.channel == "female"
                DiscoveryChannel.NEW -> it.slug.contains("new")
                DiscoveryChannel.FINISHED -> true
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

    val placeholderTitle = all.getOrNull(if (all.isEmpty()) 0 else tickerIndex % all.size)?.title
    val focused = boards.find { it.slug == expanded }
    val filtering = query.isNotBlank() || category.isNotEmpty()
    val rows: List<RankedEntry> = remember(filtering, all, category, query, focused, channel, boardNameByBookId) {
        if (filtering) {
            val trimmed = query.trim()
            all.filter {
                (category.isEmpty() || it.category == category) &&
                    (it.title.contains(trimmed, true) || it.author.contains(trimmed, true))
            }.map { book ->
                RankedEntry(boardName = boardNameByBookId[book.id].orEmpty(), book = book)
            }
        } else {
            focused?.books.orEmpty().filter {
                channel != DiscoveryChannel.FINISHED || it.status in FINISHED_BOOK_STATUSES
            }.map { book ->
                RankedEntry(boardName = focused?.name.orEmpty(), book = book)
            }
        }
    }

    val list = rememberLazyListState()
    LaunchedEffect(channel, query, category, expanded) { list.scrollToItem(0) }
    BackHandler(enabled = filtering || focused != null) {
        query = ""
        category = ""
        expanded = ""
    }

    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val metaSeparator = stringResource(R.string.discovery_meta_separator)
    val keyboardController = LocalSoftwareKeyboardController.current

    Column(Modifier.fillMaxSize().background(tokens.pageBackground)) {
        // 顶栏：胶囊搜索框（占位文字轮播书名）+ 图标文字书库入口
        Row(
            Modifier
                .fillMaxWidth()
                .background(tokens.pageBackground)
                .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; expanded = "" },
                modifier = Modifier.weight(1f),
                placeholder = {
                    val hint = if (placeholderTitle != null) {
                        stringResource(R.string.discovery_search_book_hint, placeholderTitle)
                    } else {
                        stringResource(R.string.discovery_search_placeholder)
                    }
                    Text(
                        text = hint,
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        val trimmed = query.trim()
                        if (trimmed.isNotEmpty()) {
                            keyboardController?.hide()
                            onSearchSources(trimmed)
                        }
                    },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = colors.primary,
                    unfocusedContainerColor = tokens.cardSurface,
                    focusedContainerColor = tokens.cardSurface,
                ),
            )
            Spacer(Modifier.width(6.dp))
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onLibrary)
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

        // 频道 Tab
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
        ) {
            DiscoveryChannel.entries.forEach { tab ->
                val active = !filtering && focused == null && channel == tab
                Column(
                    Modifier
                        .clickable {
                            channel = tab
                            category = ""
                            query = ""
                            expanded = ""
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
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

        LazyColumn(
            state = list,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loaded == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            } else if (filtering || focused != null) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = category.ifEmpty {
                                    focused?.name ?: stringResource(R.string.discovery_search_results)
                                },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                            )
                            focused?.let {
                                Text(
                                    text = stringResource(R.string.discovery_board_date, it.date),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        TextButton(onClick = { category = ""; query = ""; expanded = "" }) {
                            Text(stringResource(R.string.discovery_back_to_featured))
                        }
                    }
                }
                if (rows.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.discovery_empty_search),
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
                items(rows, key = { it.book.id }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.cardSurface,
                    ) {
                        DiscoveryBookRow(
                            book = entry.book,
                            boardName = entry.boardName,
                            metaSeparator = metaSeparator,
                            showRankNumber = focused != null && !filtering,
                            onClick = { openDetail(entry.book) },
                        )
                    }
                }
            } else {
                if (bannerEntries.isNotEmpty()) {
                    item(key = "banner_${channel.name}") {
                        DiscoveryBannerPager(
                            entries = bannerEntries,
                            onBookClick = ::openDetail,
                        )
                    }
                }

                item(key = "quick_actions") {
                    QuickActionAndTickerCard(
                        oneLinerBook = oneLiners.getOrNull(if (oneLiners.isEmpty()) 0 else tickerIndex % oneLiners.size),
                        onAction = { action ->
                            if (action == QuickAction.CATEGORY) {
                                pickCategory = true
                            } else {
                                if (channel == DiscoveryChannel.FINISHED) {
                                    channel = DiscoveryChannel.MALE
                                }
                                val prefix = if (channel == DiscoveryChannel.FEMALE) "female-" else ""
                                expanded = when (action) {
                                    QuickAction.YUEPIAO -> prefix + "yuepiao"
                                    QuickAction.HOTSALES -> prefix + "hotsales"
                                    QuickAction.NEWBOOK -> if (prefix.isEmpty()) "pubnewbook" else "female-newsign"
                                    QuickAction.CATEGORY -> ""
                                }
                            }
                        },
                        onOneLinerClick = ::openDetail,
                    )
                }

                if (sections.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.discovery_empty_channel),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                items(sections, key = { it.slug }) { board ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = tokens.cardSurface,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = board.name,
                                    modifier = Modifier.weight(1f),
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.onSurface,
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = tokens.cardSurfaceElevated,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { expanded = board.slug },
                                ) {
                                    Text(
                                        text = stringResource(R.string.discovery_more),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                            board.books.take(3).forEach { book ->
                                DiscoveryBookRow(
                                    book = book,
                                    boardName = board.name,
                                    metaSeparator = metaSeparator,
                                    showRankNumber = false,
                                    onClick = { openDetail(book) },
                                )
                            }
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

    if (pickCategory) {
        val categories = remember(all) {
            all.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
        }
        AlertDialog(
            onDismissRequest = { pickCategory = false },
            containerColor = tokens.cardSurface,
            title = {
                Text(
                    stringResource(R.string.discovery_action_category),
                    color = colors.onSurface,
                )
            },
            text = {
                LazyColumn {
                    items(categories) { name ->
                        TextButton(
                            onClick = {
                                query = ""
                                category = name
                                expanded = ""
                                pickCategory = false
                            },
                        ) {
                            Text(name)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickCategory = false }) {
                    Text(stringResource(R.string.discovery_close))
                }
            },
        )
    }
}

@Composable
private fun DiscoveryBannerPager(
    entries: List<BannerEntry>,
    onBookClick: (RankedBook) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val pagerState = rememberPagerState(pageCount = { entries.size })

    LaunchedEffect(entries.size) {
        if (entries.size <= 1) return@LaunchedEffect
        while (true) {
            delay(BANNER_ROTATE_INTERVAL_MS)
            if (!pagerState.isScrollInProgress) {
                pagerState.animateScrollToPage((pagerState.currentPage + 1) % entries.size)
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp)),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
        ) { page ->
            val entry = entries[page]
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(tokens.discoveryHeroBackground)
                    .clickable { onBookClick(entry.book) },
            ) {
                AsyncImage(
                    model = coverModel(entry.book),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier
                        .matchParentSize()
                        .scale(1.18f)
                        .blur(18.dp),
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    tokens.detailHeaderScrimBottom,
                                    tokens.detailHeaderScrimTop,
                                ),
                            ),
                        ),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.discovery_hero_rank,
                                entry.board.name,
                                entry.book.rank,
                            ),
                            color = tokens.discoveryHeroAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = entry.book.title,
                            fontFamily = FontFamily.Serif,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 28.sp,
                            color = tokens.discoveryHeroOnBackground,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DiscoveryCover(entry.book, Modifier.width(68.dp))
                }
            }
        }

        if (entries.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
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
    oneLinerBook: RankedBook?,
    onAction: (QuickAction) -> Unit,
    onOneLinerClick: (RankedBook) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = tokens.cardSurface,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                QuickAction.entries.forEach { action ->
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
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(tint, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(action.badgeRes),
                                color = tokens.discoveryOnBadge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = stringResource(action.labelRes),
                            fontSize = 12.sp,
                            color = colors.onSurface,
                        )
                    }
                }
            }
            if (oneLinerBook != null) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = 0.5.dp,
                    color = tokens.divider,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOneLinerClick(oneLinerBook) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (oneLinerBook.category.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = colors.primary,
                        ) {
                            Text(
                                text = oneLinerBook.category,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = tokens.cardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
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
}

@Composable
private fun DiscoveryBookRow(
    book: RankedBook,
    boardName: String,
    metaSeparator: String,
    showRankNumber: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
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
                text = book.intro,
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
                    .joinToString(metaSeparator)
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (boardName.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color.Transparent,
                        border = BorderStroke(0.75.dp, colors.primary),
                    ) {
                        Text(
                            text = stringResource(R.string.discovery_board_rank_tag, boardName, book.rank),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
                if (book.category.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = tokens.tagChipBackground,
                    ) {
                        Text(
                            text = book.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = tokens.tagChipText,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

private fun firstSentence(intro: String): String {
    val trimmed = intro.trim()
    val endIdx = trimmed.indexOfFirst { it == '。' || it == '！' || it == '？' || it == '\n' }
    return if (endIdx >= 0) trimmed.substring(0, endIdx + 1) else trimmed
}

@Composable
private fun coverModel(book: RankedBook): String {
    val context = LocalContext.current
    val covers = remember(context) { context.assets.list("qidian/covers").orEmpty().toSet() }
    return if ("${book.id}.jpg" in covers) "file:///android_asset/qidian/covers/${book.id}.jpg" else book.cover
}

@Composable
private fun DiscoveryCover(book: RankedBook, modifier: Modifier) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(6.dp))
            .background(tokens.discoveryCoverPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = book.title,
            modifier = Modifier.padding(5.dp),
            color = tokens.discoveryOnCoverPlaceholder,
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
