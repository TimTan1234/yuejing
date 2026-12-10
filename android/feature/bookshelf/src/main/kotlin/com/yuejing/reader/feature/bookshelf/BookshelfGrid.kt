package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ShelfItem

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookshelfGridView(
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
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = modifier.fillMaxSize(),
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
                is ShelfItem.BookItem -> BookGridCardVisual(
                    item = item,
                    isManaging = isManaging,
                    isSelected = item.book.id in selectedBookIds,
                    modifier = Modifier.combinedClickable(
                        onClick = {
                            if (isManaging) onToggleBookSelection(item.book.id) else onBookClick(item.book)
                        },
                        onLongClick = { if (!isManaging) onBookLongClick(item) },
                    ),
                )

                is ShelfItem.GroupItem -> ShelfGridGroupCard(
                    item = item,
                    isManaging = isManaging,
                    isSelected = item.books.isNotEmpty() && item.books.all { it.book.id in selectedBookIds },
                    onClick = { if (isManaging) onToggleGroupSelection(item) else onGroupClick(item) },
                    onLongClick = { if (!isManaging) onGroupLongClick(item) },
                )
            }
        }
    }
}

@Composable
internal fun BookGridCardVisual(
    item: ShelfItem.BookItem,
    isManaging: Boolean,
    isSelected: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            BookCover(
                title = item.book.title,
                author = item.book.author,
                coverPath = item.coverPath,
                modifier = Modifier.fillMaxWidth(),
            )
            BookCoverOverlayBadges(
                readStatus = item.book.readStatus,
                progressPercent = item.progressPercent,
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
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = item.book.title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.bookshelf_chapter_count, item.book.totalChapters),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShelfGridGroupCard(
    item: ShelfItem.GroupItem,
    isManaging: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(
        modifier = Modifier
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
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = stringResource(R.string.bookshelf_book_count, item.books.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
