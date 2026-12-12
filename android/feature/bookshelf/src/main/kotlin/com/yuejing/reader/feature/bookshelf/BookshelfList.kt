package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ShelfItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun BookshelfListView(
    items: List<ShelfItem>,
    isManaging: Boolean,
    selectedBookIds: Set<String>,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfItem.BookItem) -> Unit,
    onGroupClick: (ShelfItem.GroupItem) -> Unit,
    onGroupLongClick: (ShelfItem.GroupItem) -> Unit,
    onToggleBookSelection: (String) -> Unit,
    onToggleGroupSelection: (ShelfItem.GroupItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(
            items = items,
            key = { item ->
                when (item) {
                    is ShelfItem.BookItem -> "book:${item.book.id}"
                    is ShelfItem.GroupItem -> "group:${item.group.id}"
                }
            },
        ) { item ->
            when (item) {
                is ShelfItem.BookItem -> {
                    val isSelected = item.book.id in selectedBookIds
                    ShelfListBookRow(
                        item = item,
                        isManaging = isManaging,
                        isSelected = isSelected,
                        onClick = {
                            if (isManaging) onToggleBookSelection(item.book.id) else onBookClick(item.book)
                        },
                        onLongClick = {
                            if (!isManaging) onBookLongClick(item)
                        },
                    )
                }

                is ShelfItem.GroupItem -> {
                    val allSelected = item.books.isNotEmpty() &&
                        item.books.all { it.book.id in selectedBookIds }
                    ShelfListGroupRow(
                        item = item,
                        isManaging = isManaging,
                        isSelected = allSelected,
                        onClick = {
                            if (isManaging) onToggleGroupSelection(item) else onGroupClick(item)
                        },
                        onLongClick = {
                            if (!isManaging) onGroupLongClick(item)
                        },
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
                modifier = Modifier.padding(start = 76.dp),
            )
        }
    }
}

@Composable
internal fun BookshelfSearchResultList(
    results: List<ShelfItem.BookItem>,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfItem.BookItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (results.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.bookshelf_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(
            items = results,
            key = { "search:${it.book.id}" },
        ) { item ->
            ShelfListBookRow(
                item = item,
                isManaging = false,
                isSelected = false,
                onClick = { onBookClick(item.book) },
                onLongClick = { onBookLongClick(item) },
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
                modifier = Modifier.padding(start = 76.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfListBookRow(
    item: ShelfItem.BookItem,
    isManaging: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val book = item.book
    val formattedTime = remember(book.lastReadAt, book.addedAt) {
        formatShortDate(book.lastReadAt ?: book.addedAt)
    }
    val timeText = if (book.lastReadAt != null) {
        stringResource(R.string.bookshelf_last_read_time, formattedTime)
    } else {
        stringResource(R.string.bookshelf_added_time, formattedTime)
    }
    val (statusText, hasUnreadDot) = bookCardStatusText(item)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BookCover(
                title = book.title,
                author = book.author,
                coverPath = item.coverPath,
                cornerRadius = 4.dp,
                compact = true,
                modifier = Modifier.width(48.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (book.isPinned) {
                        PinnedTag()
                    }
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = statusText,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (hasUnreadDot) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(androidx.compose.foundation.shape.CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                    }
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isManaging) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShelfListGroupRow(
    item: ShelfItem.GroupItem,
    isManaging: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderThumbCover(
                books = item.books,
                cornerRadius = 4.dp,
                compact = true,
                modifier = Modifier.width(48.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.group.isPinned) {
                        PinnedTag()
                    }
                    Text(
                        text = item.group.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.bookshelf_book_count, item.books.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isManaging) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = null,
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
    }
}

@Composable
private fun PinnedTag() {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.primary)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(
            text = stringResource(R.string.bookshelf_badge_pinned),
            color = MaterialTheme.colorScheme.onPrimary,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

internal fun formatShortDate(epochMillis: Long): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    return formatter.format(Date(epochMillis))
}

internal fun formatDateTime(epochMillis: Long): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    return formatter.format(Date(epochMillis))
}
