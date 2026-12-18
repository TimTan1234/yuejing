package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import com.yuejing.reader.core.model.sourceKindLabels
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
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.launch
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingErrorState
import com.yuejing.reader.core.designsystem.component.YueJingLazyListFastScroller
import com.yuejing.reader.core.designsystem.component.YueJingLoadingState
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.catalogInfo
import com.yuejing.reader.core.model.chapterPercent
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
import com.yuejing.reader.core.data.CatalogFilters
import com.yuejing.reader.core.data.CatalogQuery
import com.yuejing.reader.core.data.InsightBook
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import com.yuejing.reader.core.model.isLocalFile
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Date
import java.text.SimpleDateFormat

@Composable
fun BookDetailScreen(
    onBack: () -> Unit,
    onOpenRankedBook: (String) -> Unit,
    onReadBook: (String) -> Unit,
    onReadChapter: (bookId: String, chapterIndex: Int) -> Unit,
    onReadAnnotation: (bookId: String, chapterIndex: Int, charOffset: Int) -> Unit,
    modifier: Modifier = Modifier,
    onManualSearch: (String) -> Unit = {},
    onManageSources: () -> Unit = {},
    onOpenWork: (BookDetailRoute) -> Unit = {},
    onFindBooks: (String) -> Unit = {},
) {
    val vm: BookDetailViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    fun searchByTitle() {
        val title = uiState.rankedDetail?.book?.title ?: uiState.work?.title ?: return
        vm.stopSourceSearch()
        onManualSearch(title.trim())
    }
    val openWork: (InsightBook) -> Unit = { onOpenWork(workRoute(it)) }
    var showInsights by rememberSaveable { mutableStateOf(false) }
    var authorQuery by rememberSaveable { mutableStateOf("") }
    if (authorQuery.isNotEmpty()) InsightPanel(vm.insights, authorQuery, authorSearch = true,
        onDismiss = { authorQuery = "" }, onSources = onManualSearch, onOpen = openWork)
    val session by vm.insights.sessionRevision.collectAsStateWithLifecycle()
    val connected = remember(session) { vm.insights.connected }
    val ranked = uiState.rankedDetail?.book
    val platformKey = uiState.work?.let { "${it.source}:${it.id}" } ?: ranked?.compositeId ?: uiState.shelfDetail?.platformKey
    val tracks by vm.insights.tracks.collectAsStateWithLifecycle()
    val known = platformKey != null
    // For a known book the panel only asks for the access code.
    val searchOpen = showInsights && !(known && connected)
    if (searchOpen) InsightPanel(vm.insights, uiState.shelfDetail?.book?.title ?: ranked?.title ?: uiState.work?.title.orEmpty(),
        onDismiss = { showInsights = false }, onSources = onManualSearch, onOpen = openWork)
    val listState = rememberLazyListState()
    var insightsSeen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.key == "insights" } }.first { it }
        insightsSeen = true
    }
    var insightsAttempt by remember { mutableIntStateOf(0) }
    val edition = rememberEdition(vm, platformKey?.substringBefore(':'), platformKey?.substringAfter(':'),
        prefetch = uiState.work == null, paused = searchOpen || authorQuery.isNotEmpty(), seen = insightsSeen, attempt = insightsAttempt)
    val work = uiState.work?.let { row -> edition.profile?.let { it.copy(cover = it.cover.ifBlank { row.cover }) } ?: row }
    fun findByTag(tag: String) {
        val source = edition.profile?.source ?: return
        onFindBooks(Json.encodeToString(CatalogQuery(source, CatalogFilters(tags = listOf(tag)))))
    }
    val context = LocalContext.current
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val isLightSurface = tokens.cardSurface.luminance() > 0.5f
    val density = LocalDensity.current
    val collapseAt = WindowInsets.statusBars.getTop(density) + with(density) { 80.dp.roundToPx() }

    // Refresh progress & current chapter when returning from ReaderScreen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refreshShelfDetail()
    }

    val hasHeroContent = !uiState.isLoading && (uiState.shelfDetail != null || known)
    val isScrolledPastHero by remember(collapseAt, hasHeroContent) {
        derivedStateOf {
            if (!hasHeroContent) return@derivedStateOf true
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) return@derivedStateOf false
            val headerItem = visible.firstOrNull { it.key == "header" }
            if (headerItem == null) {
                listState.firstVisibleItemIndex >= 1
            } else {
                (headerItem.offset + headerItem.size) <= collapseAt
            }
        }
    }

    val showSummary by remember(listState, density) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 ||
            listState.firstVisibleItemScrollOffset >= with(density) { 64.dp.roundToPx() } }
    }
    ReportStatusBarAppearance(
        routeKey = SystemBarRouteKeys.BOOK_DETAIL,
        darkIcons = if (isScrolledPastHero) isLightSurface else false,
    )

    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(vm, view) {
        vm.toastEvents.collect { msg ->
            if (msg == BookDetailViewModel.ADDED_SIGNAL) {
                view.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            }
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

            uiState.shelfDetail == null && !known -> {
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
                val rankedDetail = uiState.rankedDetail?.let { ranked ->
                    ranked.copy(book = ranked.book.copy(
                        category = shelfDetail?.kind ?: ranked.book.category,
                        status = shelfDetail?.status ?: ranked.book.status,
                    ))
                }

                val title = shelfDetail?.book?.title ?: rankedDetail?.book?.title ?: work!!.title
                val author = shelfDetail?.book?.author ?: rankedDetail?.book?.author ?: work!!.author
                val coverModel = resolveDetailCoverModel(
                    shelfDetail = shelfDetail,
                    rankedDetail = rankedDetail,
                ) ?: work?.cover?.takeIf { it.isNotBlank() }
                val rawIntro = shelfDetail?.intro ?: rankedDetail?.book?.intro?.takeIf { it.isNotBlank() } ?: work?.intro
                val isRankedIntro = shelfDetail?.intro == null && rankedDetail != null
                val cleanedIntro = remember(rawIntro, title, isRankedIntro) {
                    if (isRankedIntro) rankedIntro(rawIntro, title) else cleanIntro(rawIntro, title)
                }
                val showSourceRow = (shelfDetail != null && shelfDetail.book.sourceType == SourceType.BOOK_SOURCE) ||
                    (shelfDetail == null && known) || uiState.originalSiteInSourceRow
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
                        listOf(platform, detail.book.category.takeIf { it.isNotBlank() },
                            if (uiState.existingBookId != null) stringResource(R.string.book_detail_on_shelf_check) else null)
                            .filterNotNull().joinToString(stringResource(R.string.discovery_meta_separator))
                    } ?: listOfNotNull(work?.platform, work?.genre?.takeIf { it.isNotBlank() })
                        .joinToString(stringResource(R.string.discovery_meta_separator))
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
                            Box {
                                DetailHeader(
                                    title = title,
                                    author = author,
                                    coverModel = coverModel,
                                    meta = headerMeta,
                                    rankedId = rankedDetail?.book?.compositeId,
                                    interactive = !showSummary,
                                    onAuthor = { authorQuery = author },
                                    scrollOffset = { listState.firstVisibleItemScrollOffset },
                                )
                                if (isScrolledPastHero) Box(Modifier.matchParentSize().background(tokens.cardSurface))
                            }
                        }

                        if (shelfDetail != null) {
                            item(key = "shelf_decision") {
                                DetailProgressAndStatusStrip(
                                    shelfDetail = shelfDetail,
                                    rankedDetail = rankedDetail,
                                )
                            }
                            if (cleanedIntro.isNotBlank()) item(key = "intro") {
                                HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                                DetailIntroSection(intro = cleanedIntro)
                            }
                            shelfDetail.metadataPlatform?.let { platform ->
                                item(key = "metadata_source") {
                                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                        val label = shelfDetail.metadataName?.let { "资料来自$it" }
                                            ?: stringResource(if (platform == "jjwxc") R.string.metadata_jinjiang else R.string.metadata_other)
                                        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        shelfDetail.metadataUrl?.let { url ->
                                            val source = InsightBook(platform, "", shelfDetail.platformKey.orEmpty().substringAfter(':'), url, title)
                                            if (source.validLink()) Credit(source)
                                        }
                                    }
                                }
                            }
                            tracks[shelfDetail.platformKey ?: platformKey]?.let { track ->
                                track.credit()?.let { source ->
                                    item(key = "platform_updates") {
                                        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(track.label, style = MaterialTheme.typography.bodySmall)
                                            Credit(source)
                                        }
                                    }
                                }
                            }
                            if (shelfDetail.chapterCount > 0) {
                                item(key = "toc_preview") {
                                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                                    DetailChapterPreview(
                                        chapterCount = shelfDetail.chapterCount,
                                        onOpenToc = vm::openTocSheet,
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
                        }
                        if (rankedDetail != null) {
                            item(key = "ranked_decision") {
                                val base = rankedDetail.book
                                DetailRankedDecisionSection(book = base.copy(
                                    tags = (base.tags + edition.profile?.tags.orEmpty()).distinct(),
                                ), boardName = rankedDetail.boardName, searchable = edition.profile?.tags.orEmpty(), onTag = ::findByTag)
                                if (shelfDetail == null && cleanedIntro.isNotBlank()) DetailIntroSection(intro = cleanedIntro, showHeading = false)
                            }
                        }
                        if (work != null) item(key = "work") {
                            DetailFacts(
                                stats = listOfNotNull(
                                    work.words?.takeIf { it > 0 }?.let { "${amount(it)}字" to stringResource(R.string.book_detail_word_count_label) },
                                    work.status.takeIf(String::isNotBlank)?.let { it to stringResource(R.string.book_detail_status_label) },
                                    work.score?.let { "$it" to "平台评分" },
                                ),
                                details = emptyList(), tags = work.tags, searchable = work.tags, onTag = ::findByTag,
                            )
                            if (shelfDetail == null && cleanedIntro.isNotBlank()) DetailIntroSection(intro = cleanedIntro, showHeading = false)
                        }
                        if (known && shelfDetail == null) {
                            val live = edition.profile
                            if (live != null && live.chapter.isNotBlank()) {
                                item(key = "live_chapter") {
                                    DetailUnavailableToc(listOfNotNull(live.chapters?.let { "共 ${it} 章" }, live.chapter).joinToString(" · "))
                                }
                            } else {
                                rankedDetail?.book?.daoSearch?.let { edition ->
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
                                if (rankedDetail != null) item(key = "toc_unavailable") {
                                    DetailUnavailableToc(stringResource(R.string.book_detail_toc_ranked_unavailable))
                                }
                            }
                        }

                        if (showSourceRow && (shelfDetail != null || uiState.searchAttempted || uiState.matchedGroup != null)) item(key = "book_source") {
                            HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                            DetailBookSourceRow(
                                uiState = uiState,
                                onOpenSourceSheet = vm::openSourceSheet,
                                onOpenChangeSource = vm::openChangeSource,
                                onContinue = vm::continueSearch,
                                onStop = vm::stopSourceSearch,
                                onRetry = vm::retrySourceSearch,
                                onManualSearch = ::searchByTitle,
                            )
                        }

                        item(key = "insights") {
                            platformKey?.let { key ->
                                Row(Modifier.padding(horizontal = 8.dp)) {
                                    TextButton({ onFindBooks(com.yuejing.reader.core.data.relatedQuery(key, title)) }) {
                                        Text("找类似的书")
                                    }
                                    edition.profile?.listCount?.takeIf { it > 0 && key.substringBefore(':') !in setOf("shuqi", "zongheng") }?.let {
                                        TextButton({ onFindBooks(com.yuejing.reader.core.data.relatedQuery(key, title, "lists")) }) {
                                            Text("收录于 ${amount(it)} 个书单")
                                        }
                                    }
                                }
                            }
                            InlineReputation(edition, known, connected, { showInsights = true }, { insightsAttempt++ }, openWork)
                        }
                        if (rankedDetail != null && hasExtraRankedDetailMetadata(rankedDetail.book)) {
                            item(key = "extra_metadata") {
                                HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, tokens.divider)
                                DetailExtraRankedMetadataSection(book = rankedDetail.book)
                            }
                        }

                        if (rankedDetail != null && rankedDetail.sameAuthor.isNotEmpty()) {
                            item(key = "same_author") {
                                RelatedBooks(rankedDetail.copy(related = rankedDetail.sameAuthor), onOpenRankedBook, "作者其他作品")
                            }
                        }
                        if (rankedDetail != null && rankedDetail.related.isNotEmpty()) {
                            item(key = "related_books") {
                                RelatedBooks(rankedDetail, onOpenRankedBook)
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

                    val shareUrl = rankedDetail?.book?.safePlatformUrl() ?: work?.url
                    DetailToolbar(isScrolledPastHero, showSummary, shareUrl?.let { url ->
                        {
                            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(android.content.Intent.EXTRA_TEXT, "《$title》 $author\n$url")
                            }
                            context.startActivity(android.content.Intent.createChooser(intent, "分享作品"))
                        }
                    }, title, headerMeta, coverModel, onBack,
                        onEdit = if (shelfDetail?.book?.sourceType?.isLocalFile == true) vm::editLocalBook else null,
                    )
                }

                DetailBottomBar(
                    uiState = uiState,
                    onReadBook = onReadBook,
                    onAddFirstAndRead = { vm.addFirstAndRead(onReadBook) },
                    onAddToShelf = { vm.addSelectedToShelf(openReaderAfter = false, onOpenReader = onReadBook) },
                    onOpenSourceSheet = vm::openSourceSheet,
                    onRetrySearch = vm::retrySourceSearch,
                    onStopSearch = vm::stopSourceSearch,
                    onManualSearch = ::searchByTitle,
                    onManageSources = onManageSources,
                    onOpenToc = vm::openTocSheet,
                )
            }
        }
    }

    uiState.editor?.let { editor ->
        LocalBookEditor(editor, onSave = vm::saveLocalBook, onDismiss = vm::dismissEditor)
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
            currentPercent = chapterPercent(shelfDetailForToc.progressPercent,
                shelfDetailForToc.progressChapterIndex, shelfDetailForToc.chapterCount),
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
    currentPercent: Int?,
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
            onDismiss = rememberSheetClose(sheetState, onDismiss),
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
                                    val info = chapter.catalogInfo(currentPercent.takeIf { isCurrent })
                                    if (info.isNotEmpty()) Text(info, color = colors.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall)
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
                    drawStopIndicator = {},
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
    chapterCount: Int,
    onOpenToc: () -> Unit,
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
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun DetailUnavailableToc(reason: String) {
    HorizontalDivider(Modifier.padding(horizontal = 20.dp), 0.5.dp, YueJingThemeTokens.extendedColors.divider)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.book_detail_toc_title), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Text(reason, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun DetailIntroSection(intro: String, showHeading: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable(intro) { mutableStateOf(false) }
    var canExpand by remember(intro) { mutableStateOf(false) }
    val preview = remember(intro) {
        intro.lineSequence().map { it.trim() }.filter { it.isNotBlank() && it != "*" }.joinToString("\n")
    }
    val toggle = stringResource(if (expanded) R.string.book_detail_collapse else R.string.book_detail_expand)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showHeading) Text(stringResource(R.string.book_detail_intro_title),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Row(Modifier.fillMaxWidth().clickable(enabled = expanded || canExpand, onClickLabel = toggle) {
            expanded = !expanded
        }, verticalAlignment = Alignment.Bottom) {
            Text(
                text = if (expanded) intro else preview,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 23.sp,
                color = colors.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) canExpand = it.hasVisualOverflow },
            )
            if (expanded || canExpand) Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = toggle, tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun buildUnreadMetaTokens(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
): List<String> {
    if (shelfDetail != null) {
        val categories = sourceKindLabels(shelfDetail.kind ?: rankedDetail?.book?.category).take(2)
        return categories + listOfNotNull(shelfDetail.status?.takeIf { rankedDetail == null })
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
    book.tags.size > 5 ||
        book.favoriteCount != null ||
        book.nutritionCount != null ||
        book.protagonist.isNotBlank() ||
        book.viewpoint.isNotBlank() ||
        book.style.isNotBlank()

@Composable
private fun DetailRankedDecisionSection(book: RankedBook, boardName: String, searchable: List<String>, onTag: (String) -> Unit) {
    val wordText = book.wordCountText.ifBlank {
        book.wordCount?.let { count ->
            if (count >= 10_000) String.format(Locale.US, "%.1f万字", count / 10_000.0) else "${count}字"
        }.orEmpty()
    }
    val stats = buildList {
        if (wordText.isNotBlank()) add(wordText to stringResource(R.string.book_detail_word_count_label))
        if (book.status.isNotBlank()) add(book.status to stringResource(R.string.book_detail_status_label))
        if (book.rank > 0 && boardName.isNotBlank()) add("No. ${book.rank}" to boardName)
    }
    val details = listOfNotNull(
        book.metricText.takeUnless { it.trim() == wordText }?.let {
            rankedMetric(book.platform, boardName, it)
        },
        book.lastChapterUpdatedAt.takeIf(String::isNotBlank)?.let {
            "${stringResource(R.string.book_detail_last_updated_label)} $it"
        },
    )
    DetailFacts(stats, details, book.tags.take(5), searchable, onTag)
}

/** Tags in [searchable] open the find-books page; the others are only labels. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailFacts(stats: List<Pair<String, String>>, details: List<String>, tags: List<String>,
                        searchable: List<String>, onTag: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (stats.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            stats.forEachIndexed { index, (value, label) ->
                if (index > 0) Spacer(Modifier.width(1.dp).height(26.dp).background(tokens.divider))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface)
                    Text(label, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        if (details.isNotEmpty()) Text(details.joinToString(stringResource(R.string.discovery_meta_separator)),
            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { tag ->
                Text(tag, style = MaterialTheme.typography.bodySmall, color = tokens.tagChipText,
                    modifier = Modifier.clip(CircleShape).background(tokens.tagChipBackground)
                        .then(if (tag in searchable) Modifier.clickable { onTag(tag) } else Modifier)
                        .padding(horizontal = 10.dp, vertical = if (tag in searchable) 8.dp else 4.dp))
            }
        }
    }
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

        if (book.tags.size > 5) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                book.tags.drop(5).forEach { tag ->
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

@Composable
private fun RelatedBooks(detail: RankedBookDetail, onOpen: (String) -> Unit, heading: String? = null) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val sameCategory = detail.book.category.isNotBlank() && detail.related.all { it.category == detail.book.category }
    Spacer(Modifier.fillMaxWidth().height(8.dp).background(tokens.pageBackground))
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(heading ?: stringResource(if (sameCategory) R.string.detail_same_category else R.string.detail_same_board),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            detail.related.forEach { book ->
                Column(Modifier.weight(1f).clickable { onOpen(book.compositeId) },
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DiscoveryCover(book, Modifier.fillMaxWidth())
                    Text(book.title, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, color = colors.onSurface)
                    Text(book.wordCountText.ifBlank { book.author }, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
            }
            repeat(4 - detail.related.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}
