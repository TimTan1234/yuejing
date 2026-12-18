package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.SourceType

@Composable
internal fun DetailBookSourceRow(
    uiState: BookDetailUiState,
    onOpenSourceSheet: () -> Unit,
    onOpenChangeSource: () -> Unit,
    onContinue: () -> Unit,
    onStop: () -> Unit,
    onRetry: () -> Unit,
    onManualSearch: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val shelfDetail = uiState.shelfDetail
    val matchedGroup = uiState.matchedGroup
    var sourceNameExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.cardSurface)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            shelfDetail != null -> {
                val sourceName = shelfDetail.sourceName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.book_detail_format_book_source)
                val canChangeSource = shelfDetail.book.sourceType == SourceType.BOOK_SOURCE
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            if (canChangeSource) {
                                onOpenChangeSource()
                            } else {
                                sourceNameExpanded = !sourceNameExpanded
                            }
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.book_detail_source_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = sourceName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = if (sourceNameExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .animateContentSize(),
                    )
                    if (canChangeSource) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.book_detail_change_source),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.primary,
                                fontWeight = FontWeight.Medium,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            uiState.searchPaused && matchedGroup == null -> Unit
            matchedGroup == null && !uiState.searchFinished -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.book_detail_source_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = stringResource(
                            R.string.book_detail_searching_sources,
                            uiState.doneSources,
                            uiState.totalSources,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (uiState.totalSources > 0) {
                    LinearProgressIndicator(
                        progress = { (uiState.doneSources.toFloat() / uiState.totalSources).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape),
                        color = colors.primary,
                        trackColor = tokens.divider,
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(CircleShape),
                        color = colors.primary,
                        trackColor = tokens.divider,
                    )
                }
                if (uiState.searchSlow) {
                    Text(
                        text = stringResource(R.string.detail_sources_slow),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            matchedGroup != null -> {
                val activeHit = uiState.activeHit
                val isMissing = uiState.selectedHitMissing
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !uiState.isAdding && matchedGroup.hits.isNotEmpty(), onClick = onOpenSourceSheet),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.book_detail_source_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = if (isMissing) {
                            stringResource(R.string.book_detail_source_invalid)
                        } else {
                            activeHit?.sourceName.orEmpty()
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isMissing) colors.error else colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.online_search_source_count, matchedGroup.hits.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isMissing) colors.error else colors.primary,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            else -> {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = YueJingSpacing.MinTouchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.book_detail_source_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = stringResource(
                            when (uiState.sourceSearchOutcome) {
                                SourceSearchOutcome.NOT_STARTED -> R.string.detail_search_sources
                                SourceSearchOutcome.STOPPED -> R.string.detail_search_stopped_empty
                                SourceSearchOutcome.SEARCH_FAILED -> R.string.book_detail_source_search_failed
                                SourceSearchOutcome.NO_SOURCES -> R.string.book_detail_enable_sources_first
                                SourceSearchOutcome.ALL_REQUESTS_FAILED -> R.string.book_detail_all_sources_failed
                                SourceSearchOutcome.SEARCHING, SourceSearchOutcome.NO_MATCH -> R.string.book_detail_no_match
                            },
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        uiState.matchedAlias?.takeIf { matchedGroup != null }?.let {
            Text(stringResource(R.string.detail_found_by_alias, it),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (uiState.searchPaused || (matchedGroup != null && !uiState.searchFinished)) {
            Text(
                stringResource(R.string.detail_sources_checked, uiState.doneSources, uiState.totalSources),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                // Without a match the bottom bar already provides Stop.
                if (matchedGroup != null) {
                    TextButton(enabled = !uiState.isAdding, onClick = onStop) {
                        Text(stringResource(R.string.detail_stop_search))
                    }
                }
                if (uiState.searchPaused) {
                    TextButton(enabled = !uiState.isAdding, onClick = onContinue) {
                        Text(stringResource(R.string.detail_continue_search))
                    }
                }
            }
        }
        if (uiState.canStartSourceSearch && uiState.searchAttempted) {
            if (matchedGroup == null) {
                TextButton(onClick = onManualSearch, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.detail_manual_search))
                }
            } else if (uiState.searchStopped || uiState.searchFailed || uiState.selectedHitMissing) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    val status = when {
                        uiState.searchStopped -> R.string.detail_search_stopped
                        uiState.searchFailed -> R.string.detail_search_interrupted
                        else -> R.string.book_detail_source_invalid
                    }
                    Text(stringResource(status), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.detail_restart_search)) }
                }
            }
        }
        val ranked = uiState.rankedDetail?.book
        val platformUrl = ranked?.safePlatformUrl()
        if (uiState.originalSiteInSourceRow && ranked != null && platformUrl != null) {
            val uriHandler = LocalUriHandler.current
            val context = LocalContext.current
            TextButton(
                onClick = {
                    runCatching { uriHandler.openUri(platformUrl) }.onFailure {
                        Toast.makeText(context, context.getString(R.string.discovery_open_url_failed), Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .align(Alignment.End)
                    .heightIn(min = YueJingSpacing.MinTouchTarget),
            ) {
                Text(text = stringResource(ranked.platformReadLabel()), color = colors.primary)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailSourcePickerSheet(
    group: OnlineSearchGroup,
    activeHit: OnlineSearchHit?,
    selectedHitMissing: Boolean,
    isAdding: Boolean,
    onDismiss: () -> Unit,
    onSelectHit: (OnlineSearchHit) -> Unit,
    onConfirmAdd: () -> Unit,
    onStartReading: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val activeKey = activeHit?.sourceKey()
    val canConfirm = !isAdding && activeHit != null && !selectedHitMissing

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.cardSurface,
    ) {
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.online_detail_sources_title, group.hits.size),
            onDismiss = rememberSheetClose(sheetState, onDismiss),
            containerColor = tokens.cardSurface,
            footer = {
                if (isAdding) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }
                val fontScale = LocalDensity.current.fontScale
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackButtons = maxWidth < 340.dp || fontScale >= 1.3f
                    val addBtn: @Composable (Modifier) -> Unit = { mod ->
                        OutlinedButton(
                            onClick = onConfirmAdd,
                            enabled = canConfirm,
                            shape = RoundedCornerShape(12.dp),
                            modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                        ) {
                            Text(
                                text = stringResource(R.string.online_detail_add_to_shelf),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val readBtn: @Composable (Modifier) -> Unit = { mod ->
                        Button(
                            onClick = onStartReading,
                            enabled = canConfirm,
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            ) {
                if (selectedHitMissing) {
                    item(key = "invalid_notice") {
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
                            hit.searchLatencyMs?.let { ms ->
                                Text("搜索响应 $ms ms", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailChangeSourceSheet(
    searchState: OnlineSearchState,
    currentSourceId: String?,
    isChanging: Boolean,
    errorMessage: String?,
    onSelectHit: (OnlineSearchHit) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val hits = remember(searchState.groups) { searchState.groups.flatMap { it.hits } }

    ModalBottomSheet(
        onDismissRequest = { if (!isChanging) onDismiss() },
        sheetState = sheetState,
        containerColor = tokens.cardSurface,
    ) {
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.book_detail_change_source_title),
            onDismiss = if (isChanging) ({}) else rememberSheetClose(sheetState, onDismiss),
            containerColor = tokens.cardSurface,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!searchState.finished || isChanging) {
                    if (isChanging) {
                        Text(
                            text = stringResource(R.string.book_detail_change_source_switching),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.primary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        )
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .height(3.dp)
                                .clip(CircleShape),
                            color = colors.primary,
                            trackColor = tokens.divider,
                        )
                    } else {
                        Text(
                            text = stringResource(
                                R.string.book_detail_searching_sources,
                                searchState.doneSources,
                                searchState.totalSources,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                        )
                        if (searchState.totalSources > 0) {
                            LinearProgressIndicator(
                                progress = {
                                    (searchState.doneSources.toFloat() / searchState.totalSources).coerceIn(0f, 1f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .height(3.dp)
                                    .clip(CircleShape),
                                color = colors.primary,
                                trackColor = tokens.divider,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                                    .height(3.dp)
                                    .clip(CircleShape),
                                color = colors.primary,
                                trackColor = tokens.divider,
                            )
                        }
                    }
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }

                if (hits.isEmpty() && searchState.finished) {
                    Text(
                        text = stringResource(R.string.book_detail_change_source_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        items(hits, key = { "${it.sourceId}::${it.bookUrl}" }) { hit ->
                            val isCurrent = hit.sourceId == currentSourceId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = YueJingSpacing.MinTouchTarget)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isChanging && !isCurrent) {
                                        onSelectHit(hit)
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = hit.sourceName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isCurrent) colors.primary else colors.onSurface,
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
                                if (isCurrent) {
                                    Text(
                                        text = stringResource(R.string.book_detail_change_source_current),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.primary,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
                        }
                    }
                }
            }
        }
    }
}
