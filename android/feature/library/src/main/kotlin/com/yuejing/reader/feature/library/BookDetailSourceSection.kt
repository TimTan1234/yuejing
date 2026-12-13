package com.yuejing.reader.feature.library

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.OnlineSearchGroup
import com.yuejing.reader.core.model.OnlineSearchHit

@Composable
internal fun DetailBookSourceRow(
    uiState: BookDetailUiState,
    onOpenSourceSheet: () -> Unit,
    onRetrySearch: () -> Unit,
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
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            shelfDetail != null -> {
                val sourceName = shelfDetail.sourceName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.book_detail_format_book_source)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = YueJingSpacing.MinTouchTarget)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { sourceNameExpanded = !sourceNameExpanded },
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
                }
            }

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
                        text = stringResource(R.string.book_detail_no_sources),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onRetrySearch,
                        modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                    ) {
                        Text(
                            text = stringResource(R.string.library_browse_retry),
                            color = colors.primary,
                        )
                    }
                }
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
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.online_detail_sources_title, group.hits.size),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
            )
            if (selectedHitMissing) {
                Text(
                    text = stringResource(R.string.book_detail_source_invalid),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                group.hits.forEach { hit ->
                    val isSelected = activeKey != null && hit.sourceKey() == activeKey
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = YueJingSpacing.MinTouchTarget)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isAdding) { onSelectHit(hit) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = if (isAdding) null else {
                                { onSelectHit(hit) }
                            },
                            enabled = !isAdding,
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp),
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
                }
            }
            if (isAdding) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onConfirmAdd,
                    enabled = canConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = YueJingSpacing.MinTouchTarget),
                ) {
                    Text(stringResource(R.string.online_detail_add_to_shelf))
                }
                Button(
                    onClick = onStartReading,
                    enabled = canConfirm,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = YueJingSpacing.MinTouchTarget),
                ) {
                    Text(stringResource(R.string.online_detail_start_reading))
                }
            }
        }
    }
}
