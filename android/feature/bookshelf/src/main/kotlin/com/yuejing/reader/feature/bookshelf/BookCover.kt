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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 生成文字封面使用的沉稳书封底色板（按书名哈希稳定选取）。
 */
private val GeneratedCoverPalette = listOf(
    Color(0xFF3A4F63), // 靛青
    Color(0xFF4A5D4E), // 松绿
    Color(0xFF6B4741), // 绛棕
    Color(0xFF4F4A61), // 黛紫
    Color(0xFF5C5346), // 赭褐
    Color(0xFF3E5659), // 苍蓝
)

@Composable
internal fun BookCover(
    title: String,
    author: String,
    coverPath: String?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 6.dp,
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
        val index = abs(title.hashCode()) % GeneratedCoverPalette.size
        GeneratedCoverPalette[index]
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
    cornerRadius: Dp = 6.dp,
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

@Composable
internal fun BookCoverOverlayBadges(
    readStatus: ReadStatus,
    progressPercent: Float?,
    isPinned: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        if (isPinned) {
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

        val statusLabel = when {
            readStatus == ReadStatus.FINISHED -> stringResource(R.string.bookshelf_status_finished)
            progressPercent != null -> {
                val pct = (progressPercent * 100f).roundToInt().coerceIn(0, 100)
                stringResource(R.string.bookshelf_progress_percent, pct)
            }
            readStatus == ReadStatus.UNREAD -> stringResource(R.string.bookshelf_status_unread)
            else -> null
        }

        if (statusLabel != null) {
            val isFinished = readStatus == ReadStatus.FINISHED
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (isFinished) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.88f)
                        } else {
                            Color.Black.copy(alpha = 0.58f)
                        },
                    )
                    .padding(horizontal = 4.dp, vertical = 1.dp),
            ) {
                Text(
                    text = statusLabel,
                    color = Color.White,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
