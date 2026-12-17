package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfItem
import java.io.File
import com.yuejing.reader.core.model.readingProgressDisplay
import com.yuejing.reader.core.model.bookCoverPlaceholderArgb

@Composable
internal fun BookCover(
    title: String,
    author: String,
    coverPath: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val validFile = remember(coverPath) {
        coverPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() }
    }

    Box(
        modifier = modifier
            .aspectRatio(3f / 4f)
            .clip(shape)
            .border(0.5.dp, YueJingThemeTokens.extendedColors.divider, shape),
    ) {
        if (validFile != null) {
            val context = LocalContext.current
            val request = remember(validFile.absolutePath) {
                ImageRequest.Builder(context)
                    .data(validFile)
                    .crossfade(false)
                    .build()
            }
            GeneratedTextCover(
                title = title,
                author = author,
                compact = compact,
                modifier = Modifier.fillMaxSize(),
            )
            AsyncImage(
                model = request,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            GeneratedTextCover(
                title = title,
                author = author,
                compact = compact,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun GeneratedTextCover(
    title: String,
    author: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val bgColor = remember(title) {
        Color(bookCoverPlaceholderArgb(title))
    }
    Box(
        modifier = modifier
            .background(bgColor)
            .padding(if (compact) 4.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.92f),
                fontSize = if (compact) 9.sp else 13.sp,
                lineHeight = if (compact) 11.sp else 17.sp,
                fontWeight = FontWeight.Medium,
                maxLines = if (compact) 2 else 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (!compact && author.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = author,
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun FolderThumbCover(
    books: List<ShelfItem.BookItem>,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 4.dp,
    compact: Boolean = false,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val previewBooks = remember(books) { books.take(4) }
    val innerPadding = if (compact) 3.dp else 6.dp
    val gap = if (compact) 2.dp else 4.dp

    Box(
        modifier = modifier
            .aspectRatio(3f / 4f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(0.5.dp, YueJingThemeTokens.extendedColors.divider, shape)
            .padding(innerPadding),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(gap),
        ) {
            for (row in 0..1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (col in 0..1) {
                        val idx = row * 2 + col
                        val item = previewBooks.getOrNull(idx)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (item != null) {
                                BookCover(
                                    title = item.book.title,
                                    author = item.book.author,
                                    coverPath = item.coverPath,
                                    cornerRadius = 3.dp,
                                    compact = true,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                                        ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 统一的阅读状态文案（宫格、列表、最近阅读共用，按 M3.3 契约 §0）。
 *
 * - `readStatus == FINISHED` -> 已读完
 * - `progressPercent != null && progressPercent > 0f` -> 已读 N%（向下取整，范围 1..99；小于 1% 显示 1%）
 * - 其他 -> 未读
 */
@Composable
internal fun bookReadStatusText(
    readStatus: ReadStatus,
    progressPercent: Float?,
): String {
    val display = readingProgressDisplay(progressPercent, readStatus)
    return when {
        display.state == com.yuejing.reader.core.model.BookReadingProgressState.FINISHED ->
            stringResource(R.string.bookshelf_status_finished_full)
        display.belowOnePercent -> stringResource(R.string.bookshelf_status_below_one)
        progressPercent != null -> stringResource(R.string.bookshelf_status_read_percent, display.percent)
        else -> stringResource(R.string.bookshelf_status_unread)
    }
}

/** 书架卡片状态行：缓存中 > 新章未读 > 阅读进度；返回 (文案, 是否显示新章强调圆点)。 */
@Composable
internal fun bookCardStatusText(item: ShelfItem.BookItem): Pair<String, Boolean> {
    val caching = item.cacheProgress
    return when {
        caching != null && caching.running -> {
            stringResource(R.string.bookshelf_card_caching, caching.done, caching.total) to false
        }
        item.unreadChapters != null -> {
            stringResource(R.string.bookshelf_card_unread_chapters, item.unreadChapters ?: 0) to
                (item.newChapterCount > 0)
        }
        item.newChapterCount > 0 -> {
            stringResource(R.string.bookshelf_card_unread_chapters, item.newChapterCount) to true
        }
        else -> {
            bookReadStatusText(item.book.readStatus, item.progressPercent) to false
        }
    }
}

@Composable
internal fun BookCoverOverlayBadges(
    isPinned: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!isPinned) return
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 4.dp, vertical = 1.dp),
        ) {
            Text(
                text = stringResource(R.string.bookshelf_badge_pinned),
                color = MaterialTheme.colorScheme.onPrimary,
                fontSize = 9.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
