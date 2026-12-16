package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yuejing.reader.core.data.*
import com.yuejing.reader.core.model.RankedBook
import kotlinx.coroutines.CancellationException

private data class Target(val source: String, val id: String)

@Composable
internal fun InsightPanel(
    api: DiscoveryInsights, initialQuery: String, initialBook: RankedBook? = null, authorSearch: Boolean = false,
    initialInsight: InsightBook? = null,
    onDismiss: () -> Unit, onSources: (String) -> Unit,
) {
    var authorized by remember { mutableStateOf(api.session.isNotEmpty()) }
    var password by remember { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf(initialQuery.take(100)) }
    var author by rememberSaveable { mutableStateOf(authorSearch) }
    var submitted by rememberSaveable { mutableStateOf(if (authorSearch) query else "") }
    var submittedAuthor by rememberSaveable { mutableStateOf(authorSearch) }
    val stack = remember { mutableStateListOf<Target>().apply {
        initialInsight?.let { add(Target(it.source, it.id)) }
        initialBook?.let { add(Target(it.platform.id, it.id)) }
    } }
    val current = stack.lastOrNull()
    fun back() {
        if (stack.size > (if (initialBook == null && initialInsight == null) 0 else 1)) stack.removeAt(stack.lastIndex) else onDismiss()
    }
    fun submit() {
        submitted = query.trim()
        submittedAuthor = author
    }
    val unauthorized = { api.session = ""; authorized = false; password = "" }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::back) { Text("返回") }
                    Text(if (current == null) "全平台搜书" else "作品口碑与推荐",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (authorized) TextButton(onClick = unauthorized) { Text("断开") }
                }
                if (api.serverHost == null) {
                    Text("未配置 HTTPS 目录服务。请先在构建配置中设置 catalogUrl。")
                    if (initialQuery.isNotBlank()) {
                        TextButton(onClick = { onDismiss(); onSources(initialQuery) }) {
                            Text("返回普通书源搜索")
                        }
                    }
                } else if (!authorized) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("连接阅境服务 · ${api.serverHost}", style = MaterialTheme.typography.headlineSmall)
                        Text("输入自建服务访问码，仅在本次应用进程内保留。请勿输入 DaoSearch API 密钥。", Modifier.padding(vertical = 12.dp))
                        OutlinedTextField(password, { password = it.trim() }, label = { Text("阅境访问码") },
                            visualTransformation = PasswordVisualTransformation(), singleLine = true,
                            modifier = Modifier.fillMaxWidth())
                        Button(onClick = { api.session = password; password = ""; authorized = true },
                            enabled = password.length >= 24 && !password.startsWith("ds_") &&
                                password.all { it.code in 33..126 }) { Text("继续") }
                    }
                } else if (current == null) {
                    Row {
                        FilterChip(!author, { author = false }, { Text("书名") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(author, { author = true }, { Text("作者") })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it.take(100) }, modifier = Modifier.weight(1f),
                            singleLine = true, label = { Text(if (author) "作者名" else "书名") },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { submit() }))
                        TextButton(onClick = ::submit, enabled = query.isNotBlank()) { Text("搜索") }
                    }
                    if (submitted.isEmpty()) {
                        Text("跨起点、晋江、番茄等 11 家平台检索。选书后可查看口碑和相似作品，或继续查找正文书源。",
                            Modifier.padding(vertical = 18.dp))
                    } else key(submitted, submittedAuthor) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            Text("结果 · $submitted", Modifier.padding(vertical = 12.dp))
                            LoadInsights(api, "search", mapOf("query" to submitted,
                                "mode" to if (submittedAuthor) "author" else "q"), unauthorized) {
                                BookChoices(it.books) { target -> stack.add(target) }
                            }
                        }
                    }
                } else key(current) {
                    val args = mapOf("source" to current.source, "id" to current.id)
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LoadInsights(api, "book", args, unauthorized) { data ->
                            val book = data.book
                            if (book == null) {
                                Text("该作品暂时没有可展示的资料")
                            } else {
                                Profile(book) { onDismiss(); onSources(book.title) }
                                var reviews by remember { mutableStateOf(false) }
                                var similar by remember { mutableStateOf(false) }
                                HorizontalDivider()
                                TextButton(onClick = { reviews = !reviews }) { Text(if (reviews) "收起口碑" else "分析读者口碑") }
                                if (reviews) LoadInsights(api, "reviews", args, unauthorized) { Signals(it.reviews) }
                                HorizontalDivider()
                                TextButton(onClick = { similar = !similar }) { Text(if (similar) "收起推荐" else "查看相似小说") }
                                if (similar) LoadInsights(api, "similar", args, unauthorized) {
                                    Text(it.reason, style = MaterialTheme.typography.labelLarge)
                                    BookChoices(it.books) { target -> stack.add(target) }
                                }
                                Spacer(Modifier.height(24.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadInsights(
    api: DiscoveryInsights, action: String, args: Map<String, String>, unauthorized: () -> Unit,
    content: @Composable (InsightResponse) -> Unit,
) {
    var response by remember { mutableStateOf<InsightResponse?>(null) }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    LaunchedEffect(action, args, attempt) {
        error = ""
        try {
            response = api.load(action, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = when ((e as? InsightFailure)?.status) {
                401 -> {
                    Toast.makeText(context, "访问码无效，请重新输入", Toast.LENGTH_SHORT).show()
                    unauthorized()
                    ""
                }
                0, 404 -> "阅境服务尚未配置或接口未启用"
                429 -> "服务繁忙或额度不足，请稍后再试"
                else -> "加载失败，请检查网络或服务状态"
            }
        }
    }
    val result = response
    when {
        result != null -> content(result)
        error.isNotEmpty() -> TextButton(onClick = { attempt++ }) { Text("$error · 重试") }
        else -> LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun BookChoices(books: List<InsightBook>, select: (Target) -> Unit) {
    if (books.isEmpty()) Text("暂无匹配作品")
    books.forEach { b ->
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable { select(Target(b.source, b.id)) }.padding(vertical = 14.dp)) {
                Text(b.title, style = MaterialTheme.typography.titleMedium)
                Text(listOf(b.platform, b.author).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
            }
            Credit(b)
        }
    }
}

@Composable
private fun Credit(b: InsightBook) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    TextButton(onClick = {
        runCatching { handler.openUri(b.url) }.onFailure {
            Toast.makeText(context, R.string.discovery_open_url_failed, Toast.LENGTH_SHORT).show()
        }
    }) { Text("DaoSearch ↗") }
}

@Composable
private fun Profile(b: InsightBook, find: () -> Unit) {
    Text(b.title, style = MaterialTheme.typography.headlineSmall)
    Text(listOf(b.author, b.platform, b.genre, b.status).filter(String::isNotBlank).joinToString(" · "))
    Text(buildList {
        add(b.score?.let { "平台评分 $it / 10" } ?: "平台暂无评分")
        b.ratings?.let { add("${it}人评分") }
        b.words?.let { add("${it}字") }
        b.chapters?.let { add("${it}章") }
    }.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium)
    if (b.tags.isNotEmpty()) Text(b.tags.joinToString("  ") { "#$it" }, color = MaterialTheme.colorScheme.primary)
    if (b.chapter.isNotBlank()) Text("最近收录 · ${b.chapter}", style = MaterialTheme.typography.bodySmall)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = find) { Text("查找正文书源") }
        Credit(b)
    }
    if (b.intro.isNotBlank()) {
        var expanded by remember { mutableStateOf(false) }
        Text(b.intro, maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "收起简介" else "展开简介") }
    }
}

@Composable
private fun Signals(r: ReviewSignals?) {
    if (r == null || r.sample == 0) {
        Text("暂无可分析的中文评论")
        return
    }
    Text("热门评论样本 · ${r.sample} 条", style = MaterialTheme.typography.titleMedium)
    Text("含肯定词 ${r.positive}   含批评词 ${r.negative}   两者都有 ${r.mixed}   未识别 ${r.other}")
    r.topics.forEach { (topic, n) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(topic, Modifier.width(54.dp))
            LinearProgressIndicator(progress = { n.toFloat() / r.sample }, modifier = Modifier.weight(1f))
            Text("$n 条", Modifier.padding(start = 10.dp))
        }
    }
    Text("按热评关键词统计，每条可涉及多个话题。可能误判反讽和否定，仅反映样本，不代表全体读者。",
        style = MaterialTheme.typography.bodySmall)
}

internal data class InlineEdition(
    val profile: InsightBook? = null,
    val signals: ReviewSignals? = null,
    val similar: InsightResponse? = null,
    val failed: Boolean = false,
)

@Composable
internal fun rememberEdition(api: DiscoveryInsights, book: RankedBook?, paused: Boolean): InlineEdition {
    val revision by api.sessionRevision.collectAsState()
    val id = book?.compositeId
    var edition by remember(revision, id) { mutableStateOf(InlineEdition()) }
    LaunchedEffect(revision, id, paused) {
        if (paused || book == null || api.session.isBlank()) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        val args = mapOf("source" to book.platform.id, "id" to book.id)
        suspend fun load(action: String): InsightResponse? = try {
            api.load(action, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is InsightFailure && e.status == 401 && revision == api.sessionRevision.value) api.session = ""
            edition = edition.copy(failed = true)
            null
        }
        val profile = load("book")?.book ?: return@LaunchedEffect
        edition = InlineEdition(profile)
        val signals = load("reviews") ?: return@LaunchedEffect
        edition = edition.copy(signals = signals.reviews)
        val similar = load("similar") ?: return@LaunchedEffect
        edition = edition.copy(similar = similar)
    }
    return edition
}

@Composable
internal fun InlineReputation(edition: InlineEdition, ranked: Boolean, open: () -> Unit, select: (InsightBook) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val signals = edition.signals
    val profile = edition.profile
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (ranked) "作品口碑" else "全平台搜书", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(when {
                edition.failed -> "重新加载 ›"
                profile == null -> "查看评分与相似作品 ›"
                else -> "更多 ›"
            }, color = colors.primary, style = MaterialTheme.typography.bodySmall)
        }
        if (profile != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(buildList {
                    profile.score?.let { add("平台评分 $it / 10") }
                    profile.ratings?.let { add("${it} 人评分") }
                    if (isEmpty()) add("平台暂无评分")
                }.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Credit(profile)
            }
        }
        if (signals != null && signals.sample > 0) {
            Column(Modifier.fillMaxWidth().background(colors.surfaceVariant.copy(alpha = 0.45f),
                androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("热门评论样本 · ${signals.sample} 条", style = MaterialTheme.typography.labelLarge)
                if (signals.sample >= 5) {
                    Text("含肯定词 ${signals.positive}   含批评词 ${signals.negative}   两者都有 ${signals.mixed}",
                        style = MaterialTheme.typography.bodySmall)
                    if (signals.topics.isNotEmpty()) Text(signals.topics.entries.joinToString("   ") { "${it.key} ${it.value}" },
                        style = MaterialTheme.typography.bodyMedium)
                }
                Text(if (signals.sample < 5) "样本较少，暂不归纳" else "按关键词统计，可能误判语义，仅供参考",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        edition.similar?.takeIf { it.books.isNotEmpty() }?.let { result ->
            Text(result.reason.ifBlank { "相似作品" }, Modifier.padding(vertical = 12.dp),
                style = MaterialTheme.typography.titleMedium)
            BookChoices(result.books.take(4)) { target ->
                select(result.books.first { it.source == target.source && it.id == target.id })
            }
        }
    }
}
