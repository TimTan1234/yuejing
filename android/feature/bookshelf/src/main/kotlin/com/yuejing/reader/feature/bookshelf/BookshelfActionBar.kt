package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.ShelfSortOrder

/**
 * Bookshelf action bar ("书架" + sort selector + manage entry).
 *
 * When [pinned] is false, renders inline directly beneath the illustrated header with top rounded
 * corners over the header backdrop.
 * When [pinned] is true, renders as a top-pinned overlay whose background extends cleanly into
 * the system status bar while keeping all interactive controls safely below `statusBarsPadding()`.
 */
@Composable
internal fun BookshelfActionBar(
    sortOrder: ShelfSortOrder,
    sortMenuExpanded: Boolean,
    canManage: Boolean,
    pinned: Boolean,
    onOpenSortMenu: () -> Unit,
    onDismissSortMenu: () -> Unit,
    onSelectSortOrder: (ShelfSortOrder) -> Unit,
    onEnterManageMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val barRow: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = YueJingSpacing.MinTouchTarget)
                .padding(start = YueJingSpacing.ScreenHorizontal, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.bookshelf_title),
                fontSize = 17.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.weight(1f))
            Box {
                TextButton(
                    onClick = onOpenSortMenu,
                    modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = sortOrderLabel(sortOrder),
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = stringResource(R.string.bookshelf_action_sort),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                SortDropdownMenu(
                    expanded = sortMenuExpanded,
                    currentOrder = sortOrder,
                    onDismiss = onDismissSortMenu,
                    onSelect = onSelectSortOrder,
                )
            }
            TextButton(
                enabled = canManage,
                onClick = onEnterManageMode,
                modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_action_manage),
                    fontSize = 13.sp,
                    color = if (canManage) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }

    if (pinned) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .statusBarsPadding(),
        ) {
            barRow()
            HorizontalDivider(
                thickness = 0.5.dp,
                color = tokens.divider,
            )
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(tokens.shelfWallpaperBackdrop),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                barRow()
            }
        }
    }
}

@Composable
internal fun sortOrderLabel(order: ShelfSortOrder): String = when (order) {
    ShelfSortOrder.RECENT_READ -> stringResource(R.string.bookshelf_sort_recent_read)
    ShelfSortOrder.ADDED -> stringResource(R.string.bookshelf_sort_added)
    ShelfSortOrder.TITLE -> stringResource(R.string.bookshelf_sort_title)
}

@Composable
internal fun SortDropdownMenu(
    expanded: Boolean,
    currentOrder: ShelfSortOrder,
    onDismiss: () -> Unit,
    onSelect: (ShelfSortOrder) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        val options = listOf(
            ShelfSortOrder.RECENT_READ to R.string.bookshelf_sort_recent_read,
            ShelfSortOrder.ADDED to R.string.bookshelf_sort_added,
            ShelfSortOrder.TITLE to R.string.bookshelf_sort_title,
        )
        for ((order, labelRes) in options) {
            val selected = order == currentOrder
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(labelRes),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                },
                trailingIcon = {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
                onClick = { onSelect(order) },
            )
        }
    }
}
