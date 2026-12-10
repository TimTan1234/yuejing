package com.yuejing.reader.feature.bookshelf

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    var isEditingName by remember(groupItem.group.id) { mutableStateOf(false) }
    var nameInput by remember(groupItem.group.id, groupItem.group.name) {
        mutableStateOf(groupItem.group.name)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.62f),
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
                columns = GridCells.Fixed(3),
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
                        isMergeTarget = false,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookActionMenuSheet(
    bookItem: ShelfItem.BookItem,
    isInGroup: Boolean,
    onDismiss: () -> Unit,
    onTogglePin: () -> Unit,
    onMoveToGroup: () -> Unit,
    onRemoveFromGroup: () -> Unit,
    onSetReadStatus: (ReadStatus) -> Unit,
    onShowDetails: () -> Unit,
    onRequestRemove: () -> Unit,
) {
    val book = bookItem.book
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
                text = book.title,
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
                    if (book.isPinned) R.string.bookshelf_menu_unpin else R.string.bookshelf_menu_pin,
                ),
                onClick = {
                    onDismiss()
                    onTogglePin()
                },
            )
            ActionMenuRow(
                text = stringResource(R.string.bookshelf_menu_move_to_group),
                onClick = {
                    onDismiss()
                    onMoveToGroup()
                },
            )
            if (isInGroup) {
                ActionMenuRow(
                    text = stringResource(R.string.bookshelf_menu_remove_from_group),
                    onClick = {
                        onDismiss()
                        onRemoveFromGroup()
                    },
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_menu_mark_status),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusChip(
                        label = stringResource(R.string.bookshelf_status_unread),
                        selected = book.readStatus == ReadStatus.UNREAD,
                        onClick = {
                            onDismiss()
                            onSetReadStatus(ReadStatus.UNREAD)
                        },
                    )
                    StatusChip(
                        label = stringResource(R.string.bookshelf_status_reading),
                        selected = book.readStatus == ReadStatus.READING,
                        onClick = {
                            onDismiss()
                            onSetReadStatus(ReadStatus.READING)
                        },
                    )
                    StatusChip(
                        label = stringResource(R.string.bookshelf_status_finished_full),
                        selected = book.readStatus == ReadStatus.FINISHED,
                        onClick = {
                            onDismiss()
                            onSetReadStatus(ReadStatus.FINISHED)
                        },
                    )
                }
            }

            ActionMenuRow(
                text = stringResource(R.string.bookshelf_menu_details),
                onClick = {
                    onDismiss()
                    onShowDetails()
                },
            )
            ActionMenuRow(
                text = stringResource(R.string.bookshelf_menu_remove),
                isDestructive = true,
                onClick = {
                    onDismiss()
                    onRequestRemove()
                },
            )
        }
    }
}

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

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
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
                            .height((groups.size.coerceAtMost(5) * 48).dp),
                    ) {
                        items(groups, key = { it.id }) { group ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onSelectGroup(group.id)
                                        onDismiss()
                                    }
                                    .padding(vertical = 12.dp, horizontal = 4.dp),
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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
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
internal fun BookDetailsDialog(
    book: Book,
    onDismiss: () -> Unit,
) {
    val formatLabel = when (book.sourceType) {
        SourceType.LOCAL_TXT -> stringResource(R.string.bookshelf_format_txt)
        SourceType.LOCAL_EPUB -> stringResource(R.string.bookshelf_format_epub)
        SourceType.WEBDAV -> stringResource(R.string.bookshelf_format_webdav)
        SourceType.OPDS -> stringResource(R.string.bookshelf_format_opds)
        SourceType.BOOK_SOURCE -> stringResource(R.string.bookshelf_format_book_source)
    }
    val addedAtText = remember(book.addedAt) { formatDateTime(book.addedAt) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.bookshelf_menu_details),
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DetailRow(stringResource(R.string.bookshelf_detail_title), book.title)
                DetailRow(
                    stringResource(R.string.bookshelf_detail_author),
                    book.author.ifBlank { stringResource(R.string.bookshelf_detail_author_unknown) },
                )
                DetailRow(stringResource(R.string.bookshelf_detail_format), formatLabel)
                DetailRow(
                    stringResource(R.string.bookshelf_detail_chapters),
                    stringResource(R.string.bookshelf_chapter_count, book.totalChapters),
                )
                DetailRow(stringResource(R.string.bookshelf_detail_added_at), addedAtText)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_confirm),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(68.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun RemoveFromShelfDialog(
    bookCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (deleteFiles: Boolean) -> Unit,
) {
    var deleteFiles by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(R.string.bookshelf_dialog_remove_title),
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.bookshelf_dialog_remove_message, bookCount),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { deleteFiles = !deleteFiles },
                ) {
                    Checkbox(
                        checked = deleteFiles,
                        onCheckedChange = { deleteFiles = it },
                        colors = CheckboxDefaults.colors(
                            checkedColor = MaterialTheme.colorScheme.primary,
                            checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.bookshelf_dialog_delete_files),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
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

@Composable
internal fun BookTocSheetContent(
    book: Book,
    volumeGroups: List<VolumeChapterGroup>,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.85f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${stringResource(R.string.bookshelf_toc_title)} · ${
                    stringResource(R.string.bookshelf_chapter_count, book.totalChapters)
                }",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        if (volumeGroups.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.bookshelf_toc_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                volumeGroups.forEachIndexed { groupIndex, group ->
                    val volumeTitle = group.volumeTitle
                    if (volumeTitle != null) {
                        item(key = "vol-$groupIndex-$volumeTitle") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.background)
                                    .padding(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    text = volumeTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    items(
                        items = group.chapters,
                        key = { "ch-${it.index}" },
                    ) { chapter ->
                        Text(
                            text = chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                        )
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = YueJingThemeTokens.extendedColors.divider,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
            }
        }
    }
}
