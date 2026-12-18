package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.YueJingPageTransition
import com.yuejing.reader.core.designsystem.component.LocalPageActive
import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.data.*
import com.yuejing.reader.core.designsystem.component.YueJingBadgeTone
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingErrorState
import com.yuejing.reader.core.designsystem.component.YueJingPrimaryButton
import com.yuejing.reader.core.designsystem.component.YueJingStatusBadge
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

private val labels = mapOf(
    "updated" to "最近更新", "added" to "最近收录", "words" to "字数", "score" to "评分",
    "ongoing" to "连载", "completed" to "完结", "male" to "男频", "female" to "女频",
    "free" to "免费", "paid" to "付费", "all" to "全部", "any" to "任一",
    "audience" to "频道", "access" to "收费", "pov" to "视角", "tagMatch" to "标签匹配",
    "status" to "状态", "1m" to "近1月", "3m" to "近3月", "6m" to "近半年",
    "1y" to "近1年", "2y" to "近2年", "4y" to "近4年",
    "min_score" to "评分", "min_recs" to "推荐", "min_fans" to "粉丝", "min_reads" to "阅读",
    "min_favs" to "收藏", "min_flowers" to "鲜花", "min_ratings" to "评分人数",
    "min_pop" to "人气", "min_likes" to "点赞",
)

internal fun catalogLabel(id: String) = labels[id] ?: id

/** 848768 becomes 84.9万; smaller numbers stay as they are. */
internal fun amount(n: Number): String {
    val value = n.toDouble()
    fun short(unit: Double) = String.format(java.util.Locale.US, "%.1f", value / unit).removeSuffix(".0")
    return when {
        value >= 1e8 -> "${short(1e8)}亿"
        value >= 1e4 -> "${short(1e4)}万"
        else -> n.toString().removeSuffix(".0")
    }
}

/** Each active condition with the filters that remain once it is removed. */
internal fun CatalogFilters.conditions(): List<Pair<String, CatalogFilters>> = listOfNotNull(
    status?.let { (labels[it] ?: it) to copy(status = null) },
    genre?.let { it to copy(genre = null, subgenre = null) },
    subgenre?.let { it to copy(subgenre = null) },
    minWords?.let { "${amount(it)}字以上" to copy(minWords = null) },
    maxWords?.let { "${amount(it)}字以下" to copy(maxWords = null) },
    updated?.let { (labels[it] ?: it) to copy(updated = null) },
    ("隐藏停更" to copy(hideDropped = false)).takeIf { hideDropped },
    audience?.let { (labels[it] ?: it) to copy(audience = null) },
    pov?.let { it to copy(pov = null) },
    access?.let { (labels[it] ?: it) to copy(access = null) },
    minimum?.let { "${labels[it.param]} ≥ ${amount(it.value)}" to copy(minimum = null) },
    tagMatch?.let { "标签匹配${labels[it] ?: it}" to copy(tagMatch = null) },
) + tags.map { tag ->
    val left = tags - tag
    tag to copy(tags = left, tagMatch = tagMatch.takeIf { left.size > 1 })
} + excludeTags.map { "排除$it" to copy(excludeTags = excludeTags - it) }

private fun CatalogFilters.summary() = conditions().joinToString(" · ") { it.first }

/** "3 天前更新"; blank when the platform gave no readable time. */
internal fun updatedText(iso: String?, now: java.time.Instant = java.time.Instant.now()): String {
    val time = runCatching { java.time.OffsetDateTime.parse(iso).toInstant() }.getOrNull() ?: return ""
    val days = java.time.Duration.between(time, now).toDays()
    return when {
        days < 1 -> "今天更新"
        days < 30 -> "$days 天前更新"
        days < 365 -> "${days / 30} 个月前更新"
        else -> "${days / 365} 年前更新"
    }
}

/** A row that scrolls under both screen edges. */
@Composable
private fun Rail(scroll: ScrollState = rememberScrollState(), gap: Int = 8, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = YueJingSpacing.MinTouchTarget).horizontalScroll(scroll).padding(horizontal = YueJingSpacing.ScreenHorizontal),
        horizontalArrangement = Arrangement.spacedBy(gap.dp), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

