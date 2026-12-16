package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ShelfItem

/**
 * 书架首页与分组详情共用的自适应列数计算（16dp 两侧留白，单本最小宽 96dp）。
 */
internal fun computeBookshelfColumns(availableWidth: Dp, columnGap: Dp = 28.dp, fontScale: Float = 1f): Int =
    ((availableWidth - 32.dp + columnGap) / (96.dp * fontScale.coerceIn(1f, 1.5f) + columnGap))
        .toInt()
        .coerceIn(if (availableWidth <= 320.dp || fontScale >= 1.25f) 2 else 3, 8)

/**
 * 书架宫格的一行（按可用宽度调整列数，外边距 16dp、列间距 28dp，同一排封面顶边对齐）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookshelfGridRow(
    columns: Int,
    rowItems: List<ShelfItem>,
    isManaging: Boolean,
    selectedBookIds: Set<String>,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfItem.BookItem) -> Unit,
    onGroupClick: (ShelfItem.GroupItem) -> Unit,
    onGroupLongClick: (ShelfItem.GroupItem) -> Unit,
    onToggleBookSelection: (String) -> Unit,
    onToggleGroupSelection: (ShelfItem.GroupItem) -> Unit,
    modifier: Modifier = Modifier,
    onBookMoreClick: (ShelfItem.BookItem) -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.Top,
    ) {
        for (col in 0 until columns) {
            val item = rowItems.getOrNull(col)
            if (item == null) {
                Spacer(modifier = Modifier.weight(1f))
            } else {
                when (item) {
                    is ShelfItem.BookItem -> BookGridCardVisual(
                        item = item,
                        isManaging = isManaging,
                        isSelected = item.book.id in selectedBookIds,
                        onMoreClick = { onBookMoreClick(item) },
                        modifier = Modifier
                            .weight(1f)
                            .combinedClickable(
                                onClick = {
                                    if (isManaging) {
                                        onToggleBookSelection(item.book.id)
                                    } else {
                                        onBookClick(item.book)
                                    }
                                },
                                onLongClick = { if (!isManaging) onBookLongClick(item) },
                            ),
                    )

                    is ShelfItem.GroupItem -> ShelfGridGroupCard(
                        item = item,
                        isManaging = isManaging,
                        isSelected = item.books.isNotEmpty() &&
                            item.books.all { it.book.id in selectedBookIds },
                        onClick = {
                            if (isManaging) onToggleGroupSelection(item) else onGroupClick(item)
                        },
                        onLongClick = { if (!isManaging) onGroupLongClick(item) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun BookGridCardVisual(
    item: ShelfItem.BookItem,
    isManaging: Boolean,
    isSelected: Boolean,
    onMoreClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BookCover(
                title = item.book.title,
                author = item.book.author,
                coverPath = item.coverPath,
                modifier = Modifier.fillMaxWidth(),
            )
            BookCoverOverlayBadges(
                isPinned = item.book.isPinned,
                modifier = Modifier.matchParentSize(),
            )
            if (isManaging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp),
                ) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(24.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(YueJingSpacing.MinTouchTarget)
                        .clickable(
                            onClickLabel = stringResource(R.string.bookshelf_more_actions),
                            onClick = onMoreClick,
                        ),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Row(
                        Modifier
                            .padding(6.dp)
                            .background(tokens.shelfHeaderActionBackdrop, CircleShape)
                            .padding(horizontal = 5.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .size(3.dp)
                                    .clip(CircleShape)
                                    .background(tokens.shelfHeaderText),
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.book.title,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurface,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(3.dp))
        val (statusText, hasUnreadDot) = bookCardStatusText(item)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = statusText,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (hasUnreadDot) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfGridGroupCard(
    item: ShelfItem.GroupItem,
    isManaging: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            FolderThumbCover(
                books = item.books,
                modifier = Modifier.fillMaxWidth(),
            )
            if (item.group.isPinned) {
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
            if (isManaging) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(2.dp),
                ) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.group.name,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MaterialTheme.colorScheme.onSurface,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(3.dp))
        Text(
            text = stringResource(R.string.bookshelf_book_count, item.books.size),
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
