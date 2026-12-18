package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.LocalPageActive
import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import com.yuejing.reader.core.model.sourceKindLabels
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.component.YueJingLoadingState
import com.yuejing.reader.core.designsystem.component.YueJingSearchBar
import com.yuejing.reader.core.designsystem.component.YueJingStatusBadge
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import com.yuejing.reader.core.designsystem.component.YueJingBadgeTone
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit

@Composable
internal fun OnlineSearchPage(
    sessionId: Long,
    initialKeyword: String,
    onBack: () -> Unit,
    onReadBook: (String) -> Unit,
) {
    val vm: OnlineSearchViewModel = hiltViewModel()
    val liveState by vm.uiState.collectAsStateWithLifecycle()
    // Reset the session immediately, but keep the last results visible while leaving.
    var leaving by remember(sessionId) { mutableStateOf<OnlineSearchUiState?>(null) }
    val uiState = leaving ?: liveState
    val searchState = uiState.searchState
    val keyboardController = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val addedToast = stringResource(R.string.online_detail_added_toast)
    val exitSearch: () -> Unit = {
        keyboardController?.hide()
        leaving = uiState
        vm.resetSearchSession()
        onBack()
    }

    BackHandler(enabled = LocalPageActive.current, onBack = exitSearch)

    LaunchedEffect(vm, sessionId, initialKeyword) {
        vm.openSession(sessionId, initialKeyword)
    }

    LaunchedEffect(uiState.pendingAddedToastEventId) {
        val eventId = uiState.pendingAddedToastEventId ?: return@LaunchedEffect
        Toast.makeText(context, addedToast, Toast.LENGTH_SHORT).show()
        vm.consumeAddedToast(eventId)
    }

    DisposableEffect(Unit) {
        onDispose { vm.cancelSearch() }
    }

    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val metaSeparator = stringResource(R.string.discovery_meta_separator)

    YueJingSubPageScaffold {
        YueJingTopBar(
            onBack = exitSearch,
            title = {
                YueJingSearchBar(
                    value = uiState.inputQuery,
                    onValueChange = vm::updateInputQuery,
                    placeholder = stringResource(R.string.online_search_placeholder),
                    onSearch = {
                        keyboardController?.hide()
                        vm.startSearch(uiState.inputQuery)
                    },
                    modifier = Modifier.padding(end = 12.dp),
                )
            },
        )

        if (!searchState.finished) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (searchState.totalSources > 0) {
                    val progress = (searchState.doneSources.toFloat() / searchState.totalSources)
                        .coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = stringResource(
                        R.string.online_search_progress,
                        searchState.doneSources,
                        searchState.totalSources,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                searchState.groups.isEmpty() && !searchState.finished -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        YueJingLoadingState(
                            message = stringResource(R.string.online_search_searching),
                        )
                    }
                }

                searchState.groups.isEmpty() && searchState.finished -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        YueJingEmptyState(
                            title = stringResource(uiState.emptyResultTitle),
                            subtitle = if (searchState.failedSources in 1 until searchState.totalSources) {
                                stringResource(
                                    R.string.online_search_failed_sources,
                                    searchState.failedSources,
                                )
                            } else {
                                null
                            },
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(searchState.groups, key = { it.bookKey }) { group ->
                            OnlineSearchGroupRow(
                                group = group,
                                metaSeparator = metaSeparator,
                                onClick = { vm.openDetail(group) },
                            )
                        }
                        if (searchState.failedSources > 0) {
                            item(key = "failed_sources_footer") {
                                Text(
                                    text = stringResource(
                                        R.string.online_search_failed_sources,
                                        searchState.failedSources,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.selectedGroup?.let { group ->
        OnlineBookDetailSheet(
            group = group,
            activeHit = uiState.activeHit,
            selectedHitMissing = uiState.selectedHitMissing,
            isAdding = uiState.isAdding,
            addError = uiState.addError,
            onDismiss = vm::dismissDetail,
            onSelectHit = vm::selectHit,
            onAddToShelf = { vm.addOrRead(openReaderAfterAdd = false, onOpenReader = onReadBook) },
            onStartReading = { vm.addOrRead(openReaderAfterAdd = true, onOpenReader = onReadBook) },
        )
    }
}

@Composable
private fun OnlineSearchGroupRow(
    group: OnlineSearchGroup,
    metaSeparator: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val kind = remember(group) {
        group.hits.firstNotNullOfOrNull { hit ->
            sourceKindLabels(hit.kind).take(3).joinToString(metaSeparator).takeIf(String::isNotBlank)
        }
    }
    val latestChapter = remember(group) {
        group.hits.firstNotNullOfOrNull { it.lastChapter?.takeIf(String::isNotBlank) }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OnlineBookCover(
                title = group.name,
                coverUrl = group.coverUrl,
                modifier = Modifier.width(62.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (group.shelfBookId != null) {
                        YueJingStatusBadge(
                            text = stringResource(R.string.online_search_on_shelf),
                            tone = YueJingBadgeTone.Accent,
                        )
                    }
                }
                val metaText = listOfNotNull(
                    group.author.ifBlank { stringResource(R.string.online_detail_author_unknown) },
                    kind,
                ).joinToString(metaSeparator)
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!latestChapter.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.online_search_latest_chapter, latestChapter),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.online_search_source_count, group.hits.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnlineBookDetailSheet(
    group: OnlineSearchGroup,
    activeHit: OnlineSearchHit?,
    selectedHitMissing: Boolean,
    isAdding: Boolean,
    addError: String?,
    onDismiss: () -> Unit,
    onSelectHit: (OnlineSearchHit) -> Unit,
    onAddToShelf: () -> Unit,
    onStartReading: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val activeKey = activeHit?.sourceKey()
    val canSubmit = !isAdding && activeHit != null && !selectedHitMissing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
    ) {
        YueJingBottomSheetScaffold(
            title = group.name,
            subtitle = group.author.ifBlank { stringResource(R.string.online_detail_author_unknown) },
            onDismiss = rememberSheetClose(sheetState, onDismiss),
            containerColor = colors.surface,
            footer = {
                if (isAdding) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }
                if (addError != null) {
                    Text(
                        text = addError.ifBlank { stringResource(R.string.online_detail_add_failed) },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                val fontScale = LocalDensity.current.fontScale
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackButtons = maxWidth < 340.dp || fontScale >= 1.3f
                    val addBtn: @Composable (Modifier) -> Unit = { mod ->
                        OutlinedButton(
                            onClick = onAddToShelf,
                            enabled = canSubmit && group.shelfBookId == null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                        ) {
                            if (isAdding) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = stringResource(
                                    if (group.shelfBookId != null) {
                                        R.string.online_search_on_shelf
                                    } else {
                                        R.string.online_detail_add_to_shelf
                                    },
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val readBtn: @Composable (Modifier) -> Unit = { mod ->
                        Button(
                            onClick = onStartReading,
                            enabled = if (group.shelfBookId != null) !isAdding else canSubmit,
                            shape = RoundedCornerShape(12.dp),
                            modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.online_detail_start_reading),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (stackButtons) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            addBtn(Modifier.fillMaxWidth())
                            readBtn(Modifier.fillMaxWidth())
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            addBtn(Modifier.weight(1f))
                            readBtn(Modifier.weight(1f))
                        }
                    }
                }
            },
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            ) {
                item(key = "book_overview") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        OnlineBookCover(
                            title = group.name,
                            coverUrl = group.coverUrl,
                            modifier = Modifier.width(64.dp),
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (!group.intro.isNullOrBlank()) {
                                Text(
                                    text = group.intro.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.online_detail_sources_title, group.hits.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.online_detail_sources_title, group.hits.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }

                if (selectedHitMissing) {
                    item(key = "selected_missing") {
                        Text(
                            text = stringResource(R.string.book_detail_source_invalid),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                    }
                }

                items(group.hits, key = { "${it.sourceId}::${it.bookUrl}" }) { hit ->
                    val isSelected = activeKey != null && hit.sourceKey() == activeKey
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = YueJingSpacing.MinTouchTarget)
                            .clip(RoundedCornerShape(8.dp))
                            .selectable(
                                selected = isSelected,
                                enabled = !isAdding,
                                role = Role.RadioButton,
                                onClick = { onSelectHit(hit) },
                            )
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            enabled = !isAdding,
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 8.dp),
                        ) {
                            Text(
                                text = hit.sourceName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 2,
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
                    HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                }
            }
        }
    }
}

@Composable
private fun OnlineBookCover(
    title: String,
    coverUrl: String?,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = modifier
            .aspectRatio(.75f)
            .clip(RoundedCornerShape(4.dp))
            .background(tokens.discoveryCoverPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(5.dp),
            color = tokens.discoveryOnCoverPlaceholder,
            fontFamily = FontFamily.Serif,
            maxLines = 3,
            fontSize = 12.sp,
            overflow = TextOverflow.Ellipsis,
        )
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
