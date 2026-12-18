package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingLazyListFastScroller
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.yuejing.reader.core.model.catalogInfo
import com.yuejing.reader.core.model.HighlightNote
import com.yuejing.reader.core.readerengine.SearchHit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun highlightColorName(hex: String): String = when (hex.uppercase(Locale.US)) {
    HighlightColors.YELLOW -> stringResource(R.string.reader_highlight_color_yellow)
    HighlightColors.RED -> stringResource(R.string.reader_highlight_color_red)
    HighlightColors.GREEN -> stringResource(R.string.reader_highlight_color_green)
    HighlightColors.BLUE -> stringResource(R.string.reader_highlight_color_blue)
    else -> stringResource(R.string.reader_highlight_color_yellow)
}

/**
 * 长按选字后的浮动工具条：4 色圆点（各自 48dp 热区 + 中文色名）+ 写想法 + 复制 + 搜索。
 * 基于实测工具条高度定位，确保首行与末行均不出屏。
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
    var measuredHeightPx by remember { mutableIntStateOf(0) }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val compactWidth = maxWidth < 380.dp
        val fallbackHeightPx = with(density) { (if (compactWidth) 104.dp else 56.dp).toPx() }
        val toolbarHeightPx = if (measuredHeightPx > 0) measuredHeightPx.toFloat() else fallbackHeightPx
        val marginPx = with(density) { 12.dp.toPx() }
        val topSafePx = with(density) { 56.dp.toPx() }
        val bottomSafePx = with(density) { 24.dp.toPx() }

        val showAbove = bounds.topPx - toolbarHeightPx - marginPx >= topSafePx
        val maxY = (screenHeightPx - toolbarHeightPx - bottomSafePx).coerceAtLeast(topSafePx)
        val yPx = if (showAbove) {
            (bounds.topPx - toolbarHeightPx - marginPx).coerceIn(topSafePx, maxY)
        } else {
            (bounds.bottomPx + marginPx * 1.5f).coerceIn(topSafePx, maxY)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, yPx.roundToInt()) }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Surface(
                color = colors.background,
                shape = RoundedCornerShape(16.dp),
                shadowElevation = 6.dp,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .border(0.5.dp, colors.divider, RoundedCornerShape(16.dp))
                    .onSizeChanged { size ->
                        if (size.height > 0 && size.height != measuredHeightPx) {
                            measuredHeightPx = size.height
                        }
                    },
            ) {
                if (compactWidth) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            for (hex in HighlightColors.ALL) {
                                val label = highlightColorName(hex)
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            role = Role.Button,
                                            onClickLabel = label,
                                            onClick = { onSelectColor(hex) },
                                        )
                                        .semantics { contentDescription = label },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Color(HighlightColors.parseArgb(hex)))
                                            .border(0.5.dp, colors.divider, CircleShape),
                                    )
                                }
                            }
                        }
                        HorizontalDivider(
                            modifier = Modifier
                                .width(196.dp)
                                .padding(vertical = 2.dp),
                            thickness = 0.5.dp,
                            color = colors.divider,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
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
                } else {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (hex in HighlightColors.ALL) {
                            val label = highlightColorName(hex)
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = label,
                                        onClick = { onSelectColor(hex) },
                                    )
                                    .semantics { contentDescription = label },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color(HighlightColors.parseArgb(hex)))
                                        .border(0.5.dp, colors.divider, CircleShape),
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .width(0.5.dp)
                                .height(20.dp)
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
}

@Composable
private fun ToolbarTextAction(
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

/**
 * 点击划线或点「写想法」弹出的底部卡片：
 * - 草稿由 ViewModel SavedStateHandle 持久化，旋转/重建不丢失
 * - 中间区域可滚动并响应 imePadding()，空间不足时自动折叠摘录
 * - 底部操作区固定可达，删除与保存区分语义色与位置
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HighlightEditorBottomSheet(
    highlight: HighlightNote,
    noteDraft: String,
    isBusy: Boolean,
    saveError: String?,
    colors: ReaderPanelColors,
    onDraftChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onCloseButtonClick: () -> Unit,
    onChangeColor: (String) -> Unit,
    onSaveNote: (String) -> Unit,
    onDelete: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !isBusy },
    )
    val barColor = Color(HighlightColors.parseArgb(highlight.colorHex))
    var excerptExpanded by rememberSaveable(highlight.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        ModalBottomSheetSystemBarsEffect(sheetBackground = colors.background)
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.reader_highlight_note_title),
            onDismiss = onCloseButtonClick,
            containerColor = colors.background,
            contentColor = colors.text,
            secondaryContentColor = colors.secondaryText,
            dividerColor = colors.divider,
            footer = {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.selectableGroup(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (hex in HighlightColors.ALL) {
                            val selected = hex.equals(highlight.colorHex, ignoreCase = true)
                            val colorName = highlightColorName(hex)
                            val dotColor = Color(HighlightColors.parseArgb(hex))
                            val checkTint = if (dotColor.luminance() > 0.5f) Color(0xFF14151B) else Color.White
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .selectable(
                                        selected = selected,
                                        enabled = !isBusy,
                                        role = Role.RadioButton,
                                        onClick = { onChangeColor(hex) },
                                    )
                                    .semantics { contentDescription = colorName },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                        .border(
                                            width = if (selected) 2.dp else 0.5.dp,
                                            color = if (selected) colors.text else colors.divider,
                                            shape = CircleShape,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = checkTint,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            enabled = !isBusy,
                            onClick = onDelete,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.reader_highlight_delete),
                                color = if (isBusy) colors.secondaryText else colors.error,
                            )
                        }
                        Button(
                            enabled = !isBusy,
                            onClick = { onSaveNote(noteDraft) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.onAccent,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.reader_highlight_save_note),
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            },
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compactHeight = maxHeight < 260.dp
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // 原文摘录（矮屏默认 1 行，可点按展开/收起）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surfaceElevated)
                            .clickable { excerptExpanded = !excerptExpanded }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(if (excerptExpanded) 44.dp else 28.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(barColor),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = highlight.selectedText,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.secondaryText,
                                maxLines = when {
                                    excerptExpanded -> 8
                                    compactHeight -> 1
                                    else -> 2
                                },
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // 想法编辑框
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = onDraftChange,
                        enabled = !isBusy,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.reader_highlight_note_placeholder),
                                color = colors.secondaryText.copy(alpha = 0.7f),
                            )
                        },
                        minLines = if (compactHeight) 2 else 3,
                        maxLines = 8,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colors.text,
                            unfocusedTextColor = colors.text,
                            focusedBorderColor = colors.accent,
                            unfocusedBorderColor = colors.divider,
                            cursorColor = colors.accent,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (!saveError.isNullOrBlank()) {
                        Text(
                            text = saveError,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                        )
                    }
                }
            }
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
    currentPercent: Int?,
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
    var selectedTab by rememberSaveable(bookTitle) { mutableIntStateOf(0) }
    var reversed by rememberSaveable(bookTitle) { mutableStateOf(false) }
    var didInitialLocate by rememberSaveable(bookTitle) { mutableStateOf(false) }
    val tocListState = rememberSaveable(bookTitle, saver = LazyListState.Saver) { LazyListState() }
    val bookmarksListState = rememberSaveable(bookTitle, saver = LazyListState.Saver) { LazyListState() }
    val notesListState = rememberSaveable(bookTitle, saver = LazyListState.Saver) { LazyListState() }
    var highlightPendingDelete by remember { mutableStateOf<HighlightNote?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        ModalBottomSheetSystemBarsEffect(sheetBackground = colors.background)
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val maxSheetHeight = if (maxHeight < 480.dp) maxHeight * 0.92f else maxHeight * 0.85f
            YueJingBottomSheetScaffold(
                title = bookTitle,
                onDismiss = rememberSheetClose(sheetState, onDismiss),
                containerColor = colors.background,
                contentColor = colors.text,
                secondaryContentColor = colors.secondaryText,
                dividerColor = colors.divider,
                modifier = Modifier.heightIn(max = maxSheetHeight),
            ) {
                // 三页签栏：目录 | 书签 | 笔记
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup()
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
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = YueJingSpacing.MinTouchTarget)
                                .selectable(
                                    selected = isSelected,
                                    role = Role.Tab,
                                    onClick = { selectedTab = idx },
                                )
                                .padding(top = 6.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) colors.accent else colors.secondaryText,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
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

                androidx.compose.animation.Crossfade(
                    targetState = selectedTab,
                    animationSpec = androidx.compose.animation.core.tween(160),
                    label = "catalogTab",
                ) { tab ->
                    when (tab) {
                        0 -> CatalogTocTab(
                            chapters = chapters,
                            currentChapterIndex = currentChapterIndex,
                            currentPercent = currentPercent,
                            reversed = reversed,
                            listState = tocListState,
                            didInitialLocate = didInitialLocate,
                            onMarkInitialLocated = { didInitialLocate = true },
                            onToggleReversed = { reversed = !reversed },
                            colors = colors,
                            onSelectChapter = onSelectChapter,
                        )

                        1 -> CatalogBookmarksTab(
                            bookmarks = bookmarks,
                            listState = bookmarksListState,
                            colors = colors,
                            onJumpToBookmark = onJumpToBookmark,
                            onDeleteBookmark = onDeleteBookmark,
                        )

                        else -> CatalogNotesTab(
                            highlights = highlights,
                            listState = notesListState,
                            colors = colors,
                            onJumpToHighlight = onJumpToHighlight,
                            onRequestDelete = { highlightPendingDelete = it },
                        )
                    }
                }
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
                        color = colors.error,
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
    currentPercent: Int?,
    reversed: Boolean,
    listState: LazyListState,
    didInitialLocate: Boolean,
    onMarkInitialLocated: () -> Unit,
    onToggleReversed: () -> Unit,
    colors: ReaderPanelColors,
    onSelectChapter: (Int) -> Unit,
) {
    val rows = remember(chapters, reversed) { catalogRows(chapters, reversed) }
    val currentRowIndex = remember(rows, currentChapterIndex) {
        rows.indexOfFirst { it is CatalogTocRow.ChapterRow && it.chapter.index == currentChapterIndex }
    }
    val scope = rememberCoroutineScope()
    val target = (currentRowIndex - 2).coerceAtLeast(0)
    var pendingAnchorChapterIndex by remember { mutableStateOf<Int?>(null) }

    // 仅首次打开定位到当前章；后续刷新不打断正在浏览的用户
    LaunchedEffect(didInitialLocate, rows.isNotEmpty()) {
        if (!didInitialLocate && rows.isNotEmpty()) {
            listState.scrollToItem(target)
            onMarkInitialLocated()
        }
    }

    // 切换正/逆序时恢复之前首行可见章节的稳定锚点
    LaunchedEffect(rows, pendingAnchorChapterIndex) {
        val anchor = pendingAnchorChapterIndex ?: return@LaunchedEffect
        val anchorPos = rows.indexOfFirst { it is CatalogTocRow.ChapterRow && it.chapter.index == anchor }
        if (anchorPos >= 0) {
            listState.scrollToItem(anchorPos)
        }
        pendingAnchorChapterIndex = null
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
            TextButton(
                onClick = { scope.launch { listState.animateScrollToItem(target) } },
                modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
            ) {
                Text(stringResource(R.string.reader_locate_chapter), color = colors.accent)
            }
        }
        TextButton(
            onClick = {
                val firstVisible = rows.getOrNull(listState.firstVisibleItemIndex)
                pendingAnchorChapterIndex = when (firstVisible) {
                    is CatalogTocRow.ChapterRow -> firstVisible.chapter.index
                    else -> rows.drop(listState.firstVisibleItemIndex)
                        .firstOrNull { it is CatalogTocRow.ChapterRow }
                        ?.let { (it as CatalogTocRow.ChapterRow).chapter.index }
                }
                onToggleReversed()
            },
            modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
        ) {
            Text(
                stringResource(if (reversed) R.string.reader_ascending else R.string.reader_descending),
                color = colors.text,
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                        Column(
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
                            val info = row.chapter.catalogInfo(currentPercent.takeIf { isCurrent })
                            if (info.isNotEmpty()) Text(info, color = colors.secondaryText,
                                style = MaterialTheme.typography.labelSmall)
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
        YueJingLazyListFastScroller(
            listState = listState,
            itemCount = rows.size,
            modifier = Modifier.align(Alignment.CenterEnd),
            thumbColor = colors.secondaryText.copy(alpha = 0.5f),
            activeThumbColor = colors.accent,
            bubbleContainerColor = colors.surfaceElevated,
            bubbleContentColor = colors.text,
            labelForIndex = { idx ->
                when (val r = rows.getOrNull(idx)) {
                    is CatalogTocRow.ChapterRow -> r.chapter.title
                    is CatalogTocRow.VolumeHeader -> r.title
                    null -> null
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CatalogBookmarksTab(
    bookmarks: List<Bookmark>,
    listState: LazyListState,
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
        state = listState,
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
                            .background(colors.error)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.reader_delete),
                            tint = colors.onError,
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
    listState: LazyListState,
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
        state = listState,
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
        Column(
            modifier = Modifier
                .widthIn(max = YueJingSpacing.SubPageMaxWidth)
                .fillMaxSize(),
        ) {
            // 顶部搜索栏（最小高度 56dp，输入框热区 >= 48dp）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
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
                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceElevated)
                        .padding(start = 12.dp, end = 4.dp),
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
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 8.dp),
                        ) {
                            if (query.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.reader_search_placeholder),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(com.yuejing.reader.core.designsystem.R.string.yj_clear),
                                    tint = colors.secondaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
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
    ReaderWindowBrightnessEffect(dialogWindow)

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
