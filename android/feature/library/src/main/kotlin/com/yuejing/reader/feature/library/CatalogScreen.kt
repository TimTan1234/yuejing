package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.*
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

@Composable
private fun Strip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        content = content)
}

@Composable
internal fun CatalogScreen(vm: DiscoveryViewModel, onOpen: (InsightBook) -> Unit, state: CatalogState = vm.catalog, back: () -> Unit) {
    fun leave() {
        if (state.selected != null) state.selected = null else back()
    }
    BackHandler { leave() }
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
    var history by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    fun save(list: List<CatalogQuery>) {
        if (api.saveQueries(list)) saved = list else notify("保存失败")
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().padding(horizontal = 14.dp)) {
        Strip {
            TextButton(::leave) { Text("返回") }
            val title = selected?.title ?: when (query.action) {
                "like" -> "与《${query.title}》类似"
                "lists" -> "收录《${query.title}》的书单"
                "board" -> "全平台榜单"
                "favorites" -> "收藏的书单"
                else -> "找书"
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (selected == null) query.id?.let { id ->
                val seed = InsightBook(query.source, "", id, "https://daosearch.io/${query.source}/book/$id", query.title)
                if (seed.validLink()) Credit(seed)
            }
            if (selected != null) {
                val rest = favorites.filterNot { it.source == selected.source && it.id == selected.id }
                val added = rest.size < favorites.size
                TextButton({
                    val next = if (added) rest else listOf(selected) + rest
                    if (api.saveFavorites(next)) favorites = next else notify("保存失败")
                }) { Text(if (added) "取消收藏" else "收藏") }
            }
            if (state.options != null && query.action == "catalog") {
                TextButton({
                    save((listOf(query) + saved).distinct().take(20))
                    if (query in saved) notify("已保存")
                }) { Text("保存条件") }
                if (saved.isNotEmpty()) TextButton({ history = true }) { Text("已保存") }
            }
        }
        if (selected == null && query.action == "favorites") {
            LazyColumn(state = state.results.list) {
                items(favorites) { ref -> TextButton({ state.openList(ref) }) { Text(ref.title) } }
                if (favorites.isEmpty()) item { Text("暂无收藏") }
            }
            return@Column
        }
        if (!api.connected) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AccessForm(api)
            }
            return@Column
        }
        if (selected != null) {
            key(state.members) {
                CatalogResults(vm, state.members, CatalogQuery(selected.source, action = "list", listId = selected.id),
                    null, {}, onOpen)
            }
            return@Column
        }
        if (query.action == "lists") {
            CatalogResults(vm, state.results, query, null, {}, onOpen, state::openList)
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
            Strip {
                state.platforms.forEach { (id, name) ->
                    FilterChip(query.source == id, {
                        if (id != query.source) {
                            state.boards = null
                            query = CatalogQuery(id, action = "board")
                        }
                    }, { Text(name) })
                }
            }
            val boards = state.boards
            when {
                error.isNotBlank() -> TextButton({ attempt++ }) { Text("$error 重试") }
                boards == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                boards.isEmpty() -> Text("暂无榜单")
                else -> {
                    Strip {
                        boards.forEach { b ->
                            FilterChip(query.board == b.code, { query = query.copy(board = b.code, channel = b.default) },
                                { Text(b.title) })
                        }
                    }
                    Strip {
                        boards.find { it.code == query.board }?.channels?.forEach { (code, label) ->
                            FilterChip(query.channel == code, { query = query.copy(channel = code) }, { Text(label) })
                        }
                    }
                    key(state.results) { CatalogResults(vm, state.results, query, null, {}, onOpen) }
                }
            }
            return@Column
        }
        LaunchedEffect(revision, query.source, attempt) {
            if (state.options != null) return@LaunchedEffect
            error = ""
            try {
                val o = requireNotNull(api.load("options", mapOf("source" to query.source)).options)
                ensureActive()
                val supported = query.supported(o)
                if (query != supported) notify("已移除不支持的条件")
                query = supported
                state.options = o
                state.platforms = o.platforms
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = insightProblem(e).message
            }
        }
        if (query.action == "catalog") Strip {
            state.platforms.forEach { (id, name) ->
                FilterChip(query.source == id, { query = query.copy(source = id) }, { Text(name) })
            }
        }
        val o = state.options
        if (o == null) {
            if (error.isBlank()) LinearProgressIndicator(Modifier.fillMaxWidth())
            else TextButton({ attempt++ }) { Text("$error 重试") }
            return@Column
        }
        if (history) AlertDialog(onDismissRequest = { history = false }, title = { Text("已保存条件") },
            text = {
                LazyColumn {
                    items(saved) { q ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(listOfNotNull(o.platforms[q.source], q.filters.summary(), q.sort?.let { labels[it] ?: it })
                                .joinToString(" ").trim(), Modifier.weight(1f).clickable {
                                    query = q
                                    history = false
                                }.padding(vertical = 12.dp))
                            TextButton({ save(saved - q) }) { Text("删除") }
                        }
                    }
                }
            }, confirmButton = { TextButton({ history = false }) { Text("关闭") } })
        if (editing) FilterDialog(o, query.filters, { editing = false }) {
            query = query.copy(filters = it)
            editing = false
        }
        Strip {
            Button({ editing = true }) { Text("筛选") }
            val conditions = query.filters.conditions()
            if (conditions.isNotEmpty()) {
                conditions.forEach { (name, remaining) ->
                    InputChip(true, { query = query.copy(filters = remaining) }, { Text(name) },
                        trailingIcon = { Icon(Icons.Default.Close, "移除", Modifier.size(16.dp)) })
                }
                TextButton({ query = query.copy(filters = CatalogFilters()) }) { Text("清空") }
            } else {
                fun preset(f: CatalogFilters) { query = query.copy(filters = f) }
                TextButton({ preset(CatalogFilters(status = "completed", minWords = 1000000)) }) { Text("完结长篇") }
                TextButton({ preset(CatalogFilters(status = "completed", maxWords = 100000)) }) { Text("短篇完结") }
                TextButton({ preset(CatalogFilters(updated = o.choices["updated"]?.first())) }) { Text("最近更新") }
                o.minimums["min_score"]?.lastOrNull()?.let {
                    TextButton({ preset(CatalogFilters(minimum = Minimum("min_score", it))) }) { Text("高分") }
                }
            }
        }
        key(state.results) {
            CatalogResults(vm, state.results, query, o, { query = query.copy(sort = it) }, onOpen)
        }
    }
}

