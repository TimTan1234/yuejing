package com.yuejing.reader.feature.bookshelf

import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingToggleableRow
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.Book
import com.yuejing.reader.core.model.ReadStatus
import com.yuejing.reader.core.model.ShelfGroup
import com.yuejing.reader.core.model.ShelfItem
import com.yuejing.reader.core.model.SourceType

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun FolderDetailSheet(
    groupItem: ShelfItem.GroupItem,
    onDismiss: () -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onBookClick: (Book) -> Unit,
    onBookLongClick: (ShelfItem.BookItem) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isEditingName by rememberSaveable(groupItem.group.id) { mutableStateOf(false) }
    var nameInput by rememberSaveable(groupItem.group.id, groupItem.group.name) {
        mutableStateOf(groupItem.group.name)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            val gridColumns = computeBookshelfColumns(maxWidth, columnGap = 14.dp, fontScale = LocalDensity.current.fontScale)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = (maxHeight * 0.85f).coerceAtLeast(240.dp)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isEditingName) {
                        OutlinedTextField(
                            value = nameInput,
                            onValueChange = { nameInput = it },
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.bookshelf_dialog_group_name_hint)) },
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                if (nameInput.isNotBlank()) {
                                    onRenameGroup(groupItem.group.id, nameInput)
                                }
                                isEditingName = false
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = stringResource(R.string.bookshelf_dialog_save),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = groupItem.group.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(R.string.bookshelf_book_count, groupItem.books.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { isEditingName = true }) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = stringResource(R.string.bookshelf_menu_rename_group),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = YueJingThemeTokens.extendedColors.divider,
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(gridColumns),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(
                    items = groupItem.books,
                    key = { "folder-book:${it.book.id}" },
                ) { bookItem ->
                    BookGridCardVisual(
                        item = bookItem,
                        isManaging = false,
                        isSelected = false,
                        modifier = Modifier.combinedClickable(
                            onClick = { onBookClick(bookItem.book) },
                            onLongClick = { onBookLongClick(bookItem) },
                        ),
                    )
                }
            }
        }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookActionMenuSheet(
    bookItem: ShelfItem.BookItem,
    isInGroup: Boolean,
    onDismiss: () -> Unit,
    onContinueReading: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveToGroup: () -> Unit,
    onRemoveFromGroup: () -> Unit,
    onSetReadStatus: (ReadStatus) -> Unit,
    onOpenDetails: () -> Unit,
    onSimilar: (() -> Unit)? = null,
    onScrapeCover: () -> Unit,
    onCacheAll: () -> Unit,
    onCancelCaching: () -> Unit,
    onCheckUpdates: () -> Unit,
    onRequestRemove: () -> Unit,
) {
    val book = bookItem.book
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    var pickStatusOpen by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = tokens.pageBackground,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 头部：封面 + 书名/详情 + 作者 + 开始/继续读按钮
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.cardSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BookCover(
                        title = book.title,
                        author = book.author,
                        coverPath = bookItem.coverPath,
                        cornerRadius = 6.dp,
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
                            Text(
                                text = book.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable {
                                        onDismiss()
                                        onOpenDetails()
                                    }
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.bookshelf_drawer_details),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primary,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Text(
                            text = book.author.takeUnless { it.isBlank() || it == "未知" }
                                ?: bookReadStatusText(book.readStatus, bookItem.progressPercent),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    val hasRead = book.lastReadAt != null || bookItem.progressPercent != null
                    Button(
                        onClick = {
                            onDismiss()
                            onContinueReading()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(
                                if (book.readStatus == ReadStatus.FINISHED) {
                                    R.string.bookshelf_open
                                } else if (hasRead) {
                                    R.string.bookshelf_continue_reading
                                } else {
                                    R.string.bookshelf_drawer_start_reading
                                },
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
            }

            onSimilar?.let { TextButton({ onDismiss(); it() }) { Text("找类似的书") } }
            // 4 列操作宫格
            val isOnline = book.sourceType == SourceType.BOOK_SOURCE
            val caching = bookItem.cacheProgress
            val isCaching = caching != null && caching.running

            val actions = buildList {
                add(
                    DrawerActionItem(
                        icon = ImageVector.vectorResource(R.drawable.shelf_pin),
                        label = stringResource(
                            if (book.isPinned) R.string.bookshelf_menu_unpin else R.string.bookshelf_menu_pin,
                        ),
                        onClick = {
                            onDismiss()
                            onTogglePin()
                        },
                    ),
                )
                add(
                    DrawerActionItem(
                        icon = ImageVector.vectorResource(R.drawable.shelf_folder),
                        label = stringResource(
                            if (isInGroup) {
                                R.string.bookshelf_menu_remove_from_group
                            } else {
                                R.string.bookshelf_menu_move_to_group
                            },
                        ),
                        onClick = {
                            onDismiss()
                            if (isInGroup) onRemoveFromGroup() else onMoveToGroup()
                        },
                    ),
                )
                add(
                    DrawerActionItem(
                        icon = Icons.Default.Check,
                        label = stringResource(R.string.bookshelf_menu_mark_status),
                        onClick = { pickStatusOpen = true },
                    ),
                )
                add(
                    DrawerActionItem(
                        icon = ImageVector.vectorResource(R.drawable.shelf_image),
                        label = stringResource(R.string.bookshelf_cover_action),
                        onClick = {
                            onDismiss()
                            onScrapeCover()
                        },
                    ),
                )
                if (isOnline) {
                    add(
                        DrawerActionItem(
                            icon = if (isCaching) Icons.Default.Close else BookshelfIcons.ListView,
                            label = if (isCaching) {
                                stringResource(
                                    R.string.bookshelf_card_caching,
                                    caching!!.done,
                                    caching.total,
                                )
                            } else {
                                stringResource(R.string.bookshelf_drawer_download)
                            },
                            onClick = {
                                onDismiss()
                                if (isCaching) onCancelCaching() else onCacheAll()
                            },
                        ),
                    )
                    add(
                        DrawerActionItem(
                            icon = Icons.Default.Refresh,
                            label = stringResource(R.string.bookshelf_drawer_check_update),
                            onClick = {
                                onDismiss()
                                onCheckUpdates()
                            },
                        ),
                    )
                }
                add(
                    DrawerActionItem(
                        icon = Icons.Default.Delete,
                        label = stringResource(R.string.bookshelf_menu_remove),
                        isDestructive = true,
                        onClick = {
                            onDismiss()
                            onRequestRemove()
                        },
                    ),
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = tokens.cardSurface,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val regular = actions.filterNot { it.isDestructive }
                    val columns = if (regular.size == 6) 3 else 4
                    regular.chunked(columns).forEach { rowActions ->
                        Row(Modifier.fillMaxWidth()) {
                            rowActions.forEach { action ->
                                Column(
                                    modifier = Modifier.weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(onClick = action.onClick)
                                        .padding(vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(action.icon, null, Modifier.size(22.dp), colors.onSurface)
                                    Text(
                                        text = action.label,
                                        fontSize = 12.sp,
                                        color = colors.onSurface,
                                        textAlign = TextAlign.Center,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    actions.filter { it.isDestructive }.forEach { action ->
                        HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                        TextButton(
                            onClick = action.onClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(action.icon, null, Modifier.size(18.dp), colors.error)
                            Spacer(Modifier.width(6.dp))
                            Text(action.label, color = colors.error)
                        }
                    }
                }
            }
        }
    }

    if (pickStatusOpen) {
        YueJingDialog(
            onDismissRequest = { pickStatusOpen = false },
            title = {
                Text(
                    text = stringResource(R.string.bookshelf_menu_mark_status),
                    color = colors.onSurface,
                )
            },
            text = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusChip(
                        label = stringResource(R.string.bookshelf_status_unread),
                        selected = book.readStatus == ReadStatus.UNREAD,
                        onClick = {
                            pickStatusOpen = false
                            onDismiss()
                            onSetReadStatus(ReadStatus.UNREAD)
                        },
                    )
                    StatusChip(
                        label = stringResource(R.string.bookshelf_status_reading),
                        selected = book.readStatus == ReadStatus.READING,
                        onClick = {
                            pickStatusOpen = false
                            onDismiss()
                            onSetReadStatus(ReadStatus.READING)
                        },
                    )
                    StatusChip(
                        label = stringResource(R.string.bookshelf_status_finished_full),
                        selected = book.readStatus == ReadStatus.FINISHED,
                        onClick = {
                            pickStatusOpen = false
                            onDismiss()
                            onSetReadStatus(ReadStatus.FINISHED)
                        },
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { pickStatusOpen = false }) {
                    Text(stringResource(R.string.bookshelf_action_close))
                }
            },
        )
    }
}

private data class DrawerActionItem(
    val icon: ImageVector,
    val label: String,
    val isDestructive: Boolean = false,
    val onClick: () -> Unit,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GroupActionMenuSheet(
    groupItem: ShelfItem.GroupItem,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onRequestRename: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Text(
                text = groupItem.group.name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
            ActionMenuRow(
                text = stringResource(
                    if (groupItem.group.isPinned) R.string.bookshelf_menu_unpin else R.string.bookshelf_menu_pin,
                ),
                onClick = {
                    onDismiss()
                    onTogglePin()
                },
            )
            ActionMenuRow(
                text = stringResource(R.string.bookshelf_menu_rename_group),
                onClick = {
                    onDismiss()
                    onRequestRename()
                },
            )
        }
    }
}

@Composable
private fun ActionMenuRow(
    text: String,
    isDestructive: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (isDestructive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

@Composable
private fun StatusChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text = label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@Composable
internal fun MoveToGroupDialog(
    groups: List<ShelfGroup>,
    onDismiss: () -> Unit,
    onSelectGroup: (String) -> Unit,
    onCreateGroup: (String) -> Unit,
) {
    val defaultName = stringResource(R.string.bookshelf_dialog_default_group_name)
    var showCreateInput by remember { mutableStateOf(groups.isEmpty()) }
    var newGroupName by remember { mutableStateOf(defaultName) }

    YueJingDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.bookshelf_dialog_select_group_title),
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (groups.isNotEmpty() && !showCreateInput) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                    ) {
                        items(groups, key = { it.id }) { group ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = YueJingSpacing.MinTouchTarget)
                                    .clickable {
                                        onSelectGroup(group.id)
                                        onDismiss()
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                Text(
                                    text = group.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = YueJingThemeTokens.extendedColors.divider,
                            )
                        }
                    }
                    TextButton(onClick = { showCreateInput = true }) {
                        Text(
                            text = "+ ${stringResource(R.string.bookshelf_dialog_create_group)}",
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.bookshelf_dialog_create_group)) },
                        placeholder = { Text(stringResource(R.string.bookshelf_dialog_group_name_hint)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (showCreateInput) {
                TextButton(
                    enabled = newGroupName.isNotBlank(),
                    onClick = {
                        onCreateGroup(newGroupName)
                        onDismiss()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.bookshelf_dialog_confirm),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
internal fun RenameGroupDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(initialName) { mutableStateOf(initialName) }
    YueJingDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.bookshelf_menu_rename_group),
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.bookshelf_dialog_group_name_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    onConfirm(text)
                    onDismiss()
                },
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_save),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
internal fun RemoveFromShelfDialog(
    bookCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (deleteFiles: Boolean) -> Unit,
) {
    var deleteFiles by rememberSaveable(bookCount) { mutableStateOf(false) }
    YueJingDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.bookshelf_dialog_remove_title),
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_remove_message, bookCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                YueJingToggleableRow(
                    checked = deleteFiles,
                    onCheckedChange = { deleteFiles = it },
                    label = stringResource(R.string.bookshelf_dialog_delete_files),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(deleteFiles)
                    onDismiss()
                },
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_confirm),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}
