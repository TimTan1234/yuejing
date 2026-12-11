package com.yuejing.reader.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.PageTurnMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ReaderViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val brandName = stringResource(R.string.reader_brand_name)

    val panelColors = remember(uiState.settings.colorPreset) {
        ReaderPanelColors.from(uiState.settings.colorPreset)
    }

    val focusRequester = remember { FocusRequester() }
    var canvasViewRef by remember { mutableStateOf<ReaderCanvasView?>(null) }
    var scrollViewRef by remember { mutableStateOf<ReaderScrollView?>(null) }

    ImmersiveSystemBarsEffect(showSystemBars = uiState.isAnyOverlayOpen)

    // 菜单与面板全部关闭后，把焦点归还给阅读页以接收音量键
    LaunchedEffect(uiState.isAnyOverlayOpen) {
        if (!uiState.isAnyOverlayOpen) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.saveProgressNow()
    }

    BackHandler {
        if (!viewModel.navigateBackPanel()) {
            onBack()
        }
    }

    val backgroundColor = Color(uiState.settings.colorPreset.backgroundArgb)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                val settings = uiState.settings
                if (!settings.volumeKeyTurn || uiState.isAnyOverlayOpen) {
                    return@onPreviewKeyEvent false
                }
                val native = keyEvent.nativeKeyEvent
                val isVolDown = native.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                val isVolUp = native.keyCode == KeyEvent.KEYCODE_VOLUME_UP
                if (!isVolDown && !isVolUp) return@onPreviewKeyEvent false

                when (native.action) {
                    KeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) {
                            val turnNext = if (settings.volumeKeyReversed) isVolUp else isVolDown
                            if (settings.pageTurnMode == PageTurnMode.SCROLL) {
                                if (turnNext) {
                                    scrollViewRef?.animateScrollNext()
                                } else {
                                    scrollViewRef?.animateScrollPrev()
                                }
                            } else {
                                if (turnNext) {
                                    canvasViewRef?.animateNext()
                                } else {
                                    canvasViewRef?.animatePrev()
                                }
                            }
                        }
                        true
                    }

                    KeyEvent.ACTION_UP -> true
                    else -> false
                }
            },
    ) {
        val hasRenderedContent = if (uiState.settings.pageTurnMode == PageTurnMode.SCROLL) {
            uiState.scrollSnapshot != null
        } else {
            uiState.pageTriple != null
        }

        if (uiState.settings.pageTurnMode == PageTurnMode.SCROLL) {
            AndroidView(
                factory = { ctx ->
                    ReaderScrollView(ctx, viewModel.fontManager, brandName).apply {
                        onViewportChanged = viewModel::onViewportChanged
                        onToggleMenu = viewModel::toggleMenu
                        onNeedPreloadPrev = viewModel::onScrollNeedPrevChapter
                        onNeedPreloadNext = viewModel::onScrollNeedNextChapter
                        onScrollSettled = viewModel::onScrollSettled
                        scrollViewRef = this
                    }
                },
                update = { view ->
                    scrollViewRef = view
                    view.onViewportChanged = viewModel::onViewportChanged
                    view.onToggleMenu = viewModel::toggleMenu
                    view.onNeedPreloadPrev = viewModel::onScrollNeedPrevChapter
                    view.onNeedPreloadNext = viewModel::onScrollNeedNextChapter
                    view.onScrollSettled = viewModel::onScrollSettled
                    uiState.scrollSnapshot?.let(view::updateSnapshot)
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    ReaderCanvasView(ctx, viewModel.fontManager, brandName).apply {
                        onViewportChanged = viewModel::onViewportChanged
                        onTurnNext = viewModel::turnNext
                        onTurnPrev = viewModel::turnPrev
                        onToggleMenu = viewModel::toggleMenu
                        canvasViewRef = this
                    }
                },
                update = { view ->
                    canvasViewRef = view
                    view.onViewportChanged = viewModel::onViewportChanged
                    view.onTurnNext = viewModel::turnNext
                    view.onTurnPrev = viewModel::turnPrev
                    view.onToggleMenu = viewModel::toggleMenu
                    uiState.pageTriple?.let(view::updatePages)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (uiState.isLoading && !hasRenderedContent) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(
                        color = Color(uiState.settings.colorPreset.headerArgb),
                    )
                    Text(
                        text = stringResource(R.string.reader_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(uiState.settings.colorPreset.headerArgb),
                    )
                }
            }
        }

        val errorMessage = uiState.errorMessage
        if (errorMessage != null && !hasRenderedContent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = errorMessage.ifBlank { stringResource(R.string.reader_load_failed) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(uiState.settings.colorPreset.bodyArgb),
                    )
                    Button(onClick = viewModel::retry) {
                        Text(text = stringResource(R.string.reader_retry))
                    }
                }
            }
        }

        // 顶部菜单栏（跟随阅读配色）
        AnimatedVisibility(
            visible = uiState.isMenuVisible && uiState.activePanel == ReaderPanel.NONE,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopMenuBar(
                bookTitle = uiState.bookTitle,
                colors = panelColors,
                onBack = onBack,
            )
        }

        // 底部菜单栏（两行：章节滑块 + 4 图标按钮，跟随阅读配色）
        AnimatedVisibility(
            visible = uiState.isMenuVisible && uiState.activePanel == ReaderPanel.NONE,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ReaderBottomMenuBar(
                chapters = uiState.chapters,
                currentChapterIndex = uiState.currentChapterIndex,
                colors = panelColors,
                onPrevChapter = viewModel::prevChapter,
                onNextChapter = viewModel::nextChapter,
                onJumpToChapter = viewModel::jumpToChapter,
                onOpenToc = { viewModel.openPanel(ReaderPanel.TOC) },
                onToggleDayNight = viewModel::toggleDayNight,
                onOpenPageTurn = { viewModel.openPanel(ReaderPanel.SETTINGS) },
                onOpenSettings = { viewModel.openPanel(ReaderPanel.SETTINGS) },
            )
        }

        // 全屏覆盖层：「更多设置」
        AnimatedVisibility(
            visible = uiState.activePanel == ReaderPanel.MORE_SETTINGS,
            enter = fadeIn() + slideInVertically { it / 6 },
            exit = fadeOut() + slideOutVertically { it / 6 },
            modifier = Modifier.fillMaxSize(),
        ) {
            MoreSettingsOverlay(
                settings = uiState.settings,
                isCurrentFontVariable = uiState.isCurrentFontVariable,
                viewportWidthDp = uiState.viewportWidthDp,
                colors = panelColors,
                onBack = { viewModel.navigateBackPanel() },
                onUpdateThrottled = viewModel::updateSettingsThrottled,
                onUpdateImmediate = viewModel::updateSettingsImmediate,
                onOpenTapZones = { viewModel.openPanel(ReaderPanel.TAP_ZONES) },
                onResetTypography = viewModel::resetTypography,
            )
        }

        // 全屏覆盖层：「点击区域」
        AnimatedVisibility(
            visible = uiState.activePanel == ReaderPanel.TAP_ZONES,
            enter = fadeIn() + slideInVertically { it / 6 },
            exit = fadeOut() + slideOutVertically { it / 6 },
            modifier = Modifier.fillMaxSize(),
        ) {
            TapZonesOverlay(
                settings = uiState.settings,
                colors = panelColors,
                onBack = { viewModel.navigateBackPanel() },
                onSelectMode = viewModel::selectTapZoneMode,
                onSaveCustomGrid = viewModel::saveCustomTapGrid,
            )
        }
    }

    // 半屏面板：「文字设置」
    if (uiState.activePanel == ReaderPanel.SETTINGS) {
        ReaderSettingsBottomSheet(
            settings = uiState.settings,
            fonts = uiState.fonts,
            fontManager = viewModel.fontManager,
            viewportWidthDp = uiState.viewportWidthDp,
            fontImportError = uiState.fontImportError,
            colors = panelColors,
            onDismiss = { viewModel.openPanel(ReaderPanel.NONE) },
            onSelectMarginStop = { marginDp ->
                viewModel.updateSettingsImmediate { it.copy(horizontalMarginDp = marginDp) }
            },
            onSelectLineHeightStop = { lineHeight ->
                viewModel.updateSettingsImmediate { it.copy(lineHeightMultiplier = lineHeight) }
            },
            onSelectFont = viewModel::selectFont,
            onImportFonts = viewModel::importFonts,
            onDeleteFont = viewModel::deleteFont,
            onDismissFontError = viewModel::clearFontImportError,
            onStepFontSize = viewModel::stepFontSize,
            onSelectTheme = viewModel::selectColorPreset,
            onSelectPageTurnMode = viewModel::selectPageTurnMode,
            onOpenMoreSettings = { viewModel.openPanel(ReaderPanel.MORE_SETTINGS) },
        )
    }

    // 半屏面板：「目录」
    if (uiState.activePanel == ReaderPanel.TOC) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.openPanel(ReaderPanel.NONE) },
            sheetState = sheetState,
            containerColor = panelColors.background,
        ) {
            ReaderTocSheetContent(
                bookTitle = uiState.bookTitle,
                chapters = uiState.chapters,
                currentChapterIndex = uiState.currentChapterIndex,
                colors = panelColors,
                onSelectChapter = viewModel::jumpToChapter,
            )
        }
    }
}