internal fun InsightResponse.hasNext(page: Int) = page < last

@Composable
private fun CatalogResults(vm: DiscoveryViewModel, results: CatalogResultsState, query: CatalogQuery, o: CatalogOptions?,
                           sort: (String) -> Unit, onOpen: (InsightBook) -> Unit, openList: (BookListRef) -> Unit = {}) {
    val shelf by vm.catalogShelf.collectAsState(emptySet<String>() to emptySet<Pair<String, String>>())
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
    if (o != null) Strip {
        result?.total?.let { Text(if (result.capped) "$it+ 本" else "${amount(it)} 本") }
        o.sorts.forEach { id ->
            FilterChip((query.sort ?: o.defaultSort) == id, { sort(id) }, { Text(o.sortLabels[id] ?: labels[id] ?: id) })
        }
    }
    LazyColumn(state = results.list) {
        if (result?.reason == "not_supported") item { Text("平台暂不支持") }
        if (result?.reason?.startsWith("暂无匹配") == true && books.isNotEmpty()) item { Text(result.reason) }
        items(results.lists) { ref -> TextButton({ openList(ref) }) { Text(ref.title) } }
        items(books, key = { it.source + ":" + it.id }) { b ->
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().clickable { onOpen(b) }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                DetailCover(b.title, b.cover.ifBlank { null }, Modifier.width(58.dp))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    b.position?.let { rank ->
                        val delta = when (b.movement) {
                            "new" -> "新上榜"
                            "up" -> "↑${kotlin.math.abs(b.change ?: 0)}"
                            "down" -> "↓${kotlin.math.abs(b.change ?: 0)}"
                            else -> "持平"
                        }
                        Text("第${rank}名 · $delta", color = MaterialTheme.colorScheme.primary)
                    }
                    Text(b.title, style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(b.platform.takeIf { query.action == "list" }, b.author, b.genre, b.status, b.words?.let { "${amount(it)}字" })
                        .filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    if (b.note.isNotBlank()) Text(b.note, style = MaterialTheme.typography.bodyMedium)
                    b.stars?.let { Text("推荐 $it 星") }
                    if (b.metric.isNotBlank()) Text(b.metric, style = MaterialTheme.typography.labelLarge)
                    if ("${b.source}:${b.id}" in shelf.first ||
                        (b.author.isNotBlank() && (b.title to b.author) in shelf.second)) Text("在书架", color = MaterialTheme.colorScheme.primary)
                }
                Credit(b)
            }
        }
        item {
            when {
                loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                error.isNotBlank() -> TextButton({ attempt++ }) { Text("$error 重试") }
                result?.hasNext(page) == true -> {
                    if (o != null && page == 1 && result?.manual == false) LaunchedEffect(Unit) { page = 2 }
                    else TextButton({ loading = true; page++ }, Modifier.fillMaxWidth()) {
                        Text(if (o != null && result?.manual == true) "接近或超过按页额度 · 加载更多" else "加载更多")
                    }
                }
                result?.reason == "not_supported" -> Unit
                query.action == "lists" -> Text(if (results.lists.isEmpty()) "暂无书单" else "已到末页")
                books.isEmpty() -> Text("暂无匹配作品")
                else -> Text("已到末页", Modifier.padding(12.dp))
            }
        }
    }
}

