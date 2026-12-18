package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingEmptyState
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoveryCategorySheet(
    categories: List<String>,
    selected: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = tokens.cardSurface,
        contentColor = colors.onSurface,
    ) {
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.discovery_action_category),
            onDismiss = rememberSheetClose(sheetState, onDismiss),
            containerColor = tokens.cardSurface,
        ) {
            if (categories.isEmpty()) {
                YueJingEmptyState(title = stringResource(R.string.discovery_no_categories))
            } else {
                val minWidth = 98.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minWidth),
                    state = rememberLazyGridState(
                        initialFirstVisibleItemIndex = categories.indexOf(selected).coerceAtLeast(0),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .selectableGroup(),
                    contentPadding = PaddingValues(horizontal = YueJingSpacing.ScreenHorizontal, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(categories, key = { it }) { name ->
                        val active = selected == name
                        val shape = RoundedCornerShape(10.dp)
                        Row(
                            modifier = Modifier
                                .clip(shape)
                                .background(
                                    if (active) colors.primaryContainer.copy(alpha = 0.55f) else tokens.cardSurfaceElevated,
                                )
                                .border(
                                    width = if (active) 1.5.dp else 0.5.dp,
                                    color = if (active) colors.primary else tokens.divider,
                                    shape = shape,
                                )
                                .selectable(
                                    selected = active,
                                    role = Role.RadioButton,
                                    onClick = { onSelect(name) },
                                )
                                .heightIn(min = YueJingSpacing.MinTouchTarget)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            if (active) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) colors.onPrimaryContainer else colors.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
