package com.yuejing.reader.feature.library

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.yuejing.reader.core.designsystem.component.YueJingBadgeTone
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingStatusBadge
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuejing.reader.core.data.SourceDebugEvent
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.source.BookDetail
import com.yuejing.reader.core.source.SearchResult
import com.yuejing.reader.core.source.TocChapter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceDebugPage(
    state: SourceDebugUiState,
    onBack: () -> Unit,
    onKeywordChange: (String) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    var elapsedSec by remember(state.sourceId) { mutableLongStateOf(0L) }
    var logsExpanded by remember(state.sourceId) { mutableStateOf(false) }

    LaunchedEffect(state.isRunning, state.sourceId) {
        if (!state.isRunning) return@LaunchedEffect
        val startedAt = System.currentTimeMillis()
        elapsedSec = 0L
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
            delay(500L)
        }
    }

    val logLines = remember(state.events) {
        state.events.filterIsInstance<SourceDebugEvent.Log>().map { it.message }
    }
    val stageEvents = remember(state.events) {
        state.events.filterNot { it is SourceDebugEvent.Log }
    }
    val hasFailed = remember(stageEvents) { stageEvents.any { it is SourceDebugEvent.Failed } }
    val isFinished = remember(stageEvents) { stageEvents.any { it is SourceDebugEvent.Finished } }
    val currentStageLabel = when {
        stageEvents.any { it is SourceDebugEvent.Content } -> stringResource(R.string.library_source_step_content)
        stageEvents.any { it is SourceDebugEvent.Toc } -> stringResource(R.string.library_source_step_toc)
        stageEvents.any { it is SourceDebugEvent.Detail } -> stringResource(R.string.library_source_step_detail)
        stageEvents.any { it is SourceDebugEvent.Searched } -> stringResource(R.string.library_source_step_search)
        else -> stringResource(R.string.library_source_step_prepare)
    }

    DisposableEffect(state.sourceId) {
        onDispose {
            onStop()
        }
    }

    YueJingSubPageScaffold(modifier) {
        YueJingTopBar(
            onBack = {
                onStop()
                onBack()
            },
            title = state.sourceName,
        )

        if (state.isRunning) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
        }

        // 关键字输入与开始/停止按钮
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = state.keyword,
                    onValueChange = onKeywordChange,
                    label = { Text(stringResource(R.string.library_debug_keyword_label)) },
                    singleLine = true,
                    enabled = !state.isRunning,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            if (!state.isRunning && state.keyword.isNotBlank()) {
                                onStart()
                            }
                        },
                    ),
                    modifier = Modifier.weight(1f),
                )
                if (state.isRunning) {
                    OutlinedButton(onClick = onStop) {
                        Text(text = stringResource(R.string.library_debug_stop))
                    }
                } else {
                    Button(
                        enabled = state.keyword.isNotBlank(),
                        onClick = {
                            focusManager.clearFocus()
                            onStart()
                        },
                    ) {
                        Text(text = stringResource(R.string.library_debug_start))
                    }
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        if (state.isRunning || state.events.isNotEmpty()) {
            val statusText = when {
                state.isRunning -> stringResource(R.string.library_debug_stage_running, currentStageLabel, elapsedSec)
                hasFailed -> stringResource(R.string.library_debug_stage_failed, elapsedSec)
                isFinished -> stringResource(R.string.library_debug_stage_done, elapsedSec)
                else -> stringResource(R.string.library_debug_stage_done, elapsedSec)
            }
            val badgeTone = when {
                state.isRunning -> YueJingBadgeTone.Accent
                hasFailed -> YueJingBadgeTone.Error
                else -> YueJingBadgeTone.Success
            }
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    YueJingStatusBadge(text = statusText, tone = badgeTone)
                    if (state.events.isNotEmpty()) {
                        val copiedMsg = stringResource(R.string.library_debug_summary_copied)
                        TextButton(
                            onClick = {
                                val summary = buildDebugSummaryText(
                                    sourceName = state.sourceName,
                                    keyword = state.keyword,
                                    isRunning = state.isRunning,
                                    elapsedSec = elapsedSec,
                                    events = state.events,
                                )
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("source_debug_summary", summary))
                                Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.heightIn(min = 40.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.library_debug_copy_summary),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
        }

        if (state.events.isEmpty() && !state.isRunning) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                YueJingEmptyState(title = stringResource(R.string.library_debug_empty_hint))
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(
                    items = stageEvents,
                    key = { index, _ -> "stage_$index" },
                ) { _, event ->
                    when (event) {
                        is SourceDebugEvent.Log -> Unit
                        is SourceDebugEvent.Searched -> DebugSearchedCard(results = event.results)
                        is SourceDebugEvent.Detail -> DebugDetailCard(detail = event.detail)
                        is SourceDebugEvent.Toc -> DebugTocCard(total = event.total, preview = event.preview)
                        is SourceDebugEvent.Content -> DebugContentCard(
                            chapterTitle = event.chapterTitle,
                            text = event.text,
                        )
                        is SourceDebugEvent.Failed -> DebugFailedCard(
                            step = event.step,
                            message = event.message,
                        )
                        SourceDebugEvent.Finished -> DebugFinishedBanner()
                    }
                }

                if (logLines.isNotEmpty()) {
                    item(key = "technical_logs") {
                        Surface(
                            color = MaterialTheme.colorScheme.surface,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { logsExpanded = !logsExpanded }
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_debug_logs_title, logLines.size),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = stringResource(
                                            if (logsExpanded) R.string.library_debug_collapse else R.string.library_debug_expand,
                                        ),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (logsExpanded) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = YueJingThemeTokens.extendedColors.divider,
                                    )
                                    SelectionContainer {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            logLines.forEach { line ->
                                                DebugLogItem(message = line)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 仅从结构化调试事件拼出可安全分享的中文摘要（阶段、耗时、计数与结果状态），
 * 不包含原始 URL、请求头、Cookie、规则原文或异常详情。
 */
internal fun buildDebugSummaryText(
    sourceName: String,
    keyword: String,
    isRunning: Boolean,
    elapsedSec: Long,
    events: List<SourceDebugEvent>,
): String {
    val searched = events.filterIsInstance<SourceDebugEvent.Searched>().lastOrNull()
    val detail = events.filterIsInstance<SourceDebugEvent.Detail>().lastOrNull()
    val toc = events.filterIsInstance<SourceDebugEvent.Toc>().lastOrNull()
    val content = events.filterIsInstance<SourceDebugEvent.Content>().lastOrNull()
    val failed = events.filterIsInstance<SourceDebugEvent.Failed>().lastOrNull()
    val finished = events.any { it is SourceDebugEvent.Finished }

    val status = when {
        isRunning -> "执行中"
        failed != null -> "失败（${failed.step}）"
        finished -> "已完成"
        else -> "已停止"
    }

    return buildString {
        appendLine("书源：$sourceName")
        appendLine("关键词：$keyword")
        appendLine("状态：$status")
        appendLine("耗时：${elapsedSec}s")
        searched?.let { appendLine("搜索结果：${it.results.size} 条") }
        detail?.let { appendLine("详情解析：成功（${it.detail.name}）") }
        toc?.let { appendLine("目录章节：${it.total} 章") }
        content?.let { appendLine("正文长度：${it.text.length} 字") }
        failed?.let { appendLine("失败阶段：${it.step}") }
    }.trimEnd()
}

@Composable
private fun DebugLogItem(message: String) {
    Text(
        text = message,
        fontFamily = FontFamily.Monospace,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DebugSearchedCard(results: List<SearchResult>) {
    val preview = remember(results) { results.take(5) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.library_debug_searched_title, results.size),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (preview.isEmpty()) {
                Text(
                    text = stringResource(R.string.library_debug_searched_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                preview.forEachIndexed { index, item ->
                    if (index > 0) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = YueJingThemeTokens.extendedColors.divider,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val authorText = item.author.ifBlank {
                            stringResource(R.string.library_debug_author_unknown)
                        }
                        val lastChapter = item.lastChapter?.trim()?.takeIf { it.isNotEmpty() }
                        val meta = if (lastChapter != null) "$authorText · $lastChapter" else authorText
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugDetailCard(detail: BookDetail) {
    val coverUrl = detail.coverUrl?.trim()?.takeIf { it.isNotEmpty() }
    val intro = detail.intro?.trim()?.takeIf { it.isNotEmpty() }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = stringResource(R.string.library_debug_detail_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (coverUrl != null) {
                    AsyncImage(
                        model = coverUrl,
                        contentDescription = detail.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(64.dp)
                            .aspectRatio(3f / 4f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = detail.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = detail.author.ifBlank {
                            stringResource(R.string.library_debug_author_unknown)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (intro != null) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = intro,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DebugTocCard(
    total: Int,
    preview: List<TocChapter>,
) {
    val shown = remember(preview) { preview.take(20) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.library_debug_toc_title, total),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            shown.forEach { chapter ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (chapter.isVolume) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.library_debug_toc_volume_tag),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    Text(
                        text = chapter.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun DebugContentCard(
    chapterTitle: String,
    text: String,
) {
    var expanded by remember(chapterTitle, text) { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(R.string.library_debug_content_title, chapterTitle),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 8,
                overflow = TextOverflow.Ellipsis,
            )
            TextButton(
                onClick = { expanded = !expanded },
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            ) {
                Text(
                    text = stringResource(
                        if (expanded) {
                            R.string.library_debug_content_collapse
                        } else {
                            R.string.library_debug_content_expand
                        },
                    ),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun DebugFailedCard(
    step: String,
    message: String,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.library_debug_failed_title, step),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun DebugFinishedBanner() {
    Text(
        text = stringResource(R.string.library_debug_finished),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 4.dp),
    )
}
