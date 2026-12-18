package com.yuejing.reader.feature.reader

import androidx.compose.animation.core.LinearOutSlowInEasing
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.model.PageTurnMode

@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    onDetails: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ReaderViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalReaderBrightness provides uiState.windowBrightness) {
        ReaderContent(viewModel, uiState, onBack, onDetails, modifier)
    }
}

@Composable
private fun ReaderContent(
    viewModel: ReaderViewModel,
    uiState: ReaderUiState,
    onBack: () -> Unit,
    onDetails: (String) -> Unit,
    modifier: Modifier,
) {
    val brandName = stringResource(R.string.reader_brand_name)
    val copiedToastText = stringResource(R.string.reader_copied)
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    ReaderWindowBrightnessEffect(activity?.window)
    ReaderKeepScreenOnEffect(uiState.settings.keepScreenOn)

    val panelColors = remember(uiState.settings.colorPreset) {
        ReaderPanelColors.from(uiState.settings.colorPreset)
    }

    val focusRequester = remember { FocusRequester() }
    val searchListState = rememberLazyListState()
    var canvasViewRef by remember { mutableStateOf<ReaderCanvasView?>(null) }
    var scrollViewRef by remember { mutableStateOf<ReaderScrollView?>(null) }
    var selectionBounds by remember { mutableStateOf<SelectionAnchorBounds?>(null) }
    val openPanel: (ReaderPanel) -> Unit = { panel ->
        if (uiState.settings.pageTurnMode == PageTurnMode.SCROLL &&
            uiState.activePanel == ReaderPanel.NONE && uiState.isMenuVisible
        ) {
            scrollViewRef?.pauseAndReportPosition()
        }
        viewModel.openPanel(panel)
    }

    ImmersiveSystemBarsEffect(
        showSystemBars = uiState.isAnyOverlayOpen,
        lightBackground = Color(uiState.settings.colorPreset.backgroundArgb).luminance() > 0.5f,
    )

    // 菜单与面板全部关闭后，把焦点归还给阅读页以接收音量键
    LaunchedEffect(uiState.isAnyOverlayOpen) {
        if (!uiState.isAnyOverlayOpen) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(uiState.activeSelection) {
        if (uiState.activeSelection == null) {
            selectionBounds = null
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.cacheToastEvents.collect { event ->
            val message = when (event) {
                CacheToastEvent.AlreadyRunning -> context.getString(R.string.reader_cache_already_running)
                is CacheToastEvent.Finished -> {
                    val p = event.progress
                    val err = p.error
                    when {
                        !err.isNullOrBlank() -> context.getString(R.string.reader_cache_interrupted, err)
                        p.failed > 0 -> context.getString(
                            R.string.reader_cache_finished_with_failed,
                            p.done,
                            p.failed,
                        )
                        else -> context.getString(R.string.reader_cache_finished, p.done)
                    }
                }
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onReaderResumed()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        // A fling may never receive its final frame after the app leaves the foreground.
        scrollViewRef?.pauseAndReportPosition()
        viewModel.saveProgressNow()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.onReaderStopped()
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
                            viewModel.onUserInteraction()
                            // 选择状态下音量键仍可翻页，翻页后清除选区
                            if (uiState.activeSelection != null) {
                                viewModel.clearSelection()
                            }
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
                        onLongPressSelect = viewModel::startSelection
                        onSelectionDragUpdate = viewModel::updateSelectionRange
                        onClearSelection = viewModel::clearSelection
                        onHighlightClick = viewModel::openHighlightEditor
                        onSelectionBoundsChanged = { selectionBounds = it }
                        scrollViewRef = this
                    }
                },
                onRelease = { view ->
                    view.onScrollSettled = null
                    if (scrollViewRef === view) scrollViewRef = null
                },
                update = { view ->
                    scrollViewRef = view
                    view.onViewportChanged = viewModel::onViewportChanged
                    view.onToggleMenu = viewModel::toggleMenu
                    view.onNeedPreloadPrev = viewModel::onScrollNeedPrevChapter
                    view.onNeedPreloadNext = viewModel::onScrollNeedNextChapter
                    view.onScrollSettled = viewModel::onScrollSettled
                    view.onLongPressSelect = viewModel::startSelection
                    view.onSelectionDragUpdate = viewModel::updateSelectionRange
                    view.onClearSelection = viewModel::clearSelection
                    view.onHighlightClick = viewModel::openHighlightEditor
                    view.onSelectionBoundsChanged = { selectionBounds = it }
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
                        onLongPressSelect = viewModel::startSelection
                        onSelectionDragUpdate = viewModel::updateSelectionRange
                        onClearSelection = viewModel::clearSelection
                        onHighlightClick = viewModel::openHighlightEditor
                        onSelectionBoundsChanged = { selectionBounds = it }
                        canvasViewRef = this
                    }
                },
                update = { view ->
                    canvasViewRef = view
                    view.onViewportChanged = viewModel::onViewportChanged
                    view.onPullBookmark = if (uiState.settings.pullBookmark && !uiState.isAnyOverlayOpen &&
                        uiState.pageTriple?.curr != null) viewModel::toggleCurrentBookmark else null
                    view.onTurnNext = viewModel::turnNext
                    view.onTurnPrev = viewModel::turnPrev
                    view.onToggleMenu = viewModel::toggleMenu
                    view.onLongPressSelect = viewModel::startSelection
                    view.onSelectionDragUpdate = viewModel::updateSelectionRange
                    view.onClearSelection = viewModel::clearSelection
                    view.onHighlightClick = viewModel::openHighlightEditor
                    view.onSelectionBoundsChanged = { selectionBounds = it }
                    uiState.pageTriple?.let(view::updatePages)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 长按选字浮动工具条
        val activeSelection = uiState.activeSelection
        val bounds = selectionBounds
        if (activeSelection != null && bounds != null && !uiState.isAnyOverlayOpen) {
            SelectionFloatingToolbar(
                bounds = bounds,
                colors = panelColors,
                onSelectColor = { hex ->
                    viewModel.createHighlightFromSelection(hex, openNoteEditor = false)
                },
                onWriteNote = {
                    viewModel.createHighlightFromSelection(HighlightColors.YELLOW, openNoteEditor = true)
                },
                onCopy = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("reader_selection", activeSelection.selectedText))
                    Toast.makeText(context, copiedToastText, Toast.LENGTH_SHORT).show()
                    viewModel.clearSelection()
                },
                onSearch = {
                    viewModel.openSearch(initialQuery = activeSelection.selectedText)
                },
            )
        }

        // Opaque reader background: the page view may still hold the previous chapter's bitmap.
        if (uiState.isLoading && !hasRenderedContent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(uiState.settings.colorPreset.backgroundArgb)),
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
        if (errorMessage != null && hasRenderedContent) {
            androidx.compose.material3.Surface(
                modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                color = panelColors.surfaceElevated,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                shadowElevation = 4.dp,
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.reader_relayout_failed), color = panelColors.text)
                    androidx.compose.material3.TextButton(onClick = viewModel::retry) {
                        Text(stringResource(R.string.reader_retry), color = panelColors.accent)
                    }
                }
            }
        }
        if (errorMessage != null && !hasRenderedContent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(uiState.settings.colorPreset.backgroundArgb))
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (uiState.isOnlineBook) {
                        Text(
                            text = stringResource(R.string.reader_source_load_failed),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(uiState.settings.colorPreset.bodyArgb),
                        )
                    }
                    Text(
                        text = errorMessage.ifBlank { stringResource(R.string.reader_load_failed) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(uiState.settings.colorPreset.bodyArgb),
                    )
                    Button(onClick = viewModel::retry) {
                        Text(text = stringResource(R.string.reader_retry))
                    }
                    if (uiState.isOnlineBook) {
                        androidx.compose.material3.TextButton(onClick = viewModel::openChangeSource) {
                            Text(stringResource(R.string.reader_menu_change_source), color = panelColors.accent)
                        }
                    }
                }
            }
        }

        // 顶部菜单栏（跟随阅读配色，含搜索与书签按钮）
        AnimatedVisibility(
            visible = uiState.isMenuVisible && uiState.activePanel == ReaderPanel.NONE,
            enter = fadeIn(tween(150)) + slideInVertically(tween(210, easing = LinearOutSlowInEasing)) { -it / 3 },
            exit = fadeOut(tween(170)) + slideOutVertically(tween(170)) { -it / 4 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopMenuBar(
                bookTitle = uiState.bookTitle,
                isBookmarked = uiState.isCurrentPageBookmarked,
                colors = panelColors,
                onBack = onBack,
                onSearch = { viewModel.openSearch() },
                onDetails = {
                    viewModel.hideMenu()
                    onDetails(viewModel.bookId)
                },
                onToggleBookmark = viewModel::toggleCurrentBookmark,
                isOnlineBook = uiState.isOnlineBook,
                cacheProgress = uiState.cacheProgress,
                onOpenChangeSource = viewModel::openChangeSource,
                onCacheNext50 = viewModel::cacheNext50Chapters,
                onCacheAll = viewModel::cacheAllChapters,
                onCancelCaching = viewModel::cancelCaching,
            )
        }

        // 底部菜单栏（两行：章节滑块 + 4 图标按钮，跟随阅读配色）
        AnimatedVisibility(
            visible = uiState.isMenuVisible && uiState.activePanel == ReaderPanel.NONE,
            enter = fadeIn(tween(150)) + slideInVertically(tween(210, easing = LinearOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(170)) + slideOutVertically(tween(170)) { it / 4 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ReaderBottomMenuBar(
                chapters = uiState.chapters,
                currentChapterIndex = uiState.currentChapterIndex,
                colors = panelColors,
                singleChapterPage = uiState.pageTriple?.curr?.takeIf {
                    uiState.chapters.size == 1 && uiState.settings.pageTurnMode != PageTurnMode.SCROLL
                },
                onJumpToPage = viewModel::jumpToPage,
                onJumpToChapter = viewModel::jumpToChapter,
                onOpenToc = { openPanel(ReaderPanel.TOC) },
                onToggleDayNight = viewModel::toggleDayNight,
                onOpenSettings = { openPanel(ReaderPanel.SETTINGS) },
            )
        }

        // 全屏覆盖层：「点击区域」
        AnimatedVisibility(
            visible = uiState.activePanel == ReaderPanel.TAP_ZONES,
            enter = fadeIn(tween(190)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { it / 24 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 32 },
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

        // 全屏覆盖层：「书内搜索」
        AnimatedVisibility(
            visible = uiState.activePanel == ReaderPanel.SEARCH,
            enter = fadeIn(tween(190)) + slideInVertically(tween(220, easing = LinearOutSlowInEasing)) { it / 24 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 32 },
            modifier = Modifier.fillMaxSize(),
        ) {
            BookSearchOverlay(
                query = uiState.searchQuery,
                results = uiState.searchResults,
                chapters = uiState.chapters,
                isSearching = uiState.isSearchingBook,
                limitReached = uiState.searchLimitReached,
                cachedChaptersOnly = uiState.searchCachedChaptersOnly,
                listState = searchListState,
                colors = panelColors,
                onQueryChange = viewModel::updateSearchQuery,
                onBack = { viewModel.navigateBackPanel() },
                onSelectHit = { hit ->
                    viewModel.jumpToOffset(
                        chapterIndex = hit.chapterIndex,
                        rawOffset = hit.rawStart,
                        tempHighlightEnd = hit.rawEnd,
                        fromSearch = true,
                    )
                },
            )
        }
    }

    if (uiState.activePanel == ReaderPanel.MORE_SETTINGS) {
        ReaderMoreSettingsBottomSheet(
            settings = uiState.settings,
            isCurrentFontVariable = uiState.isCurrentFontVariable,
            colors = panelColors,
            onBack = { viewModel.navigateBackPanel() },
            onUpdateThrottled = viewModel::updateSettingsThrottled,
            onUpdateImmediate = viewModel::updateSettingsImmediate,
            onOpenTapZones = { openPanel(ReaderPanel.TAP_ZONES) },
            onResetTypography = viewModel::resetTypography,
        )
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
            windowBrightness = uiState.windowBrightness,
            onWindowBrightnessChange = viewModel::setWindowBrightness,
            onDismiss = { viewModel.openPanel(ReaderPanel.NONE) },
            onSelectMargin = { marginDp ->
                viewModel.updateSettingsThrottled { it.copy(horizontalMarginDp = marginDp) }
            },
            onSelectPageTurnMode = viewModel::selectPageTurnMode,
            onSelectSpacing = { viewModel.updateSettingsImmediate(it::applyTo) },
            onSelectLineHeightStop = { lineHeight ->
                viewModel.updateSettingsThrottled { it.copy(lineHeightMultiplier = lineHeight) }
            },
            onFinishTypographyChange = viewModel::commitPendingSettings,
            onSelectFont = viewModel::selectFont,
            onImportFonts = viewModel::importFonts,
            onDeleteFont = viewModel::deleteFont,
            onDismissFontError = viewModel::clearFontImportError,
            onStepFontSize = viewModel::stepFontSize,
            onSelectTheme = viewModel::selectColorPreset,
            onOpenMoreSettings = { openPanel(ReaderPanel.MORE_SETTINGS) },
        )
    }

    // 半屏面板：「目录 | 书签 | 笔记」
    if (uiState.activePanel == ReaderPanel.TOC) {
        val cached by androidx.compose.runtime.produceState<Set<Int>>(
            emptySet(), uiState.cacheProgress?.running, uiState.isOnlineBook,
        ) {
            if (uiState.isOnlineBook) value = viewModel.cachedChapters()
        }
        val progress = if (uiState.settings.pageTurnMode == PageTurnMode.SCROLL)
            uiState.scrollProgress else uiState.pageTriple?.curr?.progressPercent
        ReaderCatalogBottomSheet(
            currentPercent = com.yuejing.reader.core.model.chapterPercent(
                progress, uiState.currentChapterIndex, uiState.chapters.size,
            ),
            bookTitle = uiState.bookTitle,
            chapters = remember(uiState.chapters, cached) {
                uiState.chapters.map { it.copy(isCached = it.index in cached) }
            },
            currentChapterIndex = uiState.currentChapterIndex,
            bookmarks = uiState.bookmarks,
            highlights = uiState.highlights,
            colors = panelColors,
            onDismiss = { viewModel.openPanel(ReaderPanel.NONE) },
            onSelectChapter = viewModel::jumpToChapter,
            onJumpToBookmark = { bm ->
                viewModel.jumpToOffset(bm.chapterIndex, bm.charOffset)
            },
            onDeleteBookmark = viewModel::deleteBookmark,
            onJumpToHighlight = { h ->
                viewModel.jumpToOffset(h.chapterIndex, h.startOffset)
            },
            onDeleteHighlight = viewModel::deleteHighlight,
        )
    }

    // 底部卡片：换源
    if (uiState.changeSourceSheetOpen) {
        ChangeSourceBottomSheet(
            searchState = uiState.changeSourceSearchState,
            currentSourceId = uiState.currentSourceId,
            isChanging = uiState.isChangingSource,
            errorMessage = uiState.changeSourceError,
            colors = panelColors,
            onDismiss = viewModel::dismissChangeSource,
            onSelectHit = viewModel::selectChangeSource,
        )
    }

    // 底部卡片：划线详情 / 想法编辑
    uiState.editingHighlight?.let { editing ->
        androidx.compose.runtime.key(editing.id, uiState.highlightSheetInstanceKey) {
            HighlightEditorBottomSheet(
                highlight = editing,
                noteDraft = uiState.editingHighlightDraft,
                isBusy = uiState.isHighlightBusy,
                saveError = uiState.highlightSaveError,
                colors = panelColors,
                onDraftChange = { draft -> viewModel.updateHighlightDraft(editing.id, draft) },
                onDismiss = { viewModel.dismissHighlightEditor(fromSwipeOrSystemDismiss = true) },
                onCloseButtonClick = { viewModel.dismissHighlightEditor(fromSwipeOrSystemDismiss = false) },
                onChangeColor = { hex -> viewModel.updateHighlightColor(editing.id, hex) },
                onSaveNote = { note -> viewModel.updateHighlightNote(editing.id, note, closeAfterSave = true) },
                onDelete = { viewModel.deleteHighlight(editing.id) },
            )
        }
    }
}

@Composable
private fun ImmersiveSystemBarsEffect(showSystemBars: Boolean, lightBackground: Boolean) {
    val view = LocalView.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    LaunchedEffect(activity, view, showSystemBars, lightBackground) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = lightBackground
        controller.isAppearanceLightNavigationBars = lightBackground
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
