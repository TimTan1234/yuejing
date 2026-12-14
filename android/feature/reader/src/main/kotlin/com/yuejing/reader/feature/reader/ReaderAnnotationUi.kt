package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.designsystem.component.YueJingDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.model.Bookmark
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.readerengine.SearchHit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 长按选字后的浮动工具条：4 色圆点 + 写想法 + 复制 + 搜索。
 */
@Composable
internal fun SelectionFloatingToolbar(
    bounds: SelectionAnchorBounds,
    colors: ReaderPanelColors,
    onSelectColor: (String) -> Unit,
    onWriteNote: () -> Unit,
    onCopy: () -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val toolbarHeightPx = with(density) { 48.dp.toPx() }
        val marginPx = with(density) { 12.dp.toPx() }
        val topSafePx = with(density) { 56.dp.toPx() }

        val showAbove = bounds.topPx - toolbarHeightPx - marginPx >= topSafePx
        val yPx = if (showAbove) {
            (bounds.topPx - toolbarHeightPx - marginPx).coerceAtLeast(topSafePx)
        } else {
            (bounds.bottomPx + marginPx * 2.2f).coerceAtMost(screenHeightPx - toolbarHeightPx - marginPx * 2f)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, yPx.roundToInt()) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Surface(
                color = colors.background,
                shape = RoundedCornerShape(24.dp),
                shadowElevation = 8.dp,
                tonalElevation = 4.dp,
                modifier = Modifier.border(0.5.dp, colors.divider, RoundedCornerShape(24.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (hex in HighlightColors.ALL) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(HighlightColors.parseArgb(hex)))
                                .border(0.5.dp, colors.divider, CircleShape)
                                .clickable { onSelectColor(hex) },
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .height(18.dp)
                            .background(colors.divider),
                    )

                    ToolbarTextAction(
                        label = stringResource(R.string.reader_selection_note),
                        color = colors.text,
                        onClick = onWriteNote,
                    )
                    ToolbarTextAction(
                        label = stringResource(R.string.reader_selection_copy),
                        color = colors.text,
                        onClick = onCopy,
                    )
                    ToolbarTextAction(
                        label = stringResource(R.string.reader_selection_search),
                        color = colors.text,
                        onClick = onSearch,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarTextAction(
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodySmall,
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
    )
}

/**
 * 点击划线或点「写想法」弹出的底部卡片。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HighlightEditorBottomSheet(
    highlight: HighlightNote,
    colors: ReaderPanelColors,
    onDismiss: () -> Unit,
    onChangeColor: (String) -> Unit,
    onSaveNote: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var noteDraft by remember(highlight.id, highlight.noteContent) {
        mutableStateOf(highlight.noteContent.orEmpty())
    }
    val barColor = Color(HighlightColors.parseArgb(highlight.colorHex))

    ModalBottomSheet(
        onDismissRequest = {
            if (noteDraft != highlight.noteContent.orEmpty()) {
                onSaveNote(noteDraft)
            }
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        ModalBottomSheetSystemBarsEffect(sheetBackground = colors.background)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 原文摘录（最多 3 行）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(48.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = highlight.selectedText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            // 想法编辑框
            OutlinedTextField(
                value = noteDraft,
                onValueChange = { noteDraft = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.reader_highlight_note_placeholder),
                        color = colors.secondaryText.copy(alpha = 0.7f),
                    )
                },
                minLines = 2,
                maxLines = 5,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.text,
                    unfocusedTextColor = colors.text,
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.divider,
                    cursorColor = colors.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            // 底部行：4 色圆点 + 删除划线 + 保存
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (hex in HighlightColors.ALL) {
                        val selected = hex.equals(highlight.colorHex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(HighlightColors.parseArgb(hex)))
                                .border(
                                    width = if (selected) 2.dp else 0.5.dp,
                                    color = if (selected) colors.text else colors.divider,
                                    shape = CircleShape,
                                )
                                .clickable { onChangeColor(hex) },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDelete) {
                        Text(
                            text = stringResource(R.string.reader_highlight_delete),
                            color = colors.accent,
                        )
                    }
                    TextButton(
                        onClick = {
                            onSaveNote(noteDraft)
                            onDismiss()
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.reader_highlight_save_note),
                            color = colors.text,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * 三页签目录面板：「目录 | 书签 | 笔记」。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReaderCatalogBottomSheet(
    bookTitle: String,
    chapters: List<Chapter>,
    currentChapterIndex: Int,
    bookmarks: List<Bookmark>,
    highlights: List<HighlightNote>,
    colors: ReaderPanelColors,
    onDismiss: () -> Unit,
    onSelectChapter: (Int) -> Unit,
    onJumpToBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
    onJumpToHighlight: (HighlightNote) -> Unit,
    onDeleteHighlight: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    var highlightPendingDelete by remember { mutableStateOf<HighlightNote?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        ModalBottomSheetSystemBarsEffect(sheetBackground = colors.background)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
        ) {
            // 书名
            Text(
                text = bookTitle,
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )

            // 三页签栏：目录 | 书签 | 笔记
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                val tabs = listOf(
                    stringResource(R.string.reader_tab_toc),
                    stringResource(R.string.reader_tab_bookmarks),
                    stringResource(R.string.reader_tab_notes),
                )
                tabs.forEachIndexed { idx, label ->
                    val isSelected = selectedTab == idx
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { selectedTab = idx }
                            .padding(top = 10.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) colors.accent else colors.secondaryText,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .width(28.dp)
                                .height(2.dp)
                                .background(if (isSelected) colors.accent else Color.Transparent),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            when (selectedTab) {
                0 -> CatalogTocTab(
                    chapters = chapters,
                    currentChapterIndex = currentChapterIndex,
                    colors = colors,
                    onSelectChapter = onSelectChapter,
                )

                1 -> CatalogBookmarksTab(
                    bookmarks = bookmarks,
                    colors = colors,
                    onJumpToBookmark = onJumpToBookmark,
                    onDeleteBookmark = onDeleteBookmark,
                )

                else -> CatalogNotesTab(
                    highlights = highlights,
                    colors = colors,
                    onJumpToHighlight = onJumpToHighlight,
                    onRequestDelete = { highlightPendingDelete = it },
                )
            }
        }
    }

    highlightPendingDelete?.let { target ->
        YueJingDialog(
            onDismissRequest = { highlightPendingDelete = null },
            containerColor = colors.background,
            title = {
                Text(
                    text = stringResource(R.string.reader_highlight_delete_confirm_title),
                    color = colors.text,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.reader_highlight_delete_confirm_message),
                    color = colors.secondaryText,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteHighlight(target.id)
                        highlightPendingDelete = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.reader_delete),
                        color = colors.accent,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { highlightPendingDelete = null }) {
                    Text(
                        text = stringResource(R.string.reader_fonts_delete_cancel),
                        color = colors.secondaryText,
                    )
                }
            },
        )
    }
}

@Composable
private fun CatalogTocTab(
    chapters: List<Chapter>,
    currentChapterIndex: Int,
    colors: ReaderPanelColors,
    onSelectChapter: (Int) -> Unit,
) {
    var reversed by remember { mutableStateOf(false) }
    val rows = remember(chapters, reversed) { catalogRows(chapters, reversed) }
    val currentRowIndex = remember(rows, currentChapterIndex) {
        rows.indexOfFirst { it is CatalogTocRow.ChapterRow && it.chapter.index == currentChapterIndex }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val target = (currentRowIndex - 2).coerceAtLeast(0)
    LaunchedEffect(currentRowIndex, rows.size, reversed) {
        if (rows.isNotEmpty()) listState.scrollToItem(target)
    }

    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.reader_chapter_count, chapters.size),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
        if (currentRowIndex >= 0) {
            TextButton(onClick = { scope.launch { listState.animateScrollToItem(target) } }) {
                Text(stringResource(R.string.reader_locate_chapter), color = colors.accent)
            }
        }
        TextButton(onClick = { reversed = !reversed }) {
            Text(
                stringResource(if (reversed) R.string.reader_ascending else R.string.reader_descending),
                color = colors.text,
            )
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        itemsIndexed(
            items = rows,
            key = { idx, row ->
                when (row) {
                    is CatalogTocRow.VolumeHeader -> "vol-$idx-${row.title}"
                    is CatalogTocRow.ChapterRow -> "ch-${row.chapter.index}"
                }
            },
        ) { _, row ->
            when (row) {
                is CatalogTocRow.VolumeHeader -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.surfaceElevated)
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        Text(
                            text = row.title,
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent,
                        )
                    }
                }

                is CatalogTocRow.ChapterRow -> {
                    val isCurrent = row.chapter.index == currentChapterIndex
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectChapter(row.chapter.index) }
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                    ) {
                        Text(
                            text = row.chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isCurrent) colors.accent else colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = colors.divider,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CatalogBookmarksTab(
    bookmarks: List<Bookmark>,
    colors: ReaderPanelColors,
    onJumpToBookmark: (Bookmark) -> Unit,
    onDeleteBookmark: (String) -> Unit,
) {
    if (bookmarks.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.reader_bookmarks_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
            )
        }
        return
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(items = bookmarks, key = { it.id }) { bm ->
            val dismissState = rememberSwipeToDismissBoxState(
                confirmValueChange = { value ->
                    if (value == SwipeToDismissBoxValue.EndToStart) {
                        onDeleteBookmark(bm.id)
                        true
                    } else {
                        false
                    }
                },
            )
            SwipeToDismissBox(
                state = dismissState,
                enableDismissFromStartToEnd = false,
                backgroundContent = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(colors.accent)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.reader_delete),
                            tint = Color.White,
                        )
                    }
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.background)
                        .clickable { onJumpToBookmark(bm) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = bm.chapterTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (bm.excerpt.isNotBlank()) {
                        Text(
                            text = bm.excerpt,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = dateFormatter.format(Date(bm.createdAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText.copy(alpha = 0.7f),
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.divider,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CatalogNotesTab(
    highlights: List<HighlightNote>,
    colors: ReaderPanelColors,
    onJumpToHighlight: (HighlightNote) -> Unit,
    onRequestDelete: (HighlightNote) -> Unit,
) {
    if (highlights.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.reader_notes_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        items(items = highlights, key = { it.id }) { h ->
            val barColor = Color(HighlightColors.parseArgb(h.colorHex))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = { onJumpToHighlight(h) },
                        onLongClick = { onRequestDelete(h) },
                    )
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(barColor),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = h.chapterTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = h.selectedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.text,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val note = h.noteContent
                    if (!note.isNullOrBlank()) {
                        Surface(
                            color = colors.surfaceElevated,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.text,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = colors.divider,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
    }
}

/**
 * 书内全文搜索全屏覆盖层。
 */
@Composable
internal fun BookSearchOverlay(
    query: String,
    results: List<SearchHit>,
    chapters: List<Chapter>,
    isSearching: Boolean,
    limitReached: Boolean,
    cachedChaptersOnly: Boolean = false,
    listState: LazyListState,
    colors: ReaderPanelColors,
    onQueryChange: (String) -> Unit,
    onBack: () -> Unit,
    onSelectHit: (SearchHit) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (query.isEmpty()) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    val chapterTitleByIndex = remember(chapters) {
        chapters.associate { it.index to it.title }
    }

    Surface(
        color = colors.background,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 顶部搜索栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.reader_back),
                        tint = colors.text,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(colors.surfaceElevated)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = colors.secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.reader_search_placeholder),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.secondaryText,
                                )
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = onQueryChange,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.text),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester),
                            )
                        }
                        if (query.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                tint = colors.secondaryText,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable { onQueryChange("") },
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
            }

            if (isSearching) {
                LinearProgressIndicator(
                    color = colors.accent,
                    trackColor = colors.divider,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
            }

            if (cachedChaptersOnly) {
                Text(
                    text = stringResource(R.string.reader_search_cached_only),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceElevated)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }

            if (limitReached) {
                Text(
                    text = stringResource(R.string.reader_search_limit_reached),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceElevated)
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                )
            } else if (results.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.reader_search_count, results.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.secondaryText,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }

            if (query.isNotBlank() && !isSearching && results.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.reader_search_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.secondaryText,
                    )
                }
            } else {
                val matchLen = query.trim().length
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(
                        items = results,
                        key = { idx, hit -> "${hit.chapterIndex}-${hit.rawStart}-$idx" },
                    ) { _, hit ->
                        val chTitle = chapterTitleByIndex[hit.chapterIndex].orEmpty()
                        val annotated = remember(hit.snippet, hit.matchStartInSnippet, matchLen, colors.accent) {
                            buildAnnotatedString {
                                val start = hit.matchStartInSnippet.coerceIn(0, hit.snippet.length)
                                val end = (start + matchLen).coerceIn(start, hit.snippet.length)
                                append(hit.snippet.substring(0, start))
                                withStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.Bold)) {
                                    append(hit.snippet.substring(start, end))
                                }
                                append(hit.snippet.substring(end))
                            }
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectHit(hit) }
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = chTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = annotated,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.text,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = colors.divider,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 修正 Material3 ModalBottomSheet 独立 DialogWindow 在阅读器夜间配色下
 * 仍使用黑色系统栏图标的问题：仅针对弹窗自身的 DialogWindow 按实际背景亮度设置，
 * 避免每帧重复设置且不与主 Activity 窗口控制器竞争，关闭后恢复弹窗原状态。
 */
@Composable
internal fun ModalBottomSheetSystemBarsEffect(
    sheetBackground: Color,
) {
    val view = LocalView.current
    val sheetIsLight = sheetBackground.luminance() > 0.5f
    val dialogWindow = (view.parent as? DialogWindowProvider)?.window

    DisposableEffect(dialogWindow, view, sheetIsLight) {
        val window = dialogWindow ?: return@DisposableEffect onDispose {}
        val controller = WindowCompat.getInsetsController(window, view)
        val prevLightStatus = controller.isAppearanceLightStatusBars
        val prevLightNav = controller.isAppearanceLightNavigationBars

        controller.isAppearanceLightStatusBars = sheetIsLight
        controller.isAppearanceLightNavigationBars = sheetIsLight

        onDispose {
            controller.isAppearanceLightStatusBars = prevLightStatus
            controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }
}
