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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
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
import com.yuejing.reader.core.designsystem.theme.ReportStatusBarAppearance
import com.yuejing.reader.core.designsystem.theme.SystemBarRouteKeys
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.DiscoveryPlatform
import com.yuejing.reader.core.model.RankedBook
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun BookDetailScreen(
    onBack: () -> Unit,
    onReadBook: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: BookDetailViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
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
                else -> msg.ifBlank { context.getString(R.string.online_detail_add_failed) }
            }
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose { vm.cancelSearch() }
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
                    (shelfDetail == null && rankedDetail != null && rankedDetail.book.platform == DiscoveryPlatform.QIDIAN)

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
                                onBack = onBack,
                            )
                        }

                        item(key = "progress_or_status") {
                            DetailProgressAndStatusStrip(
                                shelfDetail = shelfDetail,
                                rankedDetail = rankedDetail,
                            )
                        }

                        if (showSourceRow) {
                            item(key = "book_source") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                DetailBookSourceRow(
                                    uiState = uiState,
                                    onOpenSourceSheet = vm::openSourceSheet,
                                    onRetrySearch = vm::retrySourceSearch,
                                )
                            }
                        }

                        if (rankedDetail != null && hasExtraRankedDetailMetadata(rankedDetail.book)) {
                            item(key = "ranked_extra_meta") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                DetailExtraRankedMetadataSection(book = rankedDetail.book)
                            }
                        }

                        if (cleanedIntro.isNotBlank()) {
                            item(key = "intro") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                DetailIntroSection(
                                    intro = cleanedIntro,
                                )
                            }
                        }

                        if (shelfDetail != null && shelfDetail.chapterCount > 0) {
                            item(key = "toc") {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 20.dp),
                                    thickness = 0.5.dp,
                                    color = tokens.divider,
                                )
                                DetailTocRow(
                                    chapterCount = shelfDetail.chapterCount,
                                    lastChapterTitle = shelfDetail.lastChapterTitle,
                                    newChapterCount = shelfDetail.newChapterCount,
                                    onClick = { onReadBook(shelfDetail.book.id) },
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
                val rawPercent = when (progressState) {
                    BookReadingProgressState.FINISHED -> 100f
                    else -> (detail.progressPercent ?: 0f).coerceIn(0f, 100f)
                }
                val displayPercent = rawPercent.roundToInt().coerceIn(0, 100)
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
                        } else {
                            stringResource(R.string.book_detail_progress_value, displayPercent)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { (displayPercent / 100f).coerceIn(0f, 1f) },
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
                val metaTokens = buildUnreadMetaTokens(shelfDetail, rankedDetail)
                if (metaTokens.isNotEmpty()) {
                    DetailMetaChipsRow(metaTokens)
                }
            }
        }
    }
}

@Composable
private fun DetailMetaChipsRow(metaTokens: List<String>) {
    val tokens = YueJingThemeTokens.extendedColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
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
private fun DetailIntroSection(
    intro: String,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    var canExpand by remember { mutableStateOf(false) }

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
            maxLines = if (expanded) Int.MAX_VALUE else 4,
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
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { expanded = !expanded }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DetailTocRow(
    chapterCount: Int,
    lastChapterTitle: String?,
    newChapterCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = YueJingSpacing.MinTouchTarget)
            .background(tokens.cardSurface)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.book_detail_toc_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        Spacer(modifier = Modifier.width(12.dp))
        val summary = if (!lastChapterTitle.isNullOrBlank()) {
            stringResource(R.string.book_detail_toc_summary_latest, chapterCount, lastChapterTitle)
        } else {
            stringResource(R.string.book_detail_toc_summary, chapterCount)
        }
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (newChapterCount > 0) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.book_detail_new_chapters, newChapterCount),
                style = MaterialTheme.typography.labelSmall,
                color = colors.primary,
                fontWeight = FontWeight.Medium,
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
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
        } else {
            listOfNotNull(
                sourceFormatLabel(shelfDetail.book.sourceType),
                shelfDetail.fileSize?.let(::formatFileSize)?.takeIf { it.isNotBlank() },
            )
        }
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

private fun hasExtraRankedDetailMetadata(book: RankedBook): Boolean =
    book.tags.isNotEmpty() ||
        book.wordCountText.isNotBlank() ||
        book.wordCount != null ||
        book.favoriteCount != null ||
        book.nutritionCount != null ||
        book.protagonist.isNotBlank() ||
        book.viewpoint.isNotBlank() ||
        book.style.isNotBlank() ||
        book.lastChapterUpdatedAt.isNotBlank()

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailExtraRankedMetadataSection(book: RankedBook) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val sep = stringResource(R.string.discovery_meta_separator)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val wordText = book.wordCountText.ifBlank {
            book.wordCount?.let { count ->
                if (count >= 10_000) String.format(Locale.US, "%.1f万字", count / 10_000.0) else "${count}字"
            }.orEmpty()
        }
        val statsLine = listOfNotNull(
            wordText.takeIf { it.isNotBlank() }?.let { "${stringResource(R.string.book_detail_word_count_label)} $it" },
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

        if (book.lastChapterUpdatedAt.isNotBlank()) {
            Text(
                text = "${stringResource(R.string.book_detail_last_updated_label)}：${book.lastChapterUpdatedAt}",
                style = MaterialTheme.typography.labelSmall,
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
