package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.LocalPageActive
import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import com.yuejing.reader.core.designsystem.component.YueJingBadgeTone
import com.yuejing.reader.core.designsystem.component.YueJingBatchAction
import com.yuejing.reader.core.designsystem.component.YueJingBatchActionBar
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingFormField
import com.yuejing.reader.core.designsystem.component.YueJingLazyListFastScroller
import com.yuejing.reader.core.designsystem.component.YueJingStatusBadge
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import com.yuejing.reader.core.designsystem.theme.ReportBottomBarHidden
import com.yuejing.reader.core.designsystem.theme.SystemBarRouteKeys
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookSourceItem
import com.yuejing.reader.core.model.SourceCheckStatus
import com.yuejing.reader.core.model.SourceCheckStep
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookSourcesPage(
    state: BookSourceUiState,
    onBack: () -> Unit,
    onOpenSearch: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onSelectFilter: (SourceFilter) -> Unit,
    onSelectSortOrder: (SourceSortOrder) -> Unit,
    onStartBatchCheck: (SourceCheckScope) -> Unit,
    onCancelBatchCheck: () -> Unit,
    onDisableInvalidSources: (List<String>) -> Unit,
    onImportFromFile: () -> Unit,
    onImportFromClipboard: () -> Unit,
    onImportFromUrl: (String) -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenDebug: (BookSourceItem) -> Unit,
    onToggleEnabled: (String, Boolean) -> Unit,
    onEnterBatchManage: () -> Unit,
    onLongPressItem: (String) -> Unit,
    onToggleSelection: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onSelectInvalid: () -> Unit,
    onSelectAbnormal: () -> Unit,
    onSelectSlow: () -> Unit,
    onClearSelection: () -> Unit,
    onExitSelection: () -> Unit,
    onBatchEnable: () -> Unit,
    onBatchDisable: () -> Unit,
    onBatchDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var importMenuExpanded by remember { mutableStateOf(false) }
    var showImportUrlDialog by remember { mutableStateOf(false) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var showCheckScopeDialog by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var disableInvalidSnapshotIds by remember { mutableStateOf<List<String>?>(null) }

    ReportBottomBarHidden(
        routeKey = SystemBarRouteKeys.LIBRARY,
        hidden = state.isSelecting,
    )

    BackHandler(enabled = LocalPageActive.current && (state.isSelecting || state.isSearching)) {
        when {
            state.isSelecting -> onExitSelection()
            state.isSearching -> onCloseSearch()
        }
    }

    val filteredSources = remember(state.sources, state.filter, state.searchQuery, state.sortOrder) {
        state.filteredSources
    }
    val disableableInvalidIds = remember(filteredSources) {
        filteredSources
            .filter { it.enabled && it.supported && it.checkInfo.canDisableAsInvalid }
            .map { it.id }
    }
    val allFilteredSelected = filteredSources.isNotEmpty() &&
        filteredSources.all { it.id in state.selectedIds }

    YueJingSubPageScaffold(modifier) {
        when {
            state.isSelecting -> {
                YueJingTopBar(
                    onBack = onExitSelection,
                    title = stringResource(R.string.library_source_selected_count, state.selectedIds.size),
                    actions = {
                        TextButton(
                            enabled = !state.checkProgress.isBusy && state.selectedIds.isNotEmpty(),
                            onClick = { onStartBatchCheck(SourceCheckScope.SELECTED) },
                        ) {
                            Text(
                                text = stringResource(R.string.library_source_check_action),
                                color = if (!state.checkProgress.isBusy && state.selectedIds.isNotEmpty()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    },
                )
            }

            state.isSearching -> {
                SourceSearchTopAppBar(
                    query = state.searchQuery,
                    onQueryChange = onSearchQueryChange,
                    onClose = onCloseSearch,
                )
            }

            else -> {
                YueJingTopBar(
                    onBack = onBack,
                    title = stringResource(R.string.library_source_title),
                    actions = {
                        IconButton(onClick = onOpenSearch) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = stringResource(R.string.library_source_search_action),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Box {
                            IconButton(onClick = { importMenuExpanded = true }) {
                                Icon(
                                    imageVector = Icons.Default.Add,
                                    contentDescription = stringResource(R.string.library_source_import),
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            DropdownMenu(
                                expanded = importMenuExpanded,
                                onDismissRequest = { importMenuExpanded = false },
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.library_source_import_file),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        importMenuExpanded = false
                                        onImportFromFile()
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.library_source_import_clipboard),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        importMenuExpanded = false
                                        onImportFromClipboard()
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.library_source_import_url),
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                    },
                                    onClick = {
                                        importMenuExpanded = false
                                        showImportUrlDialog = true
                                    },
                                )
                            }
                        }
                        TextButton(
                            enabled = !state.checkProgress.isBusy && state.sources.isNotEmpty(),
                            onClick = { showCheckScopeDialog = true },
                        ) {
                            Text(
                                text = stringResource(R.string.library_source_check_action),
                                color = if (!state.checkProgress.isBusy && state.sources.isNotEmpty()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        TextButton(onClick = onOpenSubscriptions) {
                            Text(
                                text = stringResource(R.string.library_source_subscriptions),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            }
        }

        if (state.checkProgress.isBusy) {
            SourceCheckProgressBar(
                progress = state.checkProgress,
                onCancel = onCancelBatchCheck,
            )
        } else if (state.isImporting) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
        }

        // 精简常驻筛选摘要条 + 完整筛选面板入口
        val currentFilterLabel = when (val f = state.filter) {
            SourceFilter.All -> stringResource(R.string.library_source_filter_all)
            SourceFilter.Enabled -> stringResource(R.string.library_source_filter_enabled)
            SourceFilter.Disabled -> stringResource(R.string.library_source_filter_disabled)
            SourceFilter.Normal -> stringResource(R.string.library_source_filter_normal)
            SourceFilter.Abnormal -> stringResource(R.string.library_source_filter_abnormal)
            SourceFilter.Invalid -> stringResource(R.string.library_source_filter_invalid)
            is SourceFilter.Group -> f.name
        }
        val currentSortLabel = stringResource(
            if (state.sortOrder == SourceSortOrder.SEARCH_LATENCY_ASC) {
                R.string.library_source_sort_speed
            } else {
                R.string.library_source_sort_default
            },
        )
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$currentFilterLabel · $currentSortLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.library_source_summary_count, filteredSources.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (disableableInvalidIds.isNotEmpty()) {
                    TextButton(
                        enabled = !state.checkProgress.isBusy,
                        onClick = { disableInvalidSnapshotIds = disableableInvalidIds.toList() },
                        modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.library_source_disable_invalid_action,
                                disableableInvalidIds.size,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (!state.checkProgress.isBusy) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                            },
                        )
                    }
                }
                if (!state.isSelecting && state.sources.isNotEmpty()) {
                    TextButton(
                        onClick = onEnterBatchManage,
                        modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.library_source_batch_manage),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                TextButton(
                    onClick = { showFilterSheet = true },
                    modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.library_source_filter_button),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        if (state.isSelecting) {
            val invalidCount = remember(filteredSources) { state.invalidOrUnsupportedIdsInFiltered.size }
            val abnormalCount = remember(filteredSources) { state.abnormalIdsInFiltered.size }
            val slowCount = remember(filteredSources) { state.slowSearchIdsInFiltered.size }
            SourceBatchQuickSelectBar(
                allSelected = allFilteredSelected,
                hasFiltered = filteredSources.isNotEmpty(),
                hasSelection = state.selectedIds.isNotEmpty(),
                invalidCount = invalidCount,
                abnormalCount = abnormalCount,
                slowCount = slowCount,
                onToggleSelectAll = onToggleSelectAll,
                onSelectInvalid = onSelectInvalid,
                onSelectAbnormal = onSelectAbnormal,
                onSelectSlow = onSelectSlow,
                onClearSelection = onClearSelection,
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
        }

        Box(modifier = Modifier.weight(1f)) {
            if (filteredSources.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (state.sources.isEmpty()) {
                                R.string.library_source_empty
                            } else {
                                R.string.library_source_empty_filtered
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val sourcesListState = rememberLazyListState()
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = sourcesListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 4.dp),
                    ) {
                        items(
                            items = filteredSources,
                            key = { it.id },
                        ) { item ->
                            BookSourceRow(
                                item = item,
                                isSelecting = state.isSelecting,
                                isSelected = item.id in state.selectedIds,
                                onClick = {
                                    if (state.isSelecting) {
                                        onToggleSelection(item.id)
                                    } else {
                                        onOpenDebug(item)
                                    }
                                },
                                onLongClick = {
                                    if (state.isSelecting) {
                                        onToggleSelection(item.id)
                                    } else {
                                        onLongPressItem(item.id)
                                    }
                                },
                                onToggleEnabled = { enabled -> onToggleEnabled(item.id, enabled) },
                            )
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                thickness = 0.5.dp,
                                color = YueJingThemeTokens.extendedColors.divider,
                            )
                        }
                    }
                    YueJingLazyListFastScroller(
                        listState = sourcesListState,
                        itemCount = filteredSources.size,
                        modifier = Modifier.align(Alignment.CenterEnd),
                        labelForIndex = { idx ->
                            filteredSources.getOrNull(idx)?.let { "${idx + 1}/${filteredSources.size} · ${it.name}" }
                        },
                    )
                }
            }
        }

        if (state.isSelecting) {
            SourceBatchBottomBar(
                hasSelection = state.selectedIds.isNotEmpty(),
                onEnable = onBatchEnable,
                onDisable = onBatchDisable,
                onDelete = { showBatchDeleteConfirm = true },
            )
        }
    }

    if (showFilterSheet) {
        SourceFilterBottomSheet(
            currentFilter = state.filter,
            currentSortOrder = state.sortOrder,
            groups = state.groups,
            onSelectFilter = { filter ->
                onSelectFilter(filter)
            },
            onSelectSortOrder = { sort ->
                onSelectSortOrder(sort)
            },
            onDismiss = { showFilterSheet = false },
        )
    }

    if (showImportUrlDialog) {
        ImportSourceUrlDialog(
            onDismiss = { showImportUrlDialog = false },
            onConfirm = { url ->
                showImportUrlDialog = false
                onImportFromUrl(url)
            },
        )
    }

    if (showCheckScopeDialog) {
        SourceCheckScopeDialog(
            allCount = state.targetIdsFor(SourceCheckScope.ALL).size,
            enabledCount = state.targetIdsFor(SourceCheckScope.ENABLED).size,
            selectedCount = state.targetIdsFor(SourceCheckScope.SELECTED).size,
            abnormalCount = state.targetIdsFor(SourceCheckScope.ABNORMAL).size,
            onDismiss = { showCheckScopeDialog = false },
            onSelectScope = { scope ->
                showCheckScopeDialog = false
                onStartBatchCheck(scope)
            },
        )
    }

    disableInvalidSnapshotIds?.let { snapshotIds ->
        YueJingDialog(
            onDismissRequest = { disableInvalidSnapshotIds = null },
            title = { Text(stringResource(R.string.library_source_disable_invalid_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.library_source_disable_invalid_message,
                        snapshotIds.size,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !state.checkProgress.isBusy,
                    onClick = {
                        disableInvalidSnapshotIds = null
                        onDisableInvalidSources(snapshotIds)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.library_source_disable_invalid_confirm),
                        color = if (!state.checkProgress.isBusy) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { disableInvalidSnapshotIds = null }) {
                    Text(
                        text = stringResource(R.string.library_remote_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }

    if (showBatchDeleteConfirm) {
        YueJingDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text(stringResource(R.string.library_source_delete_confirm_title)) },
            text = {
                Text(
                    text = stringResource(
                        R.string.library_source_delete_confirm_message,
                        state.selectedIds.size,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showBatchDeleteConfirm = false
                        onBatchDelete()
                    },
                ) {
                    Text(
                        text = stringResource(R.string.library_source_batch_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text(
                        text = stringResource(R.string.library_remote_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SourceSearchTopAppBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    YueJingTopBar(
        onBack = onClose,
        title = {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.library_source_search_placeholder),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
        },
        actions = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.library_remote_cancel),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    )
}

@Composable
private fun SourceFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
            selectedLabelColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookSourceRow(
    item: BookSourceItem,
    isSelecting: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
) {
    val host = remember(item.url) { LibraryViewModel.extractHost(item.url) }
    val groupText = item.group?.trim()?.takeIf { it.isNotEmpty() }
    val subtitle = remember(groupText, host) {
        if (groupText != null) "$groupText · $host" else host
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (isSelected) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (isSelecting) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.size(24.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (item.supported) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                SourceCheckStatusBadge(status = item.checkInfo.status)
                if (item.hasJs) {
                    SourceTag(
                        text = stringResource(R.string.library_source_badge_js),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val placeholder = stringResource(R.string.library_source_check_placeholder)
            val checkedTimeText = remember(item.checkInfo.checkedAt, placeholder) {
                item.checkInfo.checkedAt?.let(::formatCheckTimestamp) ?: placeholder
            }
            val searchLatencyText = remember(item.checkInfo.searchLatencyMs, placeholder) {
                item.checkInfo.searchLatencyMs?.let(::formatLatencyMs) ?: placeholder
            }
            val totalLatencyText = remember(item.checkInfo.totalLatencyMs, placeholder) {
                item.checkInfo.totalLatencyMs?.let(::formatLatencyMs) ?: placeholder
            }
            Text(
                text = stringResource(
                    R.string.library_source_check_meta,
                    checkedTimeText,
                    searchLatencyText,
                    totalLatencyText,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val recent = item.checkInfo.recentStatuses
            if (recent.size > 1) {
                val labels = recent.map { stringResource(statusPresentation(it).first) }
                Text(
                    text = stringResource(R.string.library_source_recent, labels.joinToString(" → ")),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val errorReason = item.checkInfo.errorMessage?.takeIf { it.isNotBlank() }
            val failedStep = item.checkInfo.failedStep
            if (item.checkInfo.isAbnormal && failedStep != null && errorReason != null) {
                val stepLabel = stringResource(stepLabelRes(failedStep))
                Text(
                    text = stringResource(R.string.library_source_check_error_line, stepLabel, errorReason),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (item.checkInfo.status == SourceCheckStatus.INVALID) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.width(12.dp))

        Switch(
            checked = item.enabled && item.supported,
            enabled = item.supported && !isSelecting,
            onCheckedChange = onToggleEnabled,
        )
    }
}

@Composable
private fun SourceTag(
    text: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(containerColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun SourceBatchQuickSelectBar(
    allSelected: Boolean,
    hasFiltered: Boolean,
    hasSelection: Boolean,
    invalidCount: Int,
    abnormalCount: Int,
    slowCount: Int,
    onToggleSelectAll: () -> Unit,
    onSelectInvalid: () -> Unit,
    onSelectAbnormal: () -> Unit,
    onSelectSlow: () -> Unit,
    onClearSelection: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "quick_select_all") {
                FilterChip(
                    selected = allSelected,
                    enabled = hasFiltered,
                    onClick = onToggleSelectAll,
                    label = {
                        Text(
                            text = stringResource(
                                if (allSelected) {
                                    R.string.library_source_batch_unselect_all
                                } else {
                                    R.string.library_source_batch_select_all
                                },
                            ),
                            maxLines = 1,
                        )
                    },
                )
            }
            item(key = "quick_select_invalid") {
                FilterChip(
                    selected = false,
                    enabled = invalidCount > 0,
                    onClick = onSelectInvalid,
                    label = {
                        Text(
                            text = stringResource(R.string.library_source_batch_select_invalid, invalidCount),
                            maxLines = 1,
                        )
                    },
                )
            }
            item(key = "quick_select_abnormal") {
                FilterChip(
                    selected = false,
                    enabled = abnormalCount > 0,
                    onClick = onSelectAbnormal,
                    label = {
                        Text(
                            text = stringResource(R.string.library_source_batch_select_abnormal, abnormalCount),
                            maxLines = 1,
                        )
                    },
                )
            }
            item(key = "quick_select_slow") {
                FilterChip(
                    selected = false,
                    enabled = slowCount > 0,
                    onClick = onSelectSlow,
                    label = {
                        Text(
                            text = stringResource(R.string.library_source_batch_select_slow, slowCount),
                            maxLines = 1,
                        )
                    },
                )
            }
            if (hasSelection) {
                item(key = "quick_clear_selection") {
                    TextButton(
                        onClick = onClearSelection,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.library_source_batch_clear_selection),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceBatchBottomBar(
    hasSelection: Boolean,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDelete: () -> Unit,
) {
    YueJingBatchActionBar(
        actions = listOf(
            YueJingBatchAction(
                label = stringResource(R.string.library_source_batch_enable),
                enabled = hasSelection,
                onClick = onEnable,
            ),
            YueJingBatchAction(
                label = stringResource(R.string.library_source_batch_disable),
                enabled = hasSelection,
                onClick = onDisable,
            ),
            YueJingBatchAction(
                label = stringResource(R.string.library_source_batch_delete),
                enabled = hasSelection,
                destructive = true,
                onClick = onDelete,
            ),
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SourceFilterBottomSheet(
    currentFilter: SourceFilter,
    currentSortOrder: SourceSortOrder,
    groups: List<String>,
    onSelectFilter: (SourceFilter) -> Unit,
    onSelectSortOrder: (SourceSortOrder) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = YueJingThemeTokens.extendedColors.cardSurface,
    ) {
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.library_source_filter_sheet_title),
            onDismiss = rememberSheetClose(sheetState, onDismiss),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.library_source_filter_section_status),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_filter_all),
                            selected = currentFilter == SourceFilter.All,
                            onClick = { onSelectFilter(SourceFilter.All) },
                        )
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_filter_enabled),
                            selected = currentFilter == SourceFilter.Enabled,
                            onClick = { onSelectFilter(SourceFilter.Enabled) },
                        )
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_filter_disabled),
                            selected = currentFilter == SourceFilter.Disabled,
                            onClick = { onSelectFilter(SourceFilter.Disabled) },
                        )
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_filter_normal),
                            selected = currentFilter == SourceFilter.Normal,
                            onClick = { onSelectFilter(SourceFilter.Normal) },
                        )
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_filter_abnormal),
                            selected = currentFilter == SourceFilter.Abnormal,
                            onClick = { onSelectFilter(SourceFilter.Abnormal) },
                        )
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_filter_invalid),
                            selected = currentFilter == SourceFilter.Invalid,
                            onClick = { onSelectFilter(SourceFilter.Invalid) },
                        )
                    }
                }

                if (groups.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.library_source_filter_section_group),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            groups.forEach { group ->
                                SourceFilterChip(
                                    label = group,
                                    selected = currentFilter == SourceFilter.Group(group),
                                    onClick = { onSelectFilter(SourceFilter.Group(group)) },
                                )
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.library_source_filter_section_sort),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_sort_default),
                            selected = currentSortOrder == SourceSortOrder.DEFAULT,
                            onClick = { onSelectSortOrder(SourceSortOrder.DEFAULT) },
                        )
                        SourceFilterChip(
                            label = stringResource(R.string.library_source_sort_speed),
                            selected = currentSortOrder == SourceSortOrder.SEARCH_LATENCY_ASC,
                            onClick = { onSelectSortOrder(SourceSortOrder.SEARCH_LATENCY_ASC) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportSourceUrlDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    fun submit() {
        if (submitted) return
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            showError = true
        } else {
            submitted = true
            onConfirm(trimmed)
        }
    }

    YueJingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_source_import_url_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                YueJingFormField(
                    value = url,
                    onValueChange = {
                        url = it
                        showError = false
                    },
                    label = stringResource(R.string.library_source_import_url_title),
                    placeholder = stringResource(R.string.library_source_import_url_hint),
                    errorText = if (showError) stringResource(R.string.library_source_import_url_empty) else null,
                    enabled = !submitted,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitted,
                onClick = { submit() },
            ) {
                Text(
                    text = stringResource(R.string.library_remote_confirm),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.library_remote_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun SourceCheckProgressBar(
    progress: SourceCheckProgressUiState,
    onCancel: () -> Unit,
) {
    val fraction = if (progress.total > 0) {
        (progress.completed.toFloat() / progress.total.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (progress.isCancelling) {
                        stringResource(
                            R.string.library_source_check_cancelling,
                            progress.completed,
                            progress.total,
                        )
                    } else {
                        stringResource(
                            R.string.library_source_check_progress,
                            progress.completed,
                            progress.total,
                            progress.abnormalCount,
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(
                    enabled = !progress.isCancelling,
                    onClick = onCancel,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Text(
                        text = stringResource(R.string.library_source_check_cancel),
                        color = if (!progress.isCancelling) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceCheckScopeDialog(
    allCount: Int,
    enabledCount: Int,
    selectedCount: Int,
    abnormalCount: Int,
    onDismiss: () -> Unit,
    onSelectScope: (SourceCheckScope) -> Unit,
) {
    YueJingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_source_check_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stringResource(R.string.library_source_check_scope_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(2.dp))
                ScopeOptionButton(
                    label = stringResource(R.string.library_source_check_scope_all, allCount),
                    enabled = allCount > 0,
                    onClick = { onSelectScope(SourceCheckScope.ALL) },
                )
                ScopeOptionButton(
                    label = stringResource(R.string.library_source_check_scope_enabled, enabledCount),
                    enabled = enabledCount > 0,
                    onClick = { onSelectScope(SourceCheckScope.ENABLED) },
                )
                ScopeOptionButton(
                    label = stringResource(R.string.library_source_check_scope_selected, selectedCount),
                    enabled = selectedCount > 0,
                    onClick = { onSelectScope(SourceCheckScope.SELECTED) },
                )
                ScopeOptionButton(
                    label = stringResource(R.string.library_source_check_scope_abnormal, abnormalCount),
                    enabled = abnormalCount > 0,
                    onClick = { onSelectScope(SourceCheckScope.ABNORMAL) },
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.library_remote_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun ScopeOptionButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SourceCheckStatusBadge(status: SourceCheckStatus) {
    val (labelRes, tone) = statusPresentation(status)
    YueJingStatusBadge(text = stringResource(labelRes), tone = tone)
}

private fun statusPresentation(status: SourceCheckStatus) = when (status) {
        SourceCheckStatus.OK -> R.string.library_source_status_ok to YueJingBadgeTone.Success
        SourceCheckStatus.PARTIAL -> R.string.library_source_status_partial to YueJingBadgeTone.Warning
        SourceCheckStatus.TEMPORARY -> R.string.library_source_status_temporary to YueJingBadgeTone.Warning
        SourceCheckStatus.RESTRICTED -> R.string.library_source_status_restricted to YueJingBadgeTone.Warning
        SourceCheckStatus.SUSPECT -> R.string.library_source_status_suspect to YueJingBadgeTone.Warning
        SourceCheckStatus.INVALID -> R.string.library_source_status_invalid to YueJingBadgeTone.Error
        SourceCheckStatus.UNSUPPORTED -> R.string.library_source_status_unsupported to YueJingBadgeTone.Neutral
        SourceCheckStatus.UNCHECKED -> R.string.library_source_status_unchecked to YueJingBadgeTone.Neutral
    }

private fun stepLabelRes(step: SourceCheckStep): Int = when (step) {
    SourceCheckStep.PREPARE -> R.string.library_source_step_prepare
    SourceCheckStep.SEARCH -> R.string.library_source_step_search
    SourceCheckStep.DETAIL -> R.string.library_source_step_detail
    SourceCheckStep.TOC -> R.string.library_source_step_toc
    SourceCheckStep.CONTENT -> R.string.library_source_step_content
}

private val CHECK_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault())

private fun formatCheckTimestamp(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs)
        .atZone(ZoneId.systemDefault())
        .format(CHECK_TIME_FORMATTER)

private fun formatLatencyMs(ms: Long): String = when {
    ms < 1000L -> "${ms}ms"
    else -> String.format(Locale.US, "%.1fs", ms / 1000.0)
}
