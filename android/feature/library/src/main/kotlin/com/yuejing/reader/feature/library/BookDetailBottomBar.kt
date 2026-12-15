package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.BookReadingProgressState
import com.yuejing.reader.core.model.DiscoveryPlatform

@Composable
internal fun DetailBottomBar(
    uiState: BookDetailUiState,
    onReadBook: (String) -> Unit,
    onAddFirstAndRead: () -> Unit,
    onAddToShelf: () -> Unit,
    onOpenSourceSheet: () -> Unit,
    onRetrySearch: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val fontScale = LocalDensity.current.fontScale
    val buttonShape = RoundedCornerShape(12.dp)

    Surface(
        color = tokens.cardSurface,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = YueJingSpacing.ScreenHorizontal, vertical = 10.dp),
            ) {
                val stackActions = maxWidth < 350.dp || fontScale >= 1.3f
                val shelfDetail = uiState.shelfDetail

                if (shelfDetail != null) {
                    val progressState = shelfDetail.readingProgressState()
                    val showContinue = progressState != BookReadingProgressState.UNREAD
                    val readLabel = stringResource(
                        if (showContinue) R.string.book_detail_read_continue else R.string.online_detail_start_reading,
                    )
                    if (stackActions) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.book_detail_on_shelf_check),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                            Button(
                                onClick = { onReadBook(shelfDetail.book.id) },
                                shape = buttonShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                Text(text = readLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.book_detail_on_shelf_check),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = { onReadBook(shelfDetail.book.id) },
                                shape = buttonShape,
                                modifier = Modifier.heightIn(min = YueJingSpacing.MinTouchTarget),
                                contentPadding = PaddingValues(horizontal = 24.dp),
                            ) {
                                Text(text = readLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                } else {
                    val ranked = uiState.rankedDetail
                    val matchedGroup = uiState.matchedGroup
                    when {
                        matchedGroup == null && !uiState.searchFinished -> {
                            TwoActionContainer(
                                stacked = stackActions,
                                secondary = { mod ->
                                    OutlinedButton(
                                        onClick = {},
                                        enabled = false,
                                        shape = buttonShape,
                                        modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.online_detail_add_to_shelf),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                primary = { mod ->
                                    Button(
                                        onClick = {},
                                        enabled = false,
                                        shape = buttonShape,
                                        modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = colors.onSurfaceVariant,
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.online_search_searching),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                            )
                        }

                        matchedGroup != null && uiState.selectedHitMissing -> {
                            Button(
                                onClick = onOpenSourceSheet,
                                enabled = !uiState.isAdding && matchedGroup.hits.isNotEmpty(),
                                shape = buttonShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = YueJingSpacing.MinTouchTarget),
                            ) {
                                Text(
                                    text = stringResource(R.string.book_detail_reselect_source),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        matchedGroup != null -> {
                            TwoActionContainer(
                                stacked = stackActions,
                                secondary = { mod ->
                                    OutlinedButton(
                                        onClick = onAddToShelf,
                                        enabled = !uiState.isAdding && uiState.activeHit != null,
                                        shape = buttonShape,
                                        modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.online_detail_add_to_shelf),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                                primary = { mod ->
                                    Button(
                                        onClick = onAddFirstAndRead,
                                        enabled = !uiState.isAdding && uiState.activeHit != null,
                                        shape = buttonShape,
                                        modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                                    ) {
                                        if (uiState.isAdding) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = colors.onPrimary,
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                        }
                                        Text(
                                            text = stringResource(R.string.online_detail_start_reading),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                },
                            )
                        }

                        else -> {
                            if (ranked != null && uiState.originalSiteInBottomBar) {
                                val readOnSourceLabel = stringResource(
                                    if (ranked.book.platform == DiscoveryPlatform.JJWXC) {
                                        R.string.discovery_read_on_jjwxc
                                    } else {
                                        R.string.discovery_read_on_qidian
                                    },
                                )
                                val openOriginalSite = {
                                    runCatching {
                                        uriHandler.openUri(ranked.book.resolvedUrl)
                                    }.onFailure {
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.discovery_open_url_failed),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    Unit
                                }
                                TwoActionContainer(
                                    stacked = stackActions,
                                    secondary = { mod ->
                                        OutlinedButton(
                                            onClick = openOriginalSite,
                                            shape = buttonShape,
                                            modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                                        ) {
                                            Text(
                                                text = readOnSourceLabel,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                    primary = { mod ->
                                        Button(
                                            onClick = onRetrySearch,
                                            shape = buttonShape,
                                            modifier = mod.heightIn(min = YueJingSpacing.MinTouchTarget),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.library_browse_retry),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    },
                                )
                            } else {
                                Button(
                                    onClick = onRetrySearch,
                                    shape = buttonShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = YueJingSpacing.MinTouchTarget),
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_browse_retry),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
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
