package com.yuejing.reader.feature.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Chapter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: ReaderViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val brandName = stringResource(R.string.reader_brand_name)

    ImmersiveSystemBarsEffect(showSystemBars = uiState.isMenuVisible || uiState.isTocVisible)

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.saveProgressNow()
    }

    BackHandler {
        when {
            uiState.isTocVisible -> viewModel.closeToc()
            uiState.isMenuVisible -> viewModel.hideMenu()
            else -> onBack()
        }
    }

    val backgroundColor = Color(uiState.settings.colorPreset.backgroundArgb)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundColor),
    ) {
        AndroidView(
            factory = { ctx ->
                ReaderCanvasView(ctx, viewModel.fontManager, brandName).apply {
                    onViewportChanged = viewModel::onViewportChanged
                    onTurnNext = viewModel::turnNext
                    onTurnPrev = viewModel::turnPrev
                    onToggleMenu = viewModel::toggleMenu
                }
            },
            update = { view ->
                view.onViewportChanged = viewModel::onViewportChanged
                view.onTurnNext = viewModel::turnNext
                view.onTurnPrev = viewModel::turnPrev
                view.onToggleMenu = viewModel::toggleMenu
                uiState.pageTriple?.let(view::updatePages)
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (uiState.isLoading && uiState.pageTriple == null) {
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
        if (errorMessage != null && uiState.pageTriple == null) {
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

        // 顶部临时菜单栏
        AnimatedVisibility(
            visible = uiState.isMenuVisible,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.statusBarsPadding()) {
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
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = uiState.bookTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 16.dp),
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                    )
                }
            }
        }

        // 底部临时菜单栏
        AnimatedVisibility(
            visible = uiState.isMenuVisible,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.navigationBarsPadding()) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            enabled = uiState.currentChapterIndex > 0,
                            onClick = viewModel::prevChapter,
                        ) {
                            Text(text = stringResource(R.string.reader_prev_chapter))
                        }
                        TextButton(onClick = viewModel::openToc) {
                            Text(text = stringResource(R.string.reader_toc))
                        }
                        TextButton(
                            enabled = uiState.currentChapterIndex + 1 < uiState.chapters.size,
                            onClick = viewModel::nextChapter,
                        ) {
                            Text(text = stringResource(R.string.reader_next_chapter))
                        }
                    }
                }
            }
        }
    }

    if (uiState.isTocVisible) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::closeToc,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            ReaderTocSheetContent(
                bookTitle = uiState.bookTitle,
                chapters = uiState.chapters,
                currentChapterIndex = uiState.currentChapterIndex,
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
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${stringResource(R.string.reader_toc_title)} · ${
                    stringResource(R.string.reader_chapter_count, chapters.size)
                }",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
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
                                .background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = 20.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = row.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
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
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = YueJingThemeTokens.extendedColors.divider,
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
