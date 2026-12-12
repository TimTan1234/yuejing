package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.ShelfBookDetail
import com.yuejing.reader.core.model.SourceType
import java.io.File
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

    LaunchedEffect(vm) {
        vm.toastEvents.collect { msg ->
            val text = when (msg) {
                BookDetailViewModel.ADDED_SIGNAL -> context.getString(R.string.online_detail_added_toast)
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
                val intro = shelfDetail?.intro ?: rankedDetail?.book?.intro?.takeIf { it.isNotBlank() }

                val subtitleMeta = buildDetailSubtitleMeta(shelfDetail, rankedDetail)

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    item(key = "header_and_stats") {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            DetailHeader(
                                title = title,
                                author = author,
                                subtitleMeta = subtitleMeta,
                                coverModel = coverModel,
                                onBack = onBack,
                            )
                        }
                        DetailStatsBar(
                            shelfDetail = shelfDetail,
                            rankedDetail = rankedDetail,
                            modifier = Modifier
                                .fillMaxWidth()
                                .offset(y = (-16).dp),
                        )
                    }

                    item(key = "tags") {
                        DetailTagRow(
                            shelfDetail = shelfDetail,
                            rankedDetail = rankedDetail,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                    }

                    if (!intro.isNullOrBlank()) {
                        item(key = "intro") {
                            DetailIntroCard(
                                intro = intro,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }

                    if (shelfDetail != null && shelfDetail.chapterCount > 0) {
                        item(key = "toc") {
                            DetailTocCard(
                                chapterCount = shelfDetail.chapterCount,
                                lastChapterTitle = shelfDetail.lastChapterTitle,
                                newChapterCount = shelfDetail.newChapterCount,
                                onClick = { onReadBook(shelfDetail.book.id) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                            )
                        }
                    }
                }

                DetailBottomBar(
                    uiState = uiState,
                    onReadBook = onReadBook,
                    onAddFirstAndRead = { vm.addFirstAndRead(onReadBook) },
                    onAddToShelf = { vm.addSelectedToShelf(openReaderAfter = false, onOpenReader = onReadBook) },
                    onOpenSourceSheet = vm::openSourceSheet,
                )
            }
        }
    }

    val matchedGroup = uiState.matchedGroup
    if (uiState.sourceSheetOpen && matchedGroup != null) {
        DetailSourcePickerSheet(
            group = matchedGroup,
            selectedHitIndex = uiState.selectedHitIndex,
            isAdding = uiState.isAdding,
            onDismiss = vm::dismissSourceSheet,
            onSelectHit = vm::selectHit,
            onConfirmAdd = { vm.addSelectedToShelf(openReaderAfter = false, onOpenReader = onReadBook) },
            onStartReading = { vm.addSelectedToShelf(openReaderAfter = true, onOpenReader = onReadBook) },
        )
    }
}

@Composable
private fun DetailHeader(
    title: String,
    author: String,
    subtitleMeta: String,
    coverModel: Any?,
    onBack: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.detailHeaderBackdrop),
    ) {
        if (coverModel != null) {
            AsyncImage(
                model = coverModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .scale(1.18f)
                    .blur(22.dp),
            )
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            tokens.detailHeaderScrimTop,
                            tokens.detailHeaderScrimBottom,
                        ),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(bottom = 32.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.library_back),
                        tint = tokens.detailHeaderOnSurface,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DetailCover(
                    title = title,
                    coverModel = coverModel,
                    modifier = Modifier.width(96.dp),
                )
                Spacer(modifier = Modifier.width(16.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = title,
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.detailHeaderOnSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = author.ifBlank { stringResource(R.string.online_detail_author_unknown) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.detailHeaderSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleMeta.isNotBlank()) {
                        Text(
                            text = subtitleMeta,
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.detailHeaderSecondary,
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
private fun DetailStatsBar(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme

    val cols: List<Pair<String, String>> = when {
        shelfDetail != null && shelfDetail.book.sourceType == SourceType.BOOK_SOURCE -> listOf(
            stringResource(R.string.book_detail_chapters_value, shelfDetail.chapterCount) to
                stringResource(R.string.book_detail_chapters_label),
            (shelfDetail.sourceName ?: stringResource(R.string.book_detail_format_book_source)) to
                stringResource(R.string.book_detail_source_label),
            stringResource(R.string.book_detail_progress_value, shelfDetail.progressPercent.roundToInt().coerceIn(0, 100)) to
                stringResource(R.string.book_detail_progress_label),
        )

        shelfDetail != null -> listOf(
            stringResource(R.string.book_detail_chapters_value, shelfDetail.chapterCount) to
                stringResource(R.string.book_detail_chapters_label),
            sourceFormatLabel(shelfDetail.book.sourceType) to
                stringResource(R.string.book_detail_format_label),
            stringResource(R.string.book_detail_progress_value, shelfDetail.progressPercent.roundToInt().coerceIn(0, 100)) to
                stringResource(R.string.book_detail_progress_label),
        )

        else -> {
            val ranked = rankedDetail!!
            listOf(
                stringResource(R.string.discovery_board_rank_tag, ranked.boardName, ranked.book.rank) to
                    stringResource(R.string.book_detail_board_rank_label),
                ranked.book.category.ifBlank { "—" } to
                    stringResource(R.string.book_detail_category_label),
                ranked.book.status.ifBlank { "—" } to
                    stringResource(R.string.book_detail_status_label),
            )
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = tokens.pageBackground,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = tokens.cardSurface,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatColumn(cols[0].first, cols[0].second, Modifier.weight(1f))
                VerticalDivider(
                    modifier = Modifier.height(28.dp),
                    thickness = 0.5.dp,
                    color = tokens.divider,
                )
                StatColumn(cols[1].first, cols[1].second, Modifier.weight(1f))
                VerticalDivider(
                    modifier = Modifier.height(28.dp),
                    thickness = 0.5.dp,
                    color = tokens.divider,
                )
                StatColumn(cols[2].first, cols[2].second, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun StatColumn(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun DetailTagRow(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors

    val accentTag: String? = when {
        rankedDetail != null -> stringResource(
            R.string.discovery_board_rank_tag,
            rankedDetail.boardName,
            rankedDetail.book.rank,
        )
        shelfDetail?.book?.sourceType == SourceType.BOOK_SOURCE -> shelfDetail.sourceName
        shelfDetail != null -> sourceFormatLabel(shelfDetail.book.sourceType)
        else -> null
    }
    val secondaryTags = buildList {
        val category = shelfDetail?.kind ?: rankedDetail?.book?.category
        if (!category.isNullOrBlank()) add(category)
        val status = rankedDetail?.book?.status
        if (!status.isNullOrBlank()) add(status)
    }

    if (accentTag == null && secondaryTags.isEmpty()) return

    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!accentTag.isNullOrBlank()) {
            Surface(
                shape = CircleShape,
                color = colors.primary.copy(alpha = 0.12f),
                border = BorderStroke(0.8.dp, colors.primary),
            ) {
                Text(
                    text = accentTag,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        secondaryTags.forEach { tag ->
            Surface(
                shape = CircleShape,
                color = tokens.tagChipBackground,
            ) {
                Text(
                    text = tag,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.tagChipText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DetailIntroCard(
    intro: String,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    var canExpand by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = tokens.cardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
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
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailTocCard(
    chapterCount: Int,
    lastChapterTitle: String?,
    newChapterCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = tokens.cardSurface,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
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
}

@Composable
private fun DetailBottomBar(
    uiState: BookDetailUiState,
    onReadBook: (String) -> Unit,
    onAddFirstAndRead: () -> Unit,
    onAddToShelf: () -> Unit,
    onOpenSourceSheet: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    Surface(
        color = tokens.cardSurface,
        shadowElevation = 8.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val shelfDetail = uiState.shelfDetail
                if (shelfDetail != null) {
                    Text(
                        text = stringResource(R.string.book_detail_on_shelf_check),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    val hasRead = shelfDetail.progressPercent > 0f || shelfDetail.book.lastReadAt != null
                    Button(
                        onClick = { onReadBook(shelfDetail.book.id) },
                        shape = CircleShape,
                        modifier = Modifier.height(44.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (hasRead) R.string.book_detail_read_continue else R.string.book_detail_read_now,
                            ),
                        )
                    }
                } else {
                    val ranked = uiState.rankedDetail
                    val matchedGroup = uiState.matchedGroup
                    when {
                        matchedGroup != null -> {
                            OutlinedButton(
                                onClick = onAddToShelf,
                                enabled = !uiState.isAdding,
                                shape = CircleShape,
                                modifier = Modifier.height(44.dp),
                            ) {
                                Text(stringResource(R.string.online_detail_add_to_shelf))
                            }
                            TextButton(
                                onClick = onOpenSourceSheet,
                                enabled = !uiState.isAdding,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.online_search_source_count,
                                        matchedGroup.hits.size,
                                    ),
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Button(
                                onClick = onAddFirstAndRead,
                                enabled = !uiState.isAdding,
                                shape = CircleShape,
                                modifier = Modifier.height(44.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                            ) {
                                if (uiState.isAdding) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.onPrimary,
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                Text(stringResource(R.string.book_detail_read_now))
                            }
                        }

                        !uiState.searchFinished -> {
                            Button(
                                onClick = {},
                                enabled = false,
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.book_detail_searching_sources,
                                        uiState.doneSources,
                                        uiState.totalSources,
                                    ),
                                )
                            }
                        }

                        else -> {
                            if (ranked != null) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            uriHandler.openUri("https://www.qidian.com/book/${ranked.book.id}/")
                                        }.onFailure {
                                            Toast.makeText(
                                                context,
                                                context.getString(R.string.discovery_open_url_failed),
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    shape = CircleShape,
                                    modifier = Modifier.height(44.dp),
                                ) {
                                    Text(stringResource(R.string.discovery_view_source))
                                }
                            }
                            Button(
                                onClick = {},
                                enabled = false,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp),
                            ) {
                                Text(stringResource(R.string.book_detail_no_sources))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSourcePickerSheet(
    group: OnlineSearchGroup,
    selectedHitIndex: Int,
    isAdding: Boolean,
    onDismiss: () -> Unit,
    onSelectHit: (Int) -> Unit,
    onConfirmAdd: () -> Unit,
    onStartReading: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.cardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.online_detail_sources_title, group.hits.size),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                group.hits.forEachIndexed { index, hit ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isAdding) { onSelectHit(index) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = index == selectedHitIndex,
                            onClick = if (isAdding) null else {
                                { onSelectHit(index) }
                            },
                            enabled = !isAdding,
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp),
                        ) {
                            Text(
                                text = hit.sourceName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!hit.lastChapter.isNullOrBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.online_search_latest_chapter,
                                        hit.lastChapter.orEmpty(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
            if (isAdding) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onConfirmAdd,
                    enabled = !isAdding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.online_detail_add_to_shelf))
                }
                Button(
                    onClick = onStartReading,
                    enabled = !isAdding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.online_detail_start_reading))
                }
            }
        }
    }
}

@Composable
private fun DetailCover(
    title: String,
    coverModel: Any?,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = modifier
            .aspectRatio(0.75f)
            .clip(RoundedCornerShape(8.dp))
            .background(tokens.discoveryCoverPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(8.dp),
            color = tokens.discoveryOnCoverPlaceholder,
            fontFamily = FontFamily.Serif,
            maxLines = 3,
            fontSize = 14.sp,
            overflow = TextOverflow.Ellipsis,
        )
        if (coverModel != null) {
            AsyncImage(
                model = coverModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun resolveDetailCoverModel(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
): Any? {
    val context = LocalContext.current
    if (shelfDetail != null) {
        val localPath = shelfDetail.coverPath?.takeIf { it.isNotBlank() && File(it).exists() }
        if (localPath != null) return File(localPath)
        val remoteUrl = shelfDetail.coverUrl?.takeIf { it.isNotBlank() }
        if (remoteUrl != null) return remoteUrl
        return null
    }
    if (rankedDetail != null) {
        val id = rankedDetail.book.id
        val covers = remember(context) { context.assets.list("qidian/covers").orEmpty().toSet() }
        return if ("$id.jpg" in covers) {
            "file:///android_asset/qidian/covers/$id.jpg"
        } else {
            rankedDetail.book.cover.takeIf { it.isNotBlank() }
        }
    }
    return null
}

@Composable
private fun buildDetailSubtitleMeta(
    shelfDetail: ShelfBookDetail?,
    rankedDetail: RankedBookDetail?,
): String {
    val sep = stringResource(R.string.discovery_meta_separator)
    if (shelfDetail != null) {
        return if (shelfDetail.book.sourceType == SourceType.BOOK_SOURCE) {
            listOfNotNull(
                shelfDetail.kind,
                shelfDetail.sourceName,
            ).joinToString(sep)
        } else {
            val fmt = sourceFormatLabel(shelfDetail.book.sourceType)
            val size = shelfDetail.fileSize?.let(::formatFileSize)
            listOfNotNull(fmt, size).joinToString(sep)
        }
    }
    if (rankedDetail != null) {
        return listOf(rankedDetail.book.category, rankedDetail.book.status)
            .filter(String::isNotBlank)
            .joinToString(sep)
    }
    return ""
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