@Composable
internal fun CatalogScreen(vm: DiscoveryViewModel, onOpen: (InsightBook) -> Unit, state: CatalogState = vm.catalog,
                           show: ((String) -> Unit)? = null, back: () -> Unit) {
    fun leave() {
        if (state.selected != null) state.selected = null else back()
    }
    BackHandler(enabled = LocalPageActive.current) { leave() }
    val api = vm.insights
    val revision by api.sessionRevision.collectAsState()
    remember(revision) { state.useSession(revision) }
    var query by state::query
    var error by remember(revision, query.source) { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    fun notify(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    val selected = state.selected
    var favorites by remember(selected) { mutableStateOf(api.favorites()) }
    var saved by remember { mutableStateOf(api.savedQueries()) }
    var savedOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    fun save(list: List<CatalogQuery>) {
        if (api.saveQueries(list)) saved = list else notify("保存失败")
    }
    val o = state.options

    YueJingPageTransition(selected, depth = { if (it == null) 0 else 1 }) { selected ->
        Column(Modifier.fillMaxSize()) {
            val title = selected?.title ?: when (query.action) {
                "like" -> "与《${query.title}》类似"
                "lists" -> "收录《${query.title}》的书单"
                "board" -> "全平台榜单"
                "favorites" -> "收藏的书单"
                else -> "找书"
            }
            YueJingTopBar(::leave, {
                if (show != null && selected == null) PageTabs(query.action, show)
                else Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }) {
                if (selected != null) {
                    val rest = favorites.filterNot { it.source == selected.source && it.id == selected.id }
                    val added = rest.size < favorites.size
                    TextButton({
                        val next = if (added) rest else listOf(selected) + rest
                        if (api.saveFavorites(next)) favorites = next else notify("保存失败")
                    }) { Text(if (added) "取消收藏" else "收藏") }
                } else {
                    query.id?.let { id ->
                        val seed = InsightBook(query.source, "", id, "https://daosearch.io/${query.source}/book/$id", query.title)
                        if (seed.validLink()) Credit(seed, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (o != null && query.action == "catalog") TextButton({ savedOpen = true }) { Text("常用条件") }
                }
            }
            if (selected == null && query.action == "favorites") {
                if (favorites.isEmpty()) YueJingEmptyState("还没有收藏的书单")
                LazyColumn(Modifier.fillMaxSize(), state = state.results.list) {
                    items(favorites) { ref -> ListRow(ref) { state.openList(ref) } }
                }
                return@Column
            }
            if (!api.connected) {
                Column(Modifier.verticalScroll(rememberScrollState()).imePadding().padding(YueJingSpacing.ScreenHorizontal),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("按平台、分类、标签、字数和评分找书", style = MaterialTheme.typography.titleMedium)
                    AccessForm(api)
                }
                return@Column
            }
            if (selected != null) {
                key(state.members) {
                    CatalogResults(vm, state.members, CatalogQuery(selected.source, action = "list", listId = selected.id), onOpen)
                }
                return@Column
            }
            if (query.action == "lists") {
                CatalogResults(vm, state.results, query, onOpen, openList = state::openList)
                return@Column
            }
            if (query.action == "board") {
                LaunchedEffect(revision, query.source, attempt) {
                    if (state.boards != null) return@LaunchedEffect
                    error = ""
                    try {
                        val index = api.load("boards", mapOf("source" to query.source))
                        state.platforms = index.platforms.ifEmpty { state.platforms }
                        state.boards = index.boards
                        index.boards.firstOrNull()?.let { query = query.copy(board = it.code, channel = it.default) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = insightProblem(e).message
                    }
                }
                if (state.platforms.isNotEmpty()) PlatformTabs(state.platforms, query.source) { id ->
                    if (id != query.source) {
                        state.boards = null
                        query = CatalogQuery(id, action = "board")
                    }
                }
                val boards = state.boards
                when {
                    error.isNotBlank() -> YueJingErrorState(error, { attempt++ })
                    boards == null -> Column { repeat(6) { SkeletonRow() } }
                    boards.isEmpty() -> YueJingEmptyState("这个平台暂无榜单")
                    else -> {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Rail(gap = 0) {
                                boards.forEach { b ->
                                    CatalogChip(b.title, query.board == b.code,
                                        { query = query.copy(board = b.code, channel = b.default) }, plain = true)
                                }
                            }
                            val channels = boards.find { it.code == query.board }?.channels.orEmpty()
                            if (channels.size > 1) Rail {
                                channels.forEach { (code, label) ->
                                    CatalogChip(label, query.channel == code, { query = query.copy(channel = code) })
                                }
                            }
                        }
                        key(state.results) { CatalogResults(vm, state.results, query, onOpen) }
                    }
                }
                return@Column
            }
            LaunchedEffect(revision, query.source, attempt) {
                if (state.options != null) return@LaunchedEffect
                error = ""
                try {
                    val loaded = requireNotNull(api.load("options", mapOf("source" to query.source)).options)
                    ensureActive()
                    val supported = query.supported(loaded)
                    if (query != supported) notify("已移除不支持的条件")
                    query = supported
                    state.options = loaded
                    state.platforms = loaded.platforms
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = insightProblem(e).message
                }
            }
            if (query.action == "catalog" && state.platforms.isNotEmpty()) PlatformTabs(state.platforms, query.source) { query = query.copy(source = it) }
            if (o == null) {
                if (error.isBlank()) Column { repeat(6) { SkeletonRow() } } else YueJingErrorState(error, { attempt++ })
                return@Column
            }
            if (savedOpen) SavedSheet(query, saved, o, { savedOpen = false },
                onSave = { save((listOf(query) + saved).distinct().take(20)) }, onDelete = { save(saved - it) }) {
                query = it
                savedOpen = false
            }
            if (editing) CatalogFilterSheet(o, query.filters, { editing = false }) {
                query = query.copy(filters = it)
                editing = false
            }
            val genres = remember(query.source) { ScrollState(0) }
            key(state.results) {
                CatalogResults(vm, state.results, query, onOpen, o, genres, { query = it }, { editing = true })
            }
        }
    }
}

@Composable
private fun PageTabs(current: String, show: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.selectableGroup()) {
        listOf("catalog" to "找书", "board" to "榜单", "favorites" to "书单").forEach { (id, name) ->
            val active = id == current
            Box(Modifier.selectable(active, role = Role.Tab) { show(id) }.heightIn(min = YueJingSpacing.MinTouchTarget)
                .padding(end = 16.dp), contentAlignment = Alignment.Center) {
                Text(name, style = if (active) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                    color = if (active) colors.onSurface else colors.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PlatformTabs(platforms: Map<String, String>, current: String, select: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState((platforms.keys.indexOf(current) - 1).coerceAtLeast(0))
    LazyRow(Modifier.fillMaxWidth().selectableGroup(), state = list, contentPadding = PaddingValues(horizontal = 6.dp)) {
        items(platforms.entries.toList(), key = { it.key }) { (id, name) ->
            val active = id == current
            Column(
                Modifier.selectable(active, role = Role.Tab) { select(id) }
                    .heightIn(min = YueJingSpacing.MinTouchTarget).padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Text(name, fontSize = if (active) 18.sp else 16.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    color = if (active) colors.onSurface else colors.onSurfaceVariant, maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.size(width = 18.dp, height = 3.dp).background(if (active) colors.primary else Color.Transparent, CircleShape))
            }
        }
    }
}

internal fun InsightResponse.hasNext(page: Int) = page < last

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CatalogResults(vm: DiscoveryViewModel, results: CatalogResultsState, query: CatalogQuery, onOpen: (InsightBook) -> Unit,
                           o: CatalogOptions? = null, genres: ScrollState = rememberScrollState(), change: (CatalogQuery) -> Unit = {},
                           filter: () -> Unit = {}, openList: (BookListRef) -> Unit = {}) {
    val shelf by vm.catalogShelf.collectAsState(emptySet<String>() to emptySet<Pair<String, String>>())
    val tokens = YueJingThemeTokens.extendedColors
    val books = results.books
    val result = results.response
    var page by results::page
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(results.loadedPage < results.page) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(page, attempt) {
        if (results.loadedPage >= page) return@LaunchedEffect
        loading = true
        error = ""
        try {
            if (page == 1) delay(600)
            var response = vm.insights.catalog(query.copy(page = page))
            if (query.action == "like" && page == 1 && response.books.isEmpty() && response.last <= 1) {
                response = vm.insights.load("similar", mapOf("source" to query.source, "id" to requireNotNull(query.id)))
                    .copy(reason = "暂无匹配，以下为相似推荐")
            }
            ensureActive()
            results.add(page, response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = insightProblem(e).message
        }
        loading = false
    }
    fun filters(f: CatalogFilters) = change(query.copy(filters = f))
    LazyColumn(Modifier.fillMaxSize(), state = results.list, contentPadding = PaddingValues(bottom = 16.dp)) {
        if (o != null) item(key = "conditions") {
            Column(Modifier.padding(top = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (o.genres.isNotEmpty()) Rail(genres, gap = 0) {
                    CatalogChip("全部", query.filters.genre == null, { filters(query.filters.copy(genre = null, subgenre = null)) }, plain = true)
                    o.genres.keys.forEach { name ->
                        CatalogChip(name, query.filters.genre == name, { filters(query.filters.copy(genre = name, subgenre = null)) }, plain = true)
                    }
                }
                Conditions(query.filters, o, ::filters)
            }
        }
        if (o != null) stickyHeader(key = "toolbar") {
            Toolbar(query, o, result, { change(query.copy(sort = it)) }, filter)
        }
        if (result?.reason?.startsWith("暂无匹配") == true && books.isNotEmpty()) item(key = "reason") {
            Text(result.reason, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(results.lists) { ref -> ListRow(ref) { openList(ref) } }
        itemsIndexed(books, key = { _, b -> b.source + ":" + b.id }) { index, b ->
            if (index > 0) HorizontalDivider(Modifier.background(tokens.cardSurface).padding(start = 100.dp, end = 16.dp), 0.5.dp, tokens.divider)
            val onShelf = "${b.source}:${b.id}" in shelf.first ||
                (b.author.isNotBlank() && (b.title to b.author) in shelf.second)
            CatalogRow(b, onShelf, query.action == "list") { onOpen(b) }
        }
        // No key: the list would follow this row down when the first books replace the placeholders.
        item {
            when {
                loading && books.isEmpty() && results.lists.isEmpty() -> Column { repeat(6) { SkeletonRow() } }
                loading -> SkeletonRow()
                error.isNotBlank() -> YueJingErrorState(error, { attempt++ })
                result?.hasNext(page) == true -> {
                    if (o != null && page == 1 && result?.manual == false) LaunchedEffect(Unit) { page = 2 }
                    else TextButton({ loading = true; page++ }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(if (o != null && result?.manual == true) "接近或超过按页额度 · 加载更多" else "加载更多")
                    }
                }
                result?.reason == "not_supported" -> YueJingEmptyState("这个平台暂不支持")
                query.action == "lists" && results.lists.isEmpty() -> YueJingEmptyState("还没有书单收录这本书")
                books.isEmpty() && results.lists.isEmpty() -> if (query.filters == CatalogFilters()) YueJingEmptyState(if (query.action == "catalog") "这个平台暂时没有可显示的书" else "暂时没有可显示的书")
                    else YueJingEmptyState("没有符合条件的书", actionLabel = "清空条件",
                        onAction = { filters(CatalogFilters()) })
                else -> Text("没有更多了", Modifier.fillMaxWidth().padding(20.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** Ready-made searches while nothing is chosen, then the chosen conditions. The category has its own row above. */
@Composable
private fun Conditions(f: CatalogFilters, o: CatalogOptions, change: (CatalogFilters) -> Unit) {
    val active = f.copy(genre = null).conditions()
    Rail {
        if (active.isEmpty()) {
            fun preset(p: CatalogFilters) = change(p.copy(genre = f.genre))
            CatalogChip("完结长篇", false, { preset(CatalogFilters(status = "completed", minWords = 1000000)) })
            CatalogChip("短篇完结", false, { preset(CatalogFilters(status = "completed", maxWords = 100000)) })
            o.minimums["min_score"]?.lastOrNull()?.let {
                CatalogChip("高分", false, { preset(CatalogFilters(minimum = Minimum("min_score", it))) })
            }
            o.choices["updated"]?.firstOrNull()?.let { CatalogChip("最近更新", false, { preset(CatalogFilters(updated = it)) }) }
        } else {
            active.forEach { (name, left) ->
                CatalogChip(name, true, { change(left.copy(genre = f.genre)) }) {
                    Icon(Icons.Default.Close, "移除", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            TextButton({ change(CatalogFilters(genre = f.genre)) }) { Text("清空") }
        }
    }
}

@Composable
private fun Toolbar(query: CatalogQuery, o: CatalogOptions, result: InsightResponse?, sort: (String) -> Unit, filter: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    var open by remember { mutableStateOf(false) }
    val current = query.sort ?: o.defaultSort
    fun name(id: String) = o.sortLabels[id] ?: catalogLabel(id)
    Column(Modifier.fillMaxWidth().background(tokens.pageBackground)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton({ open = true }, contentPadding = PaddingValues(start = 8.dp, end = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                    Text(name(current), style = MaterialTheme.typography.titleMedium)
                    Icon(Icons.Default.ArrowDropDown, "选择排序", tint = colors.onSurfaceVariant)
                }
                DropdownMenu(open, { open = false }) {
                    o.sorts.forEach { id ->
                        DropdownMenuItem({ Text(name(id)) }, { open = false; sort(id) },
                            trailingIcon = if (id == current) ({ Icon(Icons.Default.Check, "当前排序", tint = colors.primary) }) else null)
                    }
                }
            }
            Text(result?.total?.let { if (result.capped) "$it+ 本" else "${amount(it)} 本" }.orEmpty(), Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1)
            val count = query.filters.conditions().size
            TextButton(filter, contentPadding = PaddingValues(horizontal = 8.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = if (count > 0) colors.primary else colors.onSurface)) {
                val ink = LocalContentColor.current
                Canvas(Modifier.size(16.dp)) {
                    listOf(0f, 0.2f, 0.36f).forEachIndexed { i, inset ->
                        val y = size.height * (0.2f + 0.3f * i)
                        drawLine(ink, Offset(size.width * inset, y), Offset(size.width * (1 - inset), y), 1.8.dp.toPx(), StrokeCap.Round)
                    }
                }
                Text(if (count > 0) "筛选 $count" else "筛选", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.titleMedium)
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
    }
}

@Composable
private fun CatalogRow(b: InsightBook, onShelf: Boolean, showPlatform: Boolean, open: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().background(YueJingThemeTokens.extendedColors.cardSurface).clickable(onClick = open)
        .padding(start = 16.dp, top = 14.dp, end = 8.dp, bottom = 4.dp)) {
        DetailCover(b.title, b.cover.ifBlank { null }, Modifier.padding(bottom = 10.dp).width(72.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            b.position?.let { rank ->
                val move = when (b.movement) {
                    "new" -> "新上榜"
                    "up" -> "↑${kotlin.math.abs(b.change ?: 0)}"
                    "down" -> "↓${kotlin.math.abs(b.change ?: 0)}"
                    else -> "持平"
                }
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(if (rank <= 3) colors.primary else colors.onSurface, fontWeight = FontWeight.Bold)) { append("第 $rank 名") }
                    append("  $move")
                }, Modifier.padding(bottom = 2.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(b.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = colors.onSurface,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (onShelf) YueJingStatusBadge("在书架", tone = YueJingBadgeTone.Success)
            }
            Text(b.author, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(b.platform.takeIf { showPlatform }, b.genre, b.status, b.words?.takeIf { it > 0 }?.let { "${amount(it)}字" },
                updatedText(b.updatedAt).takeIf { b.status != "完结" }).filter(String::isNotBlank).joinToString(" · "),
                Modifier.padding(top = 2.dp, end = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            b.stars?.let { Text("推荐 $it 星", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = colors.primary) }
            if (b.note.isNotBlank()) Text(b.note, Modifier.padding(top = 4.dp, end = 8.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                // The figure comes as "近14天读者 375.8万".
                Text(buildAnnotatedString {
                    val value = b.metric.substringAfterLast(' ', "")
                    if (value.isNotEmpty()) withStyle(SpanStyle(colors.primary, 16.sp, FontWeight.SemiBold)) { append("$value ") }
                    append(if (value.isEmpty()) b.metric else b.metric.substringBeforeLast(' '))
                }, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Credit(b, MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ListRow(ref: BookListRef, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(YueJingThemeTokens.extendedColors.cardSurface).clickable(onClick = open)
        .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(ref.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SkeletonRow() {
    val tone = YueJingThemeTokens.extendedColors.tagChipBackground
    @Composable fun Bar(width: Float) = Box(Modifier.fillMaxWidth(width).height(12.dp).clip(RoundedCornerShape(6.dp)).background(tone))
    Row(Modifier.fillMaxWidth().background(YueJingThemeTokens.extendedColors.cardSurface).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Box(Modifier.width(72.dp).aspectRatio(0.75f).clip(RoundedCornerShape(8.dp)).background(tone))
        Column(Modifier.weight(1f).padding(start = 12.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Bar(0.8f); Bar(0.35f); Bar(0.6f)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedSheet(query: CatalogQuery, saved: List<CatalogQuery>, o: CatalogOptions, close: () -> Unit,
                       onSave: () -> Unit, onDelete: (CatalogQuery) -> Unit, use: (CatalogQuery) -> Unit) {
    val tokens = YueJingThemeTokens.extendedColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(close, sheetState = sheetState, containerColor = tokens.cardSurface) {
        YueJingBottomSheetScaffold("常用条件", rememberSheetClose(sheetState, close), footer = {
            YueJingPrimaryButton(if (query in saved) "当前条件已保存" else "保存当前条件", onSave, Modifier.fillMaxWidth(), enabled = query !in saved)
        }) {
            if (saved.isEmpty()) YueJingEmptyState("还没有常用条件")
            LazyColumn {
                items(saved) { q ->
                    Row(Modifier.fillMaxWidth().clickable { use(q) }.padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(q.filters.summary().ifBlank { "全部作品" }, style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface)
                            Text(listOfNotNull(o.platforms[q.source], q.sort?.let { "按${o.sortLabels[it] ?: catalogLabel(it)}排序" })
                                .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton({ onDelete(q) }) { Icon(Icons.Default.Delete, "删除", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}