@Composable
private fun FilterDialog(o: CatalogOptions, original: CatalogFilters, close: () -> Unit,
                         apply: (CatalogFilters) -> Unit) {
    var f by remember { mutableStateOf(original) }
    var search by remember { mutableStateOf("") }
    val tags = remember(search, o) { o.tags.filter { it.contains(search.trim()) } }
    val lengths = (o.lengths + listOfNotNull(f.minWords, f.maxWords)).distinct().sorted()
    val valid = (f.minWords ?: 0) <= (f.maxWords ?: Int.MAX_VALUE)
    AlertDialog(onDismissRequest = close, title = { Text("筛选条件") },
        text = {
            LazyColumn {
                item {
                    o.choices.forEach { (name, values) ->
                        val selected = when (name) {
                            "status" -> f.status
                            "updated" -> f.updated
                            "tagMatch" -> if (f.tags.size > 1) f.tagMatch ?: "all" else return@forEach
                            "pov" -> f.pov
                            "access" -> f.access
                            "audience" -> f.audience
                            else -> return@forEach
                        }
                        Choice(labels[name] ?: name, values, selected) {
                            f = when (name) {
                                "status" -> f.copy(status = it)
                                "updated" -> f.copy(updated = it)
                                "tagMatch" -> f.copy(tagMatch = it)
                                "pov" -> f.copy(pov = it)
                                "access" -> f.copy(access = it)
                                else -> f.copy(audience = it)
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(f.hideDropped, { f = f.copy(hideDropped = it) })
                        Text("隐藏停更")
                    }
                    Choice("分类", o.genres.keys.toList(), f.genre) { f = f.copy(genre = it, subgenre = null) }
                    Choice("子类", o.genres[f.genre].orEmpty(), f.subgenre) { f = f.copy(subgenre = it) }
                    Choice("最少字数", lengths.map(::amount), f.minWords?.let(::amount)) { n ->
                        f = f.copy(minWords = lengths.find { amount(it) == n })
                    }
                    Choice("最多字数", lengths.map(::amount), f.maxWords?.let(::amount)) { n ->
                        f = f.copy(maxWords = lengths.find { amount(it) == n })
                    }
                    if (!valid) Text("最少字数不能大于最多字数", color = MaterialTheme.colorScheme.error)
                    o.minimums.forEach { (param, values) ->
                        Choice("最低${labels[param]}", values.map(::amount),
                            f.minimum?.takeIf { it.param == param }?.value?.let(::amount)) { n ->
                            f = f.copy(minimum = values.find { amount(it) == n }?.let { Minimum(param, it) })
                        }
                    }
                    OutlinedTextField(search, { search = it }, label = { Text("搜索标签") }, singleLine = true)
                    Text("包含、排除各最多 10 个", style = MaterialTheme.typography.bodySmall)
                    Text(f.summary(), style = MaterialTheme.typography.bodySmall)
                }
                items(tags) { tag ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tag, Modifier.weight(1f))
                        val included = tag in f.tags
                        val excluded = tag in f.excludeTags
                        FilterChip(included, {
                            f = f.copy(tags = if (included) f.tags - tag else f.tags + tag, excludeTags = f.excludeTags - tag)
                        }, { Text("包含") }, enabled = included || f.tags.size < 10)
                        Spacer(Modifier.width(6.dp))
                        FilterChip(excluded, {
                            f = f.copy(excludeTags = if (excluded) f.excludeTags - tag else f.excludeTags + tag, tags = f.tags - tag)
                        }, { Text("排除") }, enabled = excluded || f.excludeTags.size < 10)
                    }
                }
            }
        },
        confirmButton = { Button({ apply(f.supported(o)) }, enabled = valid) { Text("应用") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}

@Composable
private fun Choice(title: String, values: List<String>, current: String?, change: (String?) -> Unit) {
    if (values.isEmpty()) return
    Strip {
        Text(title, style = MaterialTheme.typography.labelLarge)
        values.forEach { value ->
            FilterChip(current == value, { change(value.takeUnless { it == current }) }, { Text(labels[value] ?: value) })
        }
    }
}
