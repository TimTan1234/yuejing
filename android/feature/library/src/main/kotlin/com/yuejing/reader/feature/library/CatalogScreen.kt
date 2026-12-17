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
import coil.compose.AsyncImage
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

private fun words(n: Number) = if (n.toLong() % 10000 == 0L) "${n.toLong() / 10000}万" else n.toString()

/** Each active condition with the filters that remain once it is removed. */
internal fun CatalogFilters.conditions(): List<Pair<String, CatalogFilters>> = listOfNotNull(
    status?.let { (labels[it] ?: it) to copy(status = null) },
    genre?.let { it to copy(genre = null, subgenre = null) },
    subgenre?.let { it to copy(subgenre = null) },
    minWords?.let { "${words(it)}字以上" to copy(minWords = null) },
    maxWords?.let { "${words(it)}字以下" to copy(maxWords = null) },
    updated?.let { (labels[it] ?: it) to copy(updated = null) },
    ("隐藏停更" to copy(hideDropped = false)).takeIf { hideDropped },
    audience?.let { (labels[it] ?: it) to copy(audience = null) },
    pov?.let { it to copy(pov = null) },
    access?.let { (labels[it] ?: it) to copy(access = null) },
    minimum?.let { "${labels[it.param]} ≥ ${it.value.toString().removeSuffix(".0")}" to copy(minimum = null) },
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
internal fun CatalogScreen(vm: DiscoveryViewModel, onSources: (String) -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val api = vm.insights
    val revision by api.sessionRevision.collectAsState()
    val state = vm.catalog
    remember(revision) { state.useSession(revision) }
    var query by state::query
    var error by remember(revision, query.source) { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    fun notify(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    var saved by remember { mutableStateOf(api.savedQueries()) }
    var history by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    fun save(list: List<CatalogQuery>) {
        if (api.saveQueries(list)) saved = list else notify("保存失败")
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().padding(horizontal = 14.dp)) {
        Strip {
            TextButton(back) { Text("返回") }
            Text("找书", style = MaterialTheme.typography.titleLarge)
            if (state.options != null) {
                TextButton({
                    save((listOf(query) + saved).distinct().take(20))
                    if (query in saved) notify("已保存")
                }) { Text("保存条件") }
                if (saved.isNotEmpty()) TextButton({ history = true }) { Text("已保存") }
            }
        }
        if (!api.connected) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AccessForm(api)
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
        Strip {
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
            CatalogResults(vm, state.results, query, o, { query = query.copy(sort = it) }, onSources)
        }
    }
}

internal fun InsightResponse.hasNext(page: Int) = page < last

@Composable
private fun CatalogResults(vm: DiscoveryViewModel, results: CatalogResultsState, query: CatalogQuery, o: CatalogOptions,
                           sort: (String) -> Unit, onSources: (String) -> Unit) {
    val shelf by vm.catalogShelf.collectAsState(emptySet<String>() to emptySet<Pair<String, String>>())
    var selected by remember { mutableStateOf<InsightBook?>(null) }
    selected?.let { InsightPanel(vm.insights, it.title, initialInsight = it, onDismiss = { selected = null }, onSources = onSources) }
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
            val response = vm.insights.catalog(query.copy(page = page))
            ensureActive()
            results.add(page, response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = insightProblem(e).message
        }
        loading = false
    }
    Strip {
        result?.total?.let { Text("约 $it 本") }
        o.sorts.forEach { id ->
            FilterChip((query.sort ?: o.defaultSort) == id, { sort(id) }, { Text(o.sortLabels[id] ?: labels[id] ?: id) })
        }
    }
    LazyColumn(state = results.list) {
        items(books, key = { it.id }) { b ->
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().clickable { selected = b }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (b.cover.startsWith("https://daosearch.io/img/cover/"))
                    AsyncImage(b.cover, null, Modifier.size(56.dp, 80.dp))
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(b.title, style = MaterialTheme.typography.titleMedium)
                    Text(listOfNotNull(b.author, b.genre, b.status, b.words?.let { "${words(it)}字" })
                        .filter(String::isNotBlank).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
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
                    if (page == 1 && result?.manual == false) LaunchedEffect(Unit) { page = 2 }
                    else TextButton({ loading = true; page++ }, Modifier.fillMaxWidth()) {
                        Text(if (result?.manual == true) "接近或超过按页额度 · 加载更多" else "加载更多")
                    }
                }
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
                    Choice("最少字数", lengths.map(::words), f.minWords?.let(::words)) { n ->
                        f = f.copy(minWords = lengths.find { words(it) == n })
                    }
                    Choice("最多字数", lengths.map(::words), f.maxWords?.let(::words)) { n ->
                        f = f.copy(maxWords = lengths.find { words(it) == n })
                    }
                    if (!valid) Text("最少字数不能大于最多字数", color = MaterialTheme.colorScheme.error)
                    o.minimums.forEach { (param, values) ->
                        Choice("最低${labels[param]}", values.map { it.toString().removeSuffix(".0") },
                            f.minimum?.takeIf { it.param == param }?.value?.toString()?.removeSuffix(".0")) { n ->
                            f = f.copy(minimum = n?.let { Minimum(param, it.toDouble()) })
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
