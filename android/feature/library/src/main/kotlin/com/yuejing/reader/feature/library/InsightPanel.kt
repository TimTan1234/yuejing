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
import kotlinx.coroutines.CancellationException

@Composable
internal fun InsightPanel(
    api: DiscoveryInsights, initialQuery: String, authorSearch: Boolean = false,
    onDismiss: () -> Unit, onSources: (String) -> Unit, onOpen: (InsightBook) -> Unit,
) {
    val revision by api.sessionRevision.collectAsState()
    val authorized = remember(revision) { api.connected }
    var query by rememberSaveable { mutableStateOf(initialQuery.take(100)) }
    var author by rememberSaveable { mutableStateOf(authorSearch) }
    var submitted by rememberSaveable { mutableStateOf(if (authorSearch) query else "") }
    var submittedAuthor by rememberSaveable { mutableStateOf(authorSearch) }
    fun submit() {
        submitted = query.trim()
        submittedAuthor = author
    }
    val searchSources = {
        onDismiss()
        onSources(query.trim())
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text("返回") }
                    Text("全平台搜书",
                        Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (authorized) TextButton(onClick = { api.disconnect() }) { Text("断开") }
                }
                if (api.serverHost == null || !authorized) {
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AccessForm(api)
                        OutlinedButton(onClick = searchSources, modifier = Modifier.fillMaxWidth()) {
                            Text("使用普通书源搜索")
                        }
                    }
                } else {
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
                        Text("跨起点、晋江、番茄等 11 家平台检索。选书后可查看资料、口碑和相似作品，并查找正文书源。",
                            Modifier.padding(vertical = 18.dp))
                    } else key(submitted, submittedAuthor) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                            Text("结果 · $submitted", Modifier.padding(vertical = 12.dp))
                            LoadInsights(api, "search", mapOf("query" to submitted,
                                "mode" to if (submittedAuthor) "author" else "q")) {
                                BookChoices(it.books, onOpen)
                            }
                        }
                    }
                    TextButton(onClick = searchSources) { Text("使用普通书源搜索") }
                }
            }
        }
    }
}

