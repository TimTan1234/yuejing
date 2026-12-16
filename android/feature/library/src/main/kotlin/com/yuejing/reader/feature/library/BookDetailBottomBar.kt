package com.yuejing.reader.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.DiscoveryPlatform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun DetailBottomBar(
    uiState: BookDetailUiState,
    onReadBook: (String) -> Unit,
    onAddFirstAndRead: () -> Unit,
    onAddToShelf: () -> Unit,
    onOpenSourceSheet: () -> Unit,
    onRetrySearch: () -> Unit,
    onStopSearch: () -> Unit,
    onManualSearch: () -> Unit,
    onManageSources: () -> Unit,
    onOpenToc: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val uriHandler = LocalUriHandler.current
    val fontScale = LocalDensity.current.fontScale
    val ranked = uiState.rankedDetail?.book
    val platformUrl = ranked?.safePlatformUrl()
    var linkFailed by androidx.compose.runtime.saveable.rememberSaveable(ranked?.compositeId) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val openExit: () -> Unit = {
        if (platformUrl != null && !linkFailed) {
            runCatching { uriHandler.openUri(platformUrl) }.onFailure { linkFailed = true; onManualSearch() }
        } else onManualSearch()
        Unit
    }
    val shape = RoundedCornerShape(12.dp)
    val action = uiState.actionState
    Surface(color = tokens.cardSurface, shadowElevation = 4.dp) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val stacked = maxWidth < 350.dp || fontScale >= 1.3f
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (action != DetailActionState.ON_SHELF && action != DetailActionState.SEARCHING &&
                        !(action == DetailActionState.TERMINAL && !uiState.searchAttempted)
                    ) {
                        Text(
                            text = when {
                                uiState.isAdding -> stringResource(R.string.detail_adding)
                                uiState.selectedHitMissing -> stringResource(R.string.book_detail_source_invalid)
                                uiState.activeHit != null -> stringResource(R.string.detail_source_ready,
                                    uiState.activeHit!!.sourceName, uiState.matchedGroup?.hits?.size ?: 0)
                                !uiState.searchFinished -> stringResource(R.string.book_detail_searching_sources,
                                    uiState.doneSources, uiState.totalSources)
                                else -> stringResource(when (uiState.sourceSearchOutcome) {
                                    SourceSearchOutcome.NOT_STARTED -> R.string.detail_search_sources
                                    SourceSearchOutcome.STOPPED -> R.string.detail_search_stopped
                                    SourceSearchOutcome.NO_SOURCES -> R.string.book_detail_enable_sources_first
                                    SourceSearchOutcome.SEARCH_FAILED -> R.string.book_detail_source_search_failed
                                    SourceSearchOutcome.ALL_REQUESTS_FAILED -> R.string.book_detail_all_sources_failed
                                    else -> R.string.book_detail_no_match
                                })
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    uiState.addError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    TwoActionContainer(stacked = stacked,
                        secondary = { mod ->
                            OutlinedButton(
                                onClick = when (action) {
                                    DetailActionState.ON_SHELF -> onOpenToc
                                    DetailActionState.ADDING, DetailActionState.READY -> onAddToShelf
                                    DetailActionState.RESELECT -> onOpenSourceSheet
                                    DetailActionState.SEARCHING -> onStopSearch
                                    DetailActionState.TERMINAL -> if (uiState.sourceSearchOutcome == SourceSearchOutcome.NO_SOURCES)
                                        onManageSources else onRetrySearch
                                },
                                enabled = action != DetailActionState.ADDING &&
                                    (action != DetailActionState.ON_SHELF || uiState.shelfDetail != null),
                                shape = shape, modifier = mod.heightIn(min = 48.dp),
                            ) {
                                Text(stringResource(when (action) {
                                    DetailActionState.ON_SHELF -> R.string.detail_catalog
                                    DetailActionState.ADDING, DetailActionState.READY -> R.string.online_detail_add_to_shelf
                                    DetailActionState.RESELECT -> R.string.book_detail_reselect_source
                                    DetailActionState.SEARCHING -> R.string.detail_stop_search
                                    DetailActionState.TERMINAL -> if (uiState.sourceSearchOutcome == SourceSearchOutcome.NO_SOURCES)
                                        R.string.detail_manage_sources else if (uiState.searchAttempted)
                                        R.string.detail_restart_search else R.string.detail_search_sources
                                }))
                            }
                        },
                        primary = { mod ->
                            Button(
                                onClick = when (action) {
                                    DetailActionState.ON_SHELF -> ({
                                        val id = uiState.existingBookId
                                        if (id != null) onReadBook(id)
                                    })
                                    DetailActionState.ADDING, DetailActionState.READY -> onAddFirstAndRead
                                    DetailActionState.RESELECT -> onOpenSourceSheet
                                    else -> openExit
                                },
                                enabled = action != DetailActionState.ADDING,
                                shape = shape, modifier = mod.heightIn(min = 48.dp),
                            ) {
                                if (action == DetailActionState.ADDING) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(when (action) {
                                    DetailActionState.ON_SHELF -> stringResource(R.string.book_detail_read_continue)
                                    DetailActionState.READY -> stringResource(R.string.detail_add_and_read)
                                    DetailActionState.ADDING -> stringResource(R.string.detail_adding)
                                    DetailActionState.RESELECT -> stringResource(R.string.book_detail_reselect_source)
                                    else -> if (platformUrl != null && !linkFailed) stringResource(
                                        if (ranked?.platform == DiscoveryPlatform.JJWXC) R.string.discovery_read_on_jjwxc
                                        else R.string.discovery_read_on_qidian,
                                    ) else stringResource(R.string.detail_manual_search)
                                })
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun TwoActionContainer(
    stacked: Boolean,
    secondary: @Composable (Modifier) -> Unit,
    primary: @Composable (Modifier) -> Unit,
) {
    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            secondary(Modifier.fillMaxWidth())
            primary(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            secondary(Modifier.weight(1f))
            primary(Modifier.weight(1f))
        }
    }
}
