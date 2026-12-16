package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingErrorState
import com.yuejing.reader.core.designsystem.component.YueJingLazyListFastScroller
import com.yuejing.reader.core.designsystem.component.YueJingLoadingState
import com.yuejing.reader.core.model.Chapter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.supportsComments
import com.yuejing.reader.core.designsystem.theme.ReportStatusBarAppearance
import com.yuejing.reader.core.designsystem.theme.SystemBarRouteKeys
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import java.util.Locale
import java.util.Date
import java.text.SimpleDateFormat

@Composable
fun BookDetailScreen(
    onBack: () -> Unit,
    onReadBook: (String) -> Unit,
    onReadChapter: (bookId: String, chapterIndex: Int) -> Unit,
    onReadAnnotation: (bookId: String, chapterIndex: Int, charOffset: Int) -> Unit,
    modifier: Modifier = Modifier,
    onManualSearch: (String) -> Unit = {},
    onManageSources: () -> Unit = {},
) {
    val vm: BookDetailViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var showInsights by remember { mutableStateOf(false) }
    if (showInsights) InsightPanel(vm.insights, uiState.shelfDetail?.book?.title.orEmpty(),
        initialBook = uiState.rankedDetail?.book, onDismiss = { showInsights = false }, onSources = onManualSearch)
    val context = LocalContext.current
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val isLightSurface = tokens.cardSurface.luminance() > 0.5f
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)

    // Refresh progress & current chapter when returning from ReaderScreen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refreshShelfDetail()
    }

    val hasHeroContent = !uiState.isLoading && (uiState.shelfDetail != null || uiState.rankedDetail != null)
    val isScrolledPastHero by remember(statusBarTopPx, hasHeroContent) {
        derivedStateOf {
            if (!hasHeroContent) return@derivedStateOf true
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) return@derivedStateOf false
            val headerItem = visible.firstOrNull { it.key == "header" }
            if (headerItem == null) {
                listState.firstVisibleItemIndex >= 1
            } else {
                (headerItem.offset + headerItem.size) <= statusBarTopPx
            }
        }
    }

    ReportStatusBarAppearance(
        routeKey = SystemBarRouteKeys.BOOK_DETAIL,
        darkIcons = if (isScrolledPastHero) isLightSurface else false,
    )

    LaunchedEffect(vm) {
        vm.toastEvents.collect { msg ->
            val text = when (msg) {
                BookDetailViewModel.ADDED_SIGNAL -> context.getString(R.string.online_detail_added_toast)
                BookDetailViewModel.SOURCE_INVALID_SIGNAL -> context.getString(R.string.book_detail_source_invalid)
                BookDetailViewModel.SOURCE_CHANGED_SIGNAL -> context.getString(R.string.book_detail_change_source_done)
                else -> msg.ifBlank { context.getString(R.string.online_detail_add_failed) }
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.pageBackground),
    ) {
        when {
            uiState.isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            uiState.shelfDetail == null && uiState.rankedDetail == null -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.library_back),
                                tint = colors.onSurface,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.book_detail_not_found),
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }

            else -> {
                val shelfDetail = uiState.shelfDetail
                val rankedDetail = uiState.rankedDetail

                val title = shelfDetail?.book?.title ?: rankedDetail!!.book.title
                val author = shelfDetail?.book?.author ?: rankedDetail!!.book.author
                val coverModel = resolveDetailCoverModel(
                    shelfDetail = shelfDetail,
                    rankedDetail = rankedDetail,
                )
                val rawIntro = shelfDetail?.intro ?: rankedDetail?.book?.intro?.takeIf { it.isNotBlank() }
                val cleanedIntro = remember(rawIntro, title) { cleanIntro(rawIntro, title) }
                val showSourceRow = (shelfDetail != null && shelfDetail.book.sourceType == SourceType.BOOK_SOURCE) ||
                    (shelfDetail == null && rankedDetail != null) || uiState.originalSiteInSourceRow
                val headerMeta = if (shelfDetail != null) {
                    buildList {
                        add(sourceFormatLabel(shelfDetail.book.sourceType))
                        shelfDetail.fileSize?.let(::formatFileSize)?.takeIf(String::isNotBlank)?.let(::add)
                        add(stringResource(R.string.book_detail_on_shelf_check))
                    }.joinToString(stringResource(R.string.discovery_meta_separator))
                } else {
                    rankedDetail?.let { detail ->
                        val platform = stringResource(
                            if (detail.book.platform == com.yuejing.reader.core.model.DiscoveryPlatform.QIDIAN) {
                                R.string.discovery_platform_qidian
                            } else R.string.discovery_platform_jjwxc,
                        )
                        listOf(platform, detail.book.status.takeIf { it.isNotBlank() },
                            if (uiState.existingBookId != null) stringResource(R.string.book_detail_on_shelf_check) else null)
                            .filterNotNull().joinToString(stringResource(R.string.discovery_meta_separator))
                    }.orEmpty()
                }
                val recentAnnotations = remember(uiState.bookmarks, uiState.highlightNotes) {
                    recentDetailAnnotations(uiState.bookmarks, uiState.highlightNotes)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(tokens.cardSurface),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        item(key = "header") {
                            DetailHeader(
                                title = title,
                                author = author,
                                coverModel = coverModel,
                                meta = headerMeta,
                                onBack = onBack,
                            )
                        }

                        if (shelfDetail != null) {
                            item(key = "shelf_decision") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                DetailProgressAndStatusStrip(
                                    shelfDetail = shelfDetail,
                                    rankedDetail = rankedDetail,
                                )
                            }
                            if (shelfDetail.chapterCount > 0) {
                                item(key = "toc_preview") {
                                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                                    DetailChapterPreview(
                                        chapters = uiState.chapterPreview,
                                        chapterCount = shelfDetail.chapterCount,
                                        lastChapterTitle = shelfDetail.lastChapterTitle,
                                        newChapterCount = shelfDetail.newChapterCount,
                                        currentIndex = shelfDetail.progressChapterIndex,
                                        onOpenToc = vm::openTocSheet,
                                        onReadChapter = { index -> onReadChapter(shelfDetail.book.id, index) },
                                    )
                                }
                            } else {
                                item(key = "toc_unavailable") {
                                    DetailUnavailableToc(stringResource(R.string.book_detail_toc_shelf_unavailable))
                                }
                            }
                            if (recentAnnotations.isNotEmpty()) {
                                item(key = "recent_annotations") {
                                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                                    DetailRecentAnnotations(
                                        items = recentAnnotations,
                                        onReadAnnotation = { index, offset -> onReadAnnotation(shelfDetail.book.id, index, offset) },
                                    )
                                }
                            }
                        } else if (rankedDetail != null) {
                            item(key = "ranked_decision") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                DetailRankedDecisionSection(book = rankedDetail.book, boardName = rankedDetail.boardName)
                                if (cleanedIntro.isNotBlank()) DetailIntroSection(intro = cleanedIntro)
                            }
                            rankedDetail.book.daoSearch?.let { edition ->
                                item(key = "dao_search_edition") {
                                    val handler = LocalUriHandler.current
                                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                                        Text(
                                            text = stringResource(R.string.dao_latest_chapter, edition.latestChapter),
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        edition.chapterCount?.let { count ->
                                            Text(
                                                stringResource(R.string.dao_chapter_count, count),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = colors.onSurfaceVariant,
                                            )
                                        }
                                        TextButton(onClick = {
                                            runCatching { handler.openUri(edition.url) }.onFailure {
                                                Toast.makeText(context, R.string.discovery_open_url_failed, Toast.LENGTH_SHORT).show()
                                            }
                                        }) { Text(stringResource(R.string.dao_source_link)) }
                                    }
                                }
                            }
                            item(key = "toc_unavailable") {
                                DetailUnavailableToc(stringResource(R.string.book_detail_toc_ranked_unavailable))
                            }
                        }

                        if (showSourceRow) item(key = "book_source") {
                            HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                            DetailBookSourceRow(
                                uiState = uiState,
                                onOpenSourceSheet = vm::openSourceSheet,
                                onOpenChangeSource = vm::openChangeSource,
                                onRetrySearch = vm::retrySourceSearch,
                            )
                        }

                        if (shelfDetail != null && cleanedIntro.isNotBlank()) item(key = "intro") {
                            HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                            DetailIntroSection(intro = cleanedIntro)
                        }

                        item(key = "insights") {
                            TextButton(onClick = { showInsights = true }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (rankedDetail != null) "作品评分、读者口碑与相似小说" else "全平台查找口碑与相似小说")
                            }
                        }
                        if (rankedDetail != null && hasExtraRankedDetailMetadata(rankedDetail.book)) {
                            item(key = "extra_metadata") {
                                HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                                DetailExtraRankedMetadataSection(book = rankedDetail.book)
                            }
                        }

                        if (rankedDetail != null && rankedDetail.book.supportsComments()) {
                            item(key = "reader_comments") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                BookDetailComments(
                                    book = rankedDetail.book,
                                    state = uiState.comments,
                                    onExpand = vm::setCommentsExpanded,
                                )
                            }
                        }

                    }

                    if (isScrolledPastHero) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .windowInsetsTopHeight(WindowInsets.statusBars)
                                .background(tokens.cardSurface),
                        )
                    }
                }

                DetailBottomBar(
                    uiState = uiState,
                    onReadBook = onReadBook,
                    onAddFirstAndRead = { vm.addFirstAndRead(onReadBook) },
                    onAddToShelf = { vm.addSelectedToShelf(openReaderAfter = false, onOpenReader = onReadBook) },
                    onOpenSourceSheet = vm::openSourceSheet,
                    onRetrySearch = vm::retrySourceSearch,
                    onStopSearch = vm::stopSourceSearch,
                    onManualSearch = {
                        val book = uiState.rankedDetail?.book
                        onManualSearch(listOfNotNull(book?.title, book?.author).filter { it.isNotBlank() }.joinToString(" "))
                    },
                    onManageSources = onManageSources,
                    onOpenToc = vm::openTocSheet,
                )
            }
        }
    }

    val matchedGroup = uiState.matchedGroup
    if (uiState.sourceSheetOpen && matchedGroup != null) {
        DetailSourcePickerSheet(
            group = matchedGroup,
            activeHit = uiState.activeHit,
            selectedHitMissing = uiState.selectedHitMissing,
            isAdding = uiState.isAdding,
            onDismiss = vm::dismissSourceSheet,
            onSelectHit = vm::selectHit,
            onConfirmAdd = { vm.addSelectedToShelf(openReaderAfter = false, onOpenReader = onReadBook) },
            onStartReading = { vm.addSelectedToShelf(openReaderAfter = true, onOpenReader = onReadBook) },
        )
    }

    val changeSourceState = uiState.changeSourceSearchState
    if (uiState.changeSourceSheetOpen && changeSourceState != null) {
        DetailChangeSourceSheet(
            searchState = changeSourceState,
            currentSourceId = uiState.currentSourceId,
            isChanging = uiState.isChangingSource,
            errorMessage = uiState.changeSourceError,
            onSelectHit = vm::selectChangeSource,
            onDismiss = vm::dismissChangeSource,
        )
    }

    val shelfDetailForToc = uiState.shelfDetail
    if (uiState.tocSheetOpen && shelfDetailForToc != null) {
        DetailTocBottomSheet(
            bookTitle = shelfDetailForToc.book.title,
            chapters = uiState.tocChapters,
            currentChapterIndex = shelfDetailForToc.progressChapterIndex,
            isLoading = uiState.tocLoading,
            errorMessage = uiState.tocError,
            onRetry = vm::openTocSheet,
            onDismiss = vm::dismissTocSheet,
            onSelectChapter = { chapterIndex ->
                vm.dismissTocSheet()
                onReadChapter(shelfDetailForToc.book.id, chapterIndex)
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTocBottomSheet(
    bookTitle: String,
    chapters: List<Chapter>,
    currentChapterIndex: Int?,
    isLoading: Boolean,
    errorMessage: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onSelectChapter: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var reversed by rememberSaveable(bookTitle) { mutableStateOf(false) }
    val displayChapters = remember(chapters, reversed) {
        if (reversed) chapters.asReversed() else chapters
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(chapters.size, currentChapterIndex) {
        val targetChapter = currentChapterIndex ?: return@LaunchedEffect
        val targetPos = displayChapters.indexOfFirst { it.index == targetChapter }
        if (targetPos >= 0) {
            listState.scrollToItem((targetPos - 2).coerceAtLeast(0))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.cardSurface,
    ) {
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.book_detail_toc_title),
            subtitle = if (chapters.isNotEmpty()) {
                stringResource(R.string.book_detail_toc_summary, chapters.size)
            } else {
                null
            },
            onDismiss = onDismiss,
            containerColor = tokens.cardSurface,
            headerActions = {
                if (chapters.isNotEmpty()) {
                    if (currentChapterIndex != null) {
                        TextButton(
                            onClick = {
                                val targetPos = displayChapters.indexOfFirst { it.index == currentChapterIndex }
                                if (targetPos >= 0) {
                                    scope.launch {
                                        listState.animateScrollToItem((targetPos - 2).coerceAtLeast(0))
                                    }
                                }
                            },
                            modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.book_detail_toc_locate_current),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }
                    TextButton(
                        onClick = { reversed = !reversed },
                        modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                    ) {
                        Text(
                            text = stringResource(
                                if (reversed) R.string.book_detail_toc_ascending else R.string.book_detail_toc_descending,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            },
        ) {
            when {
                isLoading -> {
                    YueJingLoadingState()
                }
                errorMessage != null && displayChapters.isEmpty() -> {
                    YueJingErrorState(
                        message = errorMessage,
                        onRetry = onRetry,
                        retryLabel = stringResource(R.string.library_browse_retry),
                    )
                }
                displayChapters.isEmpty() -> {
                    YueJingEmptyState(title = stringResource(R.string.book_detail_toc_empty))
                }
                else -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        ) {
                            items(displayChapters, key = { it.index }) { chapter ->
                                val isCurrent = currentChapterIndex != null && chapter.index == currentChapterIndex
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onSelectChapter(chapter.index) }
                                        .padding(horizontal = 4.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    if (!chapter.volumeTitle.isNullOrBlank()) {
                                        Text(
                                            text = chapter.volumeTitle.orEmpty(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        text = chapter.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrent) colors.primary else colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                            }
                        }
                        YueJingLazyListFastScroller(
                            listState = listState,
                            itemCount = displayChapters.size,
                            modifier = Modifier.align(Alignment.CenterEnd),
                            labelForIndex = { idx -> displayChapters.getOrNull(idx)?.title },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailProgressAndStatusStrip(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val sep = stringResource(R.string.discovery_meta_separator)
    val progressState = shelfDetail?.readingProgressState() ?: BookReadingProgressState.UNREAD

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (progressState) {
            BookReadingProgressState.ZERO_PERCENT,
            BookReadingProgressState.IN_PROGRESS,
            BookReadingProgressState.FINISHED,
            -> {
                val detail = shelfDetail!!
                val display = com.yuejing.reader.core.model.readingProgressDisplay(
                    detail.progressPercent, detail.book.readStatus, detail.book.lastReadAt != null,
                )
                val displayPercent = display.percent
                val chapterLabel = when {
                    !detail.progressChapterTitle.isNullOrBlank() ->
                        stringResource(R.string.book_detail_progress_reading, detail.progressChapterTitle!!)
                    detail.progressChapterIndex != null && detail.chapterCount > 0 ->
                        stringResource(R.string.book_detail_progress_chapter_num, detail.progressChapterIndex!! + 1)
                    progressState == BookReadingProgressState.FINISHED ->
                        stringResource(R.string.book_detail_progress_finished)
                    else -> stringResource(R.string.book_detail_progress_label)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = chapterLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (progressState == BookReadingProgressState.FINISHED) {
                            stringResource(R.string.book_detail_progress_finished)
                        } else if (display.belowOnePercent) {
                            stringResource(R.string.book_detail_progress_below_one)
                        } else {
                            stringResource(R.string.book_detail_progress_value, displayPercent)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { display.fraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = colors.primary,
                    trackColor = tokens.divider,
                    strokeCap = StrokeCap.Round,
                )
                val secondaryMeta = buildUnreadMetaTokens(detail, rankedDetail)
                if (secondaryMeta.isNotEmpty()) {
                    Text(
                        text = secondaryMeta.joinToString(sep),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            BookReadingProgressState.OPENED_NO_PROGRESS -> {
                Text(
                    text = stringResource(R.string.book_detail_opened_no_progress),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val metaTokens = buildUnreadMetaTokens(shelfDetail, rankedDetail)
                if (metaTokens.isNotEmpty()) {
                    DetailMetaChipsRow(metaTokens)
                }
            }

            BookReadingProgressState.UNREAD -> {
                Text(stringResource(R.string.book_detail_unread),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                val metaTokens = buildUnreadMetaTokens(shelfDetail, rankedDetail)
                if (metaTokens.isNotEmpty()) {
                    DetailMetaChipsRow(metaTokens)
                }
            }
        }
        shelfDetail?.book?.lastReadAt?.let { timestamp ->
            Text(
                text = stringResource(R.string.book_detail_last_read, formatLastRead(timestamp)),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailMetaChipsRow(metaTokens: List<String>) {
    val tokens = YueJingThemeTokens.extendedColors
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        metaTokens.forEach { label ->
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = tokens.tagChipText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(tokens.tagChipBackground, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun DetailChapterPreview(
    chapters: List<Chapter>,
    chapterCount: Int,
    lastChapterTitle: String?,
    newChapterCount: Int,
    currentIndex: Int?,
    onOpenToc: () -> Unit,
    onReadChapter: (Int) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Column(Modifier.fillMaxWidth().background(tokens.cardSurface)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenToc)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.book_detail_toc_title), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Spacer(Modifier.width(10.dp))
            Text(stringResource(R.string.book_detail_toc_summary, chapterCount),
                modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            Text(stringResource(R.string.book_detail_toc_all), style = MaterialTheme.typography.labelLarge,
                color = colors.primary)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
        }
        if (!lastChapterTitle.isNullOrBlank()) {
            Text(stringResource(R.string.online_search_latest_chapter, lastChapterTitle),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (newChapterCount > 0) {
            Text(stringResource(R.string.book_detail_new_chapters, newChapterCount),
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                style = MaterialTheme.typography.labelSmall, color = colors.primary)
        }
        if (chapters.isNotEmpty()) {
            chapters.forEach { chapter ->
                val current = chapter.index == currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                        .clickable { onReadChapter(chapter.index) }
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(chapter.title, modifier = Modifier.weight(1f),
                        style = if (current) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (current) colors.primary else colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (current) Text(stringResource(R.string.book_detail_current_chapter),
                        style = MaterialTheme.typography.labelSmall, color = colors.primary)
                }
                HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
            }
        }
    }
}

@Composable
private fun DetailUnavailableToc(reason: String) {
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, YueJingThemeTokens.extendedColors.divider)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.book_detail_toc_title), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailRecentAnnotations(items: List<RecentAnnotation>, onReadAnnotation: (Int, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Column(
        Modifier.fillMaxWidth().background(tokens.cardSurface).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.book_detail_recent_annotations), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        items.forEach { item ->
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onReadAnnotation(item.chapterIndex, item.charOffset) }
                    .background(tokens.pageBackground)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(if (item.isBookmark) R.string.book_detail_bookmark else R.string.book_detail_note),
                    style = MaterialTheme.typography.labelSmall, color = colors.primary,
                )
                Text(item.chapterTitle, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium, color = colors.onSurface, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (item.preview.isNotBlank()) Text(item.preview, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DetailIntroSection(
    intro: String,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(intro) { mutableStateOf(false) }
    var canExpand by remember(intro) { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.book_detail_intro_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Text(
            text = intro,
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 23.sp,
            color = colors.onSurfaceVariant,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result ->
                if (!expanded) {
                    canExpand = result.hasVisualOverflow
                }
            },
        )
        if (canExpand || expanded) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Text(
                    text = stringResource(
                        if (expanded) R.string.book_detail_collapse else R.string.book_detail_expand,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    modifier = Modifier
                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun buildUnreadMetaTokens(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
): List<String> {
    if (shelfDetail != null) {
        return if (shelfDetail.book.sourceType == SourceType.BOOK_SOURCE) {
            shelfDetail.kind
                ?.split(',', '，', '/', '·')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?.distinct()
                ?.take(3)
                .orEmpty()
        } else emptyList()
    }
    if (rankedDetail != null) {
        return listOfNotNull(
            rankedDetail.book.category.takeIf { it.isNotBlank() },
            rankedDetail.book.status.takeIf { it.isNotBlank() },
            stringResource(R.string.discovery_board_rank_tag, rankedDetail.boardName, rankedDetail.book.rank),
        ).distinct()
    }
    return emptyList()
}

@Composable
private fun sourceFormatLabel(sourceType: SourceType): String = when (sourceType) {
    SourceType.LOCAL_TXT -> stringResource(R.string.book_detail_format_txt)
    SourceType.LOCAL_EPUB -> stringResource(R.string.book_detail_format_epub)
    SourceType.WEBDAV -> stringResource(R.string.book_detail_format_webdav)
    SourceType.OPDS -> stringResource(R.string.book_detail_format_opds)
    SourceType.BOOK_SOURCE -> stringResource(R.string.book_detail_format_book_source)
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.US, "%.1f MB", mb)
}

internal fun formatLastRead(timestamp: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val locale = Locale.CHINA
    val target = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
    val today = java.util.Calendar.getInstance().apply { timeInMillis = nowMillis }
    val yesterday = (today.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    val isSameDay: (java.util.Calendar) -> Boolean = { day ->
        target.get(java.util.Calendar.YEAR) == day.get(java.util.Calendar.YEAR) &&
            target.get(java.util.Calendar.DAY_OF_YEAR) == day.get(java.util.Calendar.DAY_OF_YEAR)
    }
    val pattern = when {
        isSameDay(today) -> "'今天' HH:mm"
        isSameDay(yesterday) -> "'昨天' HH:mm"
        target.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR) -> "M月d日 HH:mm"
        else -> "yyyy年M月d日 HH:mm"
    }
    return SimpleDateFormat(pattern, locale).format(Date(timestamp))
}

private fun hasExtraRankedDetailMetadata(book: RankedBook): Boolean =
    book.category.isNotBlank() ||
        book.tags.isNotEmpty() ||
        book.favoriteCount != null ||
        book.nutritionCount != null ||
        book.protagonist.isNotBlank() ||
        book.viewpoint.isNotBlank() ||
        book.style.isNotBlank()

@Composable
private fun DetailRankedDecisionSection(book: RankedBook, boardName: String) {
    val colors = MaterialTheme.colorScheme
    val wordText = book.wordCountText.ifBlank {
        book.wordCount?.let { count ->
            if (count >= 10_000) String.format(Locale.US, "%.1f万字", count / 10_000.0) else "${count}字"
        }.orEmpty()
    }
    val summary = listOfNotNull(
        wordText.takeIf(String::isNotBlank),
        book.lastChapterUpdatedAt.takeIf(String::isNotBlank)?.let {
            "${stringResource(R.string.book_detail_last_updated_label)}：$it"
        },
        stringResource(R.string.discovery_board_rank_tag, boardName, book.rank),
        book.metricText.takeIf(String::isNotBlank),
    ).joinToString(stringResource(R.string.discovery_meta_separator))
    Text(summary, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailExtraRankedMetadataSection(book: RankedBook) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val sep = stringResource(R.string.discovery_meta_separator)
    var expanded by rememberSaveable(book.compositeId) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = YueJingSpacing.MinTouchTarget).clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.book_detail_extra_info), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
            Text(stringResource(if (expanded) R.string.book_detail_collapse else R.string.book_detail_expand),
                style = MaterialTheme.typography.labelMedium, color = colors.primary)
        }
        if (!expanded) return@Column
        val statsLine = listOfNotNull(
            book.category.takeIf(String::isNotBlank),
            book.favoriteCount?.let { "${stringResource(R.string.book_detail_favorite_label)} $it" },
            book.nutritionCount?.let { "${stringResource(R.string.book_detail_nutrition_label)} $it" },
        ).joinToString(sep)
        if (statsLine.isNotBlank()) {
            Text(
                text = statsLine,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        val infoLine = listOfNotNull(
            book.protagonist.takeIf { it.isNotBlank() },
            book.viewpoint.takeIf { it.isNotBlank() }?.let { "${stringResource(R.string.book_detail_viewpoint_label)}：$it" },
            book.style.takeIf { it.isNotBlank() }?.let { "${stringResource(R.string.book_detail_style_label)}：$it" },
        ).joinToString(sep)
        if (infoLine.isNotBlank()) {
            Text(
                text = infoLine,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }

        if (book.tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                book.tags.take(12).forEach { tag ->
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = tokens.tagChipText,
                        modifier = Modifier
                            .background(tokens.tagChipBackground, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}