private sealed interface TocRow {
    data class VolumeHeader(val title: String) : TocRow
    data class ChapterRow(val chapter: Chapter) : TocRow
}

@Composable
private fun ReaderTocSheetContent(
    bookTitle: String,
    chapters: List<Chapter>,
    currentChapterIndex: Int,
    colors: ReaderPanelColors,
    onSelectChapter: (Int) -> Unit,
) {
    val (rows, currentRowIndex) = remember(chapters, currentChapterIndex) {
        val list = mutableListOf<TocRow>()
        var lastVol: String? = null
        var targetIdx = 0
        for (ch in chapters) {
            val vol = ch.volumeTitle?.takeIf { it.isNotBlank() }
            if (vol != null && vol != lastVol) {
                list += TocRow.VolumeHeader(vol)
                lastVol = vol
            }
            if (ch.index == currentChapterIndex) {
                targetIdx = list.size
            }
            list += TocRow.ChapterRow(ch)
        }
        list to targetIdx
    }

    val listState = rememberLazyListState()
    LaunchedEffect(currentRowIndex, rows.size) {
        if (rows.isNotEmpty() && currentRowIndex in rows.indices) {
            listState.scrollToItem((currentRowIndex - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.85f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = bookTitle,
                style = MaterialTheme.typography.titleLarge,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${stringResource(R.string.reader_toc_title)} · ${
                    stringResource(R.string.reader_chapter_count, chapters.size)
                }",
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = colors.divider,
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            itemsIndexed(
                items = rows,
                key = { idx, row ->
                    when (row) {
                        is TocRow.VolumeHeader -> "vol-$idx-${row.title}"
                        is TocRow.ChapterRow -> "ch-${row.chapter.index}"
                    }
                },
            ) { _, row ->
                when (row) {
                    is TocRow.VolumeHeader -> {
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

                    is TocRow.ChapterRow -> {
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
}

@Composable
private fun ImmersiveSystemBarsEffect(showSystemBars: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    LaunchedEffect(activity, view, showSystemBars) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (showSystemBars) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(activity, view) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            val controller = WindowCompat.getInsetsController(window, view)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