@Composable
private fun LoadInsights(
    api: DiscoveryInsights, action: String, args: Map<String, String>,
    content: @Composable (InsightResponse) -> Unit,
) {
    var response by remember { mutableStateOf<InsightResponse?>(null) }
    var error by remember { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(action, args, attempt) {
        error = ""
        try {
            response = api.load(action, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val problem = insightProblem(e)
            error = problem.message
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
private fun BookChoices(books: List<InsightBook>, select: (InsightBook) -> Unit) {
    if (books.isEmpty()) Text("暂无匹配作品")
    books.forEach { b ->
        HorizontalDivider()
        Row(Modifier.fillMaxWidth().clickable { select(b) }, verticalAlignment = Alignment.CenterVertically) {
            DetailCover(b.title, b.cover.ifBlank { null }, Modifier.padding(vertical = 8.dp).width(44.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(b.title, style = MaterialTheme.typography.titleMedium)
                Text(listOf(b.platform, b.author).filter(String::isNotBlank).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall)
            }
            Credit(b)
        }
    }
}

@Composable
internal fun Credit(b: InsightBook, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    TextButton(onClick = {
        runCatching { handler.openUri(b.url) }.onFailure {
            Toast.makeText(context, R.string.discovery_open_url_failed, Toast.LENGTH_SHORT).show()
        }
    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text("DaoSearch ↗", color = color, style = MaterialTheme.typography.labelSmall)
    }
}

internal data class InlineEdition(
    val profile: InsightBook? = null,
    val signals: ReviewSignals? = null,
    val similar: InsightResponse? = null,
    val failed: Boolean = false,
)

/** [seen] turns true once the section scrolls into view; reviews and similar books wait for it. */
@Composable
internal fun rememberEdition(
    api: DiscoveryInsights, source: String?, id: String?, prefetch: Boolean, paused: Boolean, seen: Boolean, attempt: Int,
): InlineEdition {
    val revision by api.sessionRevision.collectAsState()
    var edition by remember(revision, source, id) { mutableStateOf(InlineEdition()) }
    LaunchedEffect(revision, source, id, paused, seen, attempt) {
        if (paused || source == null || id == null || !api.connected) return@LaunchedEffect
        val args = mapOf("source" to source, "id" to id, "prefetch" to "true")
        suspend fun load(action: String, args: Map<String, String>): InsightResponse? = try {
            api.load(action, args)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            edition = edition.copy(failed = true)
            null
        }
        edition = edition.copy(failed = false)
        if (edition.profile == null) {
            if (prefetch) kotlinx.coroutines.delay(500)
            val profile = load("book", if (prefetch) args else args - "prefetch")?.book ?: return@LaunchedEffect
            edition = edition.copy(profile = profile)
        }
        if (!seen) return@LaunchedEffect
        if (edition.signals == null) {
            val reviews = load("reviews", args) ?: return@LaunchedEffect
            edition = edition.copy(signals = reviews.reviews)
        }
        if (edition.similar == null) {
            val similar = load("similar", args) ?: return@LaunchedEffect
            edition = edition.copy(similar = similar)
        }
    }
    return edition
}

@Composable
internal fun InlineReputation(
    edition: InlineEdition, known: Boolean, connected: Boolean,
    search: () -> Unit, retry: () -> Unit, select: (InsightBook) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val signals = edition.signals
    val profile = edition.profile
    val action: Pair<String, () -> Unit>? = when {
        !known -> "查看评分与相似作品 ›" to search
        !connected -> "连接后查看评分与相似作品 ›" to search
        edition.failed -> "重新加载 ›" to retry
        else -> null
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth().then(action?.let { Modifier.clickable(onClick = it.second) } ?: Modifier).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(if (known) "作品口碑" else "全平台搜书", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            action?.let { Text(it.first, color = colors.primary, style = MaterialTheme.typography.bodySmall) }
        }
        if (profile != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(buildList {
                    profile.score?.let { add("平台评分 $it / 10") }
                    profile.ratings?.let { add("${amount(it)} 人评分") }
                    if (isEmpty()) add("平台暂无评分")
                }.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Credit(profile)
            }
            listOf(
                listOfNotNull(profile.pace.ifBlank { null }, profile.listCount?.takeIf { it > 0 }?.let { "收录于 $it 个书单" })
                    .joinToString(" · "),
                profile.boards.joinToString("\n"),
                if (profile.aliases.isEmpty()) "" else "曾用名或别名：" + profile.aliases.joinToString("、"),
            ).filter(String::isNotBlank).forEach {
                Text(it, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            if (profile.editions.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("其他平台", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                profile.editions.forEach { other -> TextButton({ select(other) }) { Text(other.platform) } }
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
            BookChoices(result.books, select)
        }
    }
}

@Composable
internal fun AccessForm(api: DiscoveryInsights) {
    val revision by api.sessionRevision.collectAsState()
    var rejected by remember(revision) { mutableStateOf(api.rejected) }
    var password by remember { mutableStateOf("") }
    if (api.serverHost == null) {
        Text("当前版本未连接全平台搜索服务。你可以使用已启用的书源搜索书名或作者。")
    } else {
        Text("访问码由阅境服务管理员提供。普通书源搜索无需访问码。")
        Text("服务地址  ${api.serverHost}\n访问码加密保存在本机，请勿输入 DaoSearch API 密钥。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(password, { password = it.trim(); rejected = false },
            label = { Text("阅境访问码") }, isError = rejected,
            visualTransformation = PasswordVisualTransformation(), singleLine = true,
            modifier = Modifier.fillMaxWidth())
        if (rejected) Text(InsightProblem.ACCESS.message, color = MaterialTheme.colorScheme.error)
        Button(onClick = { if (api.connect(password)) password = "" else rejected = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = password.length >= 24 && !password.startsWith("ds_") &&
                password.all { it.code in 33..126 }) { Text("继续") }
    }
}
