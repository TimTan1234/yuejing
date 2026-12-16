package com.yuejing.reader.feature.reader

import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.theme.YueJingColors
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.data.ReaderFont
import com.yuejing.reader.core.model.CacheProgress
import com.yuejing.reader.core.model.Chapter
import com.yuejing.reader.core.model.OnlineSearchHit
import com.yuejing.reader.core.model.OnlineSearchState
import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.core.model.ReaderColorPreset
import com.yuejing.reader.core.model.ReaderSettings
import com.yuejing.reader.core.model.TapAction
import com.yuejing.reader.core.model.TapZoneMode
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val FONT_IMPORT_MIME_TYPES = arrayOf(
    "font/ttf",
    "font/otf",
    "application/x-font-ttf",
    "application/vnd.ms-opentype",
    "application/octet-stream",
)

private val MARGIN_STOPS_DP: List<Float?> = listOf(14f, 18f, null, 26f, 32f)
private val LINE_HEIGHT_STOPS: List<Float> = listOf(1.15f, 1.25f, 1.40f, 1.60f, 1.80f)

@Immutable
internal data class ReaderPanelColors(
    val background: Color,
    val surfaceElevated: Color,
    val text: Color,
    val secondaryText: Color,
    val divider: Color,
    val accent: Color,
    val onAccent: Color,
    val error: Color,
    val onError: Color,
    val isDark: Boolean,
) {
    companion object {
        fun from(preset: ReaderColorPreset): ReaderPanelColors {
            val isDark = preset == ReaderColorPreset.CHARCOAL_DARK ||
                preset == ReaderColorPreset.AMOLED_BLACK
            val baseBg = Color(preset.backgroundArgb)
            val baseBody = Color(preset.bodyArgb)
            return ReaderPanelColors(
                background = lerp(baseBg, baseBody, 0.06f),
                surfaceElevated = lerp(baseBg, baseBody, 0.12f),
                text = baseBody,
                secondaryText = Color(preset.headerArgb),
                divider = lerp(baseBg, baseBody, 0.16f),
                accent = if (isDark) YueJingColors.DarkPrimary else YueJingColors.LightPrimary,
                onAccent = if (isDark) YueJingColors.DarkOnPrimary else YueJingColors.LightOnPrimary,
                error = if (isDark) Color(0xFFFF9EA3) else Color(0xFF9E1B28),
                onError = if (isDark) Color(0xFF3E000A) else Color.White,
                isDark = isDark,
            )
        }
    }
}

private object ReaderMenuIcons {
    val NightMoon: ImageVector by lazy {
        ImageVector.Builder(
            name = "NightMoon",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 3f)
                arcToRelative(9f, 9f, 0f, true, false, 9f, 9f)
                curveToRelative(0f, -0.46f, -0.04f, -0.92f, -0.1f, -1.36f)
                arcToRelative(5.389f, 5.389f, 0f, false, true, -4.4f, 2.26f)
                arcToRelative(5.403f, 5.403f, 0f, false, true, -3.14f, -9.8f)
                curveToRelative(-0.44f, -0.06f, -0.9f, -0.1f, -1.36f, -0.1f)
                close()
            }
        }.build()
    }

    val DaySun: ImageVector by lazy {
        ImageVector.Builder(
            name = "DaySun",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(12f, 7f)
                arcToRelative(5f, 5f, 0f, true, false, 0f, 10f)
                arcToRelative(5f, 5f, 0f, true, false, 0f, -10f)
                close()
                moveTo(11f, 1f); horizontalLineTo(13f); verticalLineTo(4f); horizontalLineTo(11f); close()
                moveTo(11f, 20f); horizontalLineTo(13f); verticalLineTo(23f); horizontalLineTo(11f); close()
                moveTo(1f, 11f); horizontalLineTo(4f); verticalLineTo(13f); horizontalLineTo(1f); close()
                moveTo(20f, 11f); horizontalLineTo(23f); verticalLineTo(13f); horizontalLineTo(20f); close()
                moveTo(4.22f, 5.64f); lineTo(5.64f, 4.22f); lineTo(7.76f, 6.34f); lineTo(6.34f, 7.76f); close()
                moveTo(16.24f, 17.66f); lineTo(17.66f, 16.24f); lineTo(19.78f, 18.36f); lineTo(18.36f, 19.78f); close()
                moveTo(18.36f, 4.22f); lineTo(19.78f, 5.64f); lineTo(17.66f, 7.76f); lineTo(16.24f, 6.34f); close()
                moveTo(6.34f, 16.24f); lineTo(7.76f, 17.66f); lineTo(5.64f, 19.78f); lineTo(4.22f, 18.36f); close()
            }
        }.build()
    }

    val BookmarkFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookmarkFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(17f, 3f)
                horizontalLineTo(7f)
                curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                verticalLineTo(21f)
                lineTo(12f, 18f)
                lineTo(19f, 21f)
                verticalLineTo(5f)
                curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                close()
            }
        }.build()
    }

    val BookmarkBorder: ImageVector by lazy {
        ImageVector.Builder(
            name = "BookmarkBorder",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(17f, 3f)
                horizontalLineTo(7f)
                curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                verticalLineTo(21f)
                lineTo(12f, 18f)
                lineTo(19f, 21f)
                verticalLineTo(5f)
                curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                close()
                moveTo(17f, 18f)
                lineTo(12f, 15.82f)
                lineTo(7f, 18f)
                verticalLineTo(5f)
                horizontalLineTo(17f)
                verticalLineTo(18f)
                close()
            }
        }.build()
    }

    val PageTurn: ImageVector by lazy {
        ImageVector.Builder(
            name = "PageTurn",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19f, 3f); horizontalLineTo(5f)
                curveToRelative(-1.1f, 0f, -2f, 0.9f, -2f, 2f)
                verticalLineTo(19f)
                curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
                horizontalLineTo(14f)
                lineTo(21f, 14f)
                verticalLineTo(5f)
                curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
                close()
                moveTo(5f, 19f); verticalLineTo(5f); horizontalLineTo(19f)
                verticalLineTo(13f); horizontalLineTo(13f); verticalLineTo(19f); close()
            }
        }.build()
    }
}

@Composable
internal fun ReaderTopMenuBar(
    bookTitle: String,
    isBookmarked: Boolean,
    colors: ReaderPanelColors,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onToggleBookmark: () -> Unit,
    modifier: Modifier = Modifier,
    isOnlineBook: Boolean = false,
    cacheProgress: CacheProgress? = null,
    onOpenChangeSource: () -> Unit = {},
    onCacheNext50: () -> Unit = {},
    onCacheAll: () -> Unit = {},
    onCancelCaching: () -> Unit = {},
) {
    var overflowExpanded by remember { mutableStateOf(false) }

    Surface(
        color = colors.background,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(YueJingSpacing.MinTouchTarget)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.reader_back),
                        tint = colors.text,
                    )
                }
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onSearch) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.reader_action_search),
                        tint = colors.text,
                    )
                }
                IconButton(onClick = onToggleBookmark) {
                    Icon(
                        imageVector = if (isBookmarked) {
                            ReaderMenuIcons.BookmarkFilled
                        } else {
                            ReaderMenuIcons.BookmarkBorder
                        },
                        contentDescription = stringResource(R.string.reader_action_bookmark),
                        tint = if (isBookmarked) colors.accent else colors.text,
                    )
                }
                if (isOnlineBook) {
                    Box {
                        IconButton(onClick = { overflowExpanded = true }) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = stringResource(R.string.reader_menu_more),
                                tint = colors.text,
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                            containerColor = colors.surfaceElevated,
                        ) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(R.string.reader_menu_change_source),
                                        color = colors.text,
                                    )
                                },
                                onClick = {
                                    overflowExpanded = false
                                    onOpenChangeSource()
                                },
                            )
                            val running = cacheProgress?.running == true
                            if (running && cacheProgress != null) {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(
                                                R.string.reader_menu_caching_cancel,
                                                cacheProgress.done,
                                                cacheProgress.total,
                                            ),
                                            color = colors.accent,
                                        )
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        onCancelCaching()
                                    },
                                )
                            } else {
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.reader_menu_cache_next_50),
                                            color = colors.text,
                                        )
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        onCacheNext50()
                                    },
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = stringResource(R.string.reader_menu_cache_all),
                                            color = colors.text,
                                        )
                                    },
                                    onClick = {
                                        overflowExpanded = false
                                        onCacheAll()
                                    },
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangeSourceBottomSheet(
    searchState: OnlineSearchState,
    currentSourceId: String?,
    isChanging: Boolean,
    errorMessage: String?,
    colors: ReaderPanelColors,
    onDismiss: () -> Unit,
    onSelectHit: (OnlineSearchHit) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hits = searchState.groups.firstOrNull()?.hits.orEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
    ) {
        ModalBottomSheetSystemBarsEffect(sheetBackground = colors.background)
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.reader_change_source_title),
            subtitle = if (!searchState.finished) {
                stringResource(
                    R.string.reader_change_source_progress,
                    searchState.doneSources,
                    searchState.totalSources,
                )
            } else {
                null
            },
            onDismiss = onDismiss,
            containerColor = colors.background,
            contentColor = colors.text,
            secondaryContentColor = colors.secondaryText,
            dividerColor = colors.divider,
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            ) {
                if (!searchState.finished) {
                    item(key = "search_progress") {
                        if (searchState.totalSources > 0) {
                            val progress = (searchState.doneSources.toFloat() / searchState.totalSources)
                                .coerceIn(0f, 1f)
                            LinearProgressIndicator(
                                progress = { progress },
                                color = colors.accent,
                                trackColor = colors.divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                            )
                        } else {
                            LinearProgressIndicator(
                                color = colors.accent,
                                trackColor = colors.divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 10.dp),
                            )
                        }
                    }
                }

                if (isChanging) {
                    item(key = "changing_progress") {
                        LinearProgressIndicator(
                            color = colors.accent,
                            trackColor = colors.divider,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp),
                        )
                    }
                }

                if (errorMessage != null) {
                    item(key = "error") {
                        Text(
                            text = errorMessage.ifBlank { stringResource(R.string.reader_change_source_failed) },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                }

                when {
                    hits.isEmpty() && !searchState.finished -> {
                        item(key = "searching_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.reader_change_source_searching),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }

                    hits.isEmpty() && searchState.finished -> {
                        item(key = "finished_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(R.string.reader_change_source_empty),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.secondaryText,
                                )
                            }
                        }
                    }

                    else -> {
                        items(hits, key = { "${it.sourceId}::${it.bookUrl}" }) { hit ->
                            val isCurrent = hit.sourceId == currentSourceId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = YueJingSpacing.MinTouchTarget)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isCurrent && !isChanging) {
                                        onSelectHit(hit)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = hit.sourceName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = if (isCurrent) colors.secondaryText else colors.text,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (!hit.lastChapter.isNullOrBlank()) {
                                        Text(
                                            text = stringResource(
                                                R.string.reader_change_source_latest,
                                                hit.lastChapter.orEmpty(),
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.secondaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (isCurrent) {
                                    Text(
                                        text = stringResource(R.string.reader_change_source_current),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.accent,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReaderBottomMenuBar(
    chapters: List<Chapter>,
    currentChapterIndex: Int,
    colors: ReaderPanelColors,
    singleChapterPage: PageRenderData?,
    onJumpToPage: (Int) -> Unit,
    onJumpToChapter: (Int) -> Unit,
    onOpenToc: () -> Unit,
    onToggleDayNight: () -> Unit,
    onOpenPageTurn: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val byPage = singleChapterPage != null
    val count = singleChapterPage?.pagesIncludingCover ?: chapters.size
    val maxIndex = (count - 1).coerceAtLeast(0)
    val current = (singleChapterPage?.pageIndex ?: currentChapterIndex).coerceIn(0, maxIndex)
    val jump = if (byPage) onJumpToPage else onJumpToChapter
    var dragValue by remember(byPage, current, count) { mutableStateOf<Float?>(null) }
    val preview = dragValue?.roundToInt()?.coerceIn(0, maxIndex) ?: current
    val position = if (byPage) {
        stringResource(R.string.reader_page_position, preview + 1, count)
    } else {
        stringResource(R.string.reader_chapter_position, preview + 1, count, chapters.getOrNull(preview)?.title.orEmpty())
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (dragValue != null && count > 1) {
            Surface(
                color = colors.background,
                shape = RoundedCornerShape(10.dp),
                tonalElevation = 4.dp,
                shadowElevation = 4.dp,
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 10.dp)
                    .border(0.5.dp, colors.divider, RoundedCornerShape(10.dp)),
            ) {
                Text(
                    text = position,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }

        Surface(
            color = colors.background,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

                if (count > 1) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(
                            enabled = current > 0,
                            onClick = { jump(current - 1) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = stringResource(if (byPage) R.string.reader_prev_page else R.string.reader_prev_chapter),
                                color = if (current > 0) colors.text else colors.secondaryText.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }

                        Slider(
                            value = dragValue ?: current.toFloat(),
                            onValueChange = { dragValue = it },
                            onValueChangeFinished = {
                                val target = dragValue?.roundToInt()?.coerceIn(0, maxIndex)
                                dragValue = null
                                if (target != null && target != current) jump(target)
                            },
                            valueRange = 0f..maxIndex.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.accent,
                                activeTrackColor = colors.accent,
                                inactiveTrackColor = colors.divider,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp)
                                .semantics { stateDescription = position },
                        )

                        TextButton(
                            enabled = current < maxIndex,
                            onClick = { jump(current + 1) },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = stringResource(if (byPage) R.string.reader_next_page else R.string.reader_next_chapter),
                                color = if (current < maxIndex) colors.text else colors.secondaryText.copy(alpha = 0.45f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                // 第二行：4 个图标按钮（目录 / 夜间日间 / 翻页 / 设置）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BottomMenuIconButton(
                        icon = Icons.Default.Menu,
                        label = stringResource(R.string.reader_toc),
                        colors = colors,
                        onClick = onOpenToc,
                    )
                    BottomMenuIconButton(
                        icon = if (colors.isDark) ReaderMenuIcons.DaySun else ReaderMenuIcons.NightMoon,
                        label = stringResource(
                            if (colors.isDark) R.string.reader_menu_day else R.string.reader_menu_night,
                        ),
                        colors = colors,
                        onClick = onToggleDayNight,
                    )
                    BottomMenuIconButton(
                        icon = ReaderMenuIcons.PageTurn,
                        label = stringResource(R.string.reader_menu_page_turn),
                        colors = colors,
                        onClick = onOpenPageTurn,
                    )
                    BottomMenuIconButton(
                        icon = Icons.Default.Settings,
                        label = stringResource(R.string.reader_menu_settings),
                        colors = colors,
                        onClick = onOpenSettings,
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomMenuIconButton(
    icon: ImageVector,
    label: String,
    colors: ReaderPanelColors,
    onClick: () -> Unit,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = colors.text,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.text,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun ReaderSettingsBottomSheet(
    settings: ReaderSettings,
    fonts: List<ReaderFont>,
    fontManager: ReaderFontManager,
    viewportWidthDp: Float,
    fontImportError: String?,
    colors: ReaderPanelColors,
    windowBrightness: Float,
    onWindowBrightnessChange: (Float) -> Unit,
    onDismiss: () -> Unit,
    onSelectMarginStop: (Float?) -> Unit,
    onSelectLineHeightStop: (Float) -> Unit,
    onSelectSpacing: (ReadingSpacing) -> Unit,
    onFinishTypographyChange: () -> Unit,
    onSelectFont: (String) -> Unit,
    onImportFonts: (List<Uri>) -> Unit,
    onDeleteFont: (String) -> Unit,
    onDismissFontError: () -> Unit,
    onStepFontSize: (Float) -> Unit,
    onSelectTheme: (ReaderColorPreset) -> Unit,
    onOpenMoreSettings: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    var fontToDelete by remember { mutableStateOf<ReaderFont?>(null) }

    val fontPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportFonts(uris)
        }
    }

    val defaultMarginDp = viewportWidthDp * 0.056f
    val marginStopIndex = remember(settings.horizontalMarginDp, defaultMarginDp) {
        val current = settings.horizontalMarginDp
        if (current == null) {
            2
        } else {
            MARGIN_STOPS_DP.indices.minByOrNull { idx ->
                val stopValue = MARGIN_STOPS_DP[idx] ?: defaultMarginDp
                abs(stopValue - current)
            } ?: 2
        }
    }
    val lineHeightStopIndex = remember(settings.lineHeightMultiplier) {
        LINE_HEIGHT_STOPS.indices.minByOrNull { idx ->
            abs(LINE_HEIGHT_STOPS[idx] - settings.lineHeightMultiplier)
        } ?: 2
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        scrimColor = Color.Transparent,
    ) {
        ModalBottomSheetSystemBarsEffect(sheetBackground = colors.background)
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.reader_settings_title),
            onDismiss = onDismiss,
            modifier = Modifier.heightIn(max = screenHeight * (if (showAdvanced) 0.70f else 0.45f)),
            containerColor = colors.background,
            contentColor = colors.text,
            secondaryContentColor = colors.secondaryText,
            dividerColor = colors.divider,
            headerActions = {
                TextButton(onClick = { showAdvanced = !showAdvanced }) {
                    Text(stringResource(if (showAdvanced) R.string.reader_settings_collapse
                        else R.string.reader_settings_expand), color = colors.text)
                }
                TextButton(onClick = onOpenMoreSettings) {
                    Text(stringResource(R.string.reader_settings_more), color = colors.text)
                }
            },
        ) {
            val quickScroll = rememberScrollState()
            val advancedScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(if (showAdvanced) advancedScroll else quickScroll)
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!showAdvanced) {
                    ReaderBrightnessControl(windowBrightness, onWindowBrightnessChange, colors)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.reader_settings_font_size),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                            modifier = Modifier.width(52.dp),
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            StepButton(
                                label = stringResource(R.string.reader_settings_font_decrease),
                                enabled = settings.fontSizeSp > 14f,
                                colors = colors,
                                onClick = { onStepFontSize(-0.5f) },
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f", settings.fontSizeSp),
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.text,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.width(48.dp),
                            )
                            StepButton(
                                label = stringResource(R.string.reader_settings_font_increase),
                                enabled = settings.fontSizeSp < 32f,
                                colors = colors,
                                onClick = { onStepFontSize(0.5f) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.reader_settings_theme),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.secondaryText,
                            modifier = Modifier.width(52.dp),
                        )
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val presets = listOf(
                                ReaderColorPreset.MINIMAL_WHITE,
                                ReaderColorPreset.PARCHMENT,
                                ReaderColorPreset.EYE_CARE_GREEN,
                                ReaderColorPreset.CHARCOAL_DARK,
                                ReaderColorPreset.AMOLED_BLACK,
                            )
                            for (preset in presets) {
                                val selected = preset == settings.colorPreset
                                val name = stringResource(when (preset) {
                                    ReaderColorPreset.MINIMAL_WHITE -> R.string.reader_paper_white
                                    ReaderColorPreset.PARCHMENT -> R.string.reader_paper_warm
                                    ReaderColorPreset.EYE_CARE_GREEN -> R.string.reader_paper_green
                                    ReaderColorPreset.CHARCOAL_DARK -> R.string.reader_paper_dark
                                    ReaderColorPreset.AMOLED_BLACK -> R.string.reader_paper_black
                                })
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(Color(preset.backgroundArgb))
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) colors.accent else colors.divider,
                                            shape = CircleShape,
                                        )
                                        .semantics { contentDescription = name }
                                        .selectable(selected, role = Role.RadioButton) { onSelectTheme(preset) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    ReadingSpacingRow(settings, colors, onSelectSpacing)
                } else {
                    CapsuleStepSlider(
                        title = stringResource(R.string.reader_settings_line_height),
                        leftLabel = stringResource(R.string.reader_settings_line_height_small),
                        rightLabel = stringResource(R.string.reader_settings_line_height_large),
                        stepCount = LINE_HEIGHT_STOPS.size,
                        selectedIndex = lineHeightStopIndex,
                        colors = colors,
                        onSelectIndex = { idx -> onSelectLineHeightStop(LINE_HEIGHT_STOPS[idx]) },
                        onSelectionFinished = onFinishTypographyChange,
                    )

                    CapsuleStepSlider(
                        title = stringResource(R.string.reader_settings_margin),
                        leftLabel = stringResource(R.string.reader_settings_margin_narrow),
                        rightLabel = stringResource(R.string.reader_settings_margin_wide),
                        stepCount = MARGIN_STOPS_DP.size,
                        selectedIndex = marginStopIndex,
                        colors = colors,
                        onSelectIndex = { idx -> onSelectMarginStop(MARGIN_STOPS_DP[idx]) },
                        onSelectionFinished = onFinishTypographyChange,
                    )

                    // 2. 字体两列圆角卡片网格（末尾为「＋ 导入字体」）
                    if (fontImportError != null) {
                        Surface(
                            color = colors.surfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = fontImportError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.accent,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = onDismissFontError,
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.reader_fonts_delete_cancel),
                                        color = colors.secondaryText,
                                    )
                                }
                            }
                        }
                    }

                    val gridCells = remember(fonts) {
                        fonts.map { FontGridCell.FontItem(it) } + FontGridCell.ImportAction
                    }
                    val rows = remember(gridCells) { gridCells.chunked(2) }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        for (rowCells in rows) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                for (cell in rowCells) {
                                    when (cell) {
                                        is FontGridCell.FontItem -> {
                                            val font = cell.font
                                            val selected = font.id == settings.fontId
                                            val fontFamily = remember(font.id, font.filePath) {
                                                FontFamily(fontManager.getTypeface(font.id, 400))
                                            }
                                            val shape = RoundedCornerShape(10.dp)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(shape)
                                                    .background(
                                                        if (selected) {
                                                            colors.accent.copy(alpha = 0.14f)
                                                        } else {
                                                            colors.surfaceElevated
                                                        },
                                                    )
                                                    .border(
                                                        width = if (selected) 1.dp else 0.5.dp,
                                                        color = if (selected) colors.accent else colors.divider,
                                                        shape = shape,
                                                    )
                                                    .combinedClickable(
                                                        onClick = { onSelectFont(font.id) },
                                                        onLongClick = {
                                                            if (!font.isBuiltIn) {
                                                                fontToDelete = font
                                                            }
                                                        },
                                                    )
                                                    .padding(horizontal = 16.dp),
                                                contentAlignment = Alignment.CenterStart,
                                            ) {
                                                Text(
                                                    text = if (selected) "✓ ${font.displayName}" else font.displayName,
                                                    fontFamily = fontFamily,
                                                    fontSize = 14.sp,
                                                    color = if (selected) colors.accent else colors.text,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }

                                        FontGridCell.ImportAction -> {
                                            val shape = RoundedCornerShape(10.dp)
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(shape)
                                                    .background(colors.surfaceElevated)
                                                    .border(0.5.dp, colors.divider, shape)
                                                    .clickable {
                                                        fontPickerLauncher.launch(FONT_IMPORT_MIME_TYPES)
                                                    }
                                                    .padding(horizontal = 10.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.reader_fonts_import),
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = colors.secondaryText,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                                if (rowCells.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fontToDelete?.let { target ->
        YueJingDialog(
            onDismissRequest = { fontToDelete = null },
            containerColor = colors.background,
            title = {
                Text(
                    text = stringResource(R.string.reader_fonts_delete_title),
                    color = colors.text,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.reader_fonts_delete_message, target.displayName),
                    color = colors.secondaryText,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteFont(target.id)
                        fontToDelete = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.reader_fonts_delete_confirm),
                        color = colors.accent,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { fontToDelete = null }) {
                    Text(
                        text = stringResource(R.string.reader_fonts_delete_cancel),
                        color = colors.secondaryText,
                    )
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderPageTurnBottomSheet(
    mode: PageTurnMode,
    colors: ReaderPanelColors,
    onDismiss: () -> Unit,
    onSelectPageTurnMode: (PageTurnMode) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        scrimColor = Color.Transparent,
    ) {
        ModalBottomSheetSystemBarsEffect(colors.background)
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.reader_settings_page_turn), onDismiss = onDismiss,
            containerColor = colors.background, contentColor = colors.text,
            secondaryContentColor = colors.secondaryText, dividerColor = colors.divider,
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PageTurnOptionChip(
                            label = stringResource(R.string.reader_settings_page_turn_cover),
                            selected = mode == PageTurnMode.COVER,
                            colors = colors,
                            onClick = { onSelectPageTurnMode(PageTurnMode.COVER) },
                            modifier = Modifier.weight(1f),
                        )
                        PageTurnOptionChip(
                            label = stringResource(R.string.reader_settings_page_turn_scroll),
                            selected = mode == PageTurnMode.SCROLL,
                            colors = colors,
                            onClick = { onSelectPageTurnMode(PageTurnMode.SCROLL) },
                            modifier = Modifier.weight(1f),
                        )
                        PageTurnOptionChip(
                            label = stringResource(R.string.reader_settings_page_turn_curl),
                            selected = mode == PageTurnMode.CURL,
                            colors = colors,
                            onClick = { onSelectPageTurnMode(PageTurnMode.CURL) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

            }
        }
    }
}

@Composable
private fun ReadingSpacingRow(
    settings: ReaderSettings,
    colors: ReaderPanelColors,
    onSelect: (ReadingSpacing) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.reader_spacing),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.secondaryText,
            modifier = Modifier.width(52.dp),
        )
        Row(
            modifier = Modifier.weight(1f).selectableGroup()
                .clip(RoundedCornerShape(24.dp)).background(colors.surfaceElevated),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ReadingSpacing.entries.forEach { preset ->
                val selected = preset.matches(settings)
                val label = stringResource(when (preset) {
                    ReadingSpacing.COMPACT -> R.string.reader_spacing_compact
                    ReadingSpacing.STANDARD -> R.string.reader_spacing_standard
                    ReadingSpacing.RELAXED -> R.string.reader_spacing_relaxed
                })
                val description = stringResource(R.string.reader_spacing_details, preset.line, preset.paragraph)
                Box(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(selected, role = Role.RadioButton) { onSelect(preset) }
                        .semantics { stateDescription = description }
                        .padding(4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = colors.text,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                            .background(if (selected) colors.background else Color.Transparent)
                            .then(if (selected) Modifier.border(1.dp, colors.accent, RoundedCornerShape(20.dp)) else Modifier)
                            .padding(vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ReaderBrightnessControl(
    brightness: Float,
    onChange: (Float) -> Unit,
    colors: ReaderPanelColors,
) {
    val context = LocalContext.current
    val systemBrightness = remember(context) {
        runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        }.getOrDefault(0.55f).coerceIn(0.05f, 1f)
    }
    var manualBrightness by rememberSaveable { mutableFloatStateOf(
        if (brightness >= 0f) brightness else systemBrightness,
    ) }
    val followingSystem = brightness < 0f
    val label = stringResource(R.string.reader_brightness)
    val valueText = if (followingSystem) stringResource(R.string.reader_brightness_auto)
        else "${(brightness * 100).roundToInt()}%"
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$label  $valueText",
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.text,
            )
            SettingSwitchRow(
                label = stringResource(R.string.reader_brightness_system),
                checked = followingSystem,
                colors = colors,
                modifier = Modifier,
                onCheckedChange = { checked -> onChange(if (checked) -1f else manualBrightness) },
            )
        }
        SettingSlider(
            label = label,
            valueText = valueText,
            value = if (followingSystem) manualBrightness else brightness,
            valueRange = 0.05f..1f, steps = 0, colors = colors,
            onValueChange = { value -> manualBrightness = value; onChange(value) },
            onValueChangeFinished = { onChange(manualBrightness) },
        )
    }
}

private sealed interface FontGridCell {
    data class FontItem(val font: ReaderFont) : FontGridCell
    data object ImportAction : FontGridCell
}

/**
 * 5 档圆角胶囊轨道 + 圆形滑块（两端标「窄／宽」或「小／大」）。
 */
@Composable
private fun CapsuleStepSlider(
    title: String,
    leftLabel: String,
    rightLabel: String,
    stepCount: Int,
    selectedIndex: Int,
    colors: ReaderPanelColors,
    onSelectIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    onSelectionFinished: () -> Unit = {},
) {
    val currentOnSelect by rememberUpdatedState(onSelectIndex)
    val currentOnFinish by rememberUpdatedState(onSelectionFinished)
    val density = LocalDensity.current
    val maxStep = (stepCount - 1).coerceAtLeast(1)
    val clampedIndex = selectedIndex.coerceIn(0, maxStep)

    val stepStateDescription = stringResource(
        R.string.reader_slider_step_desc,
        clampedIndex + 1,
        stepCount,
    )
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = title
            stateDescription = stepStateDescription
            progressBarRangeInfo = ProgressBarRangeInfo(
                current = clampedIndex.toFloat(),
                range = 0f..maxStep.toFloat(),
                steps = (maxStep - 1).coerceAtLeast(0),
            )
            setProgress { target ->
                val newIndex = target.roundToInt().coerceIn(0, maxStep)
                if (newIndex != clampedIndex) {
                    currentOnSelect(newIndex)
                    currentOnFinish()
                    true
                } else {
                    false
                }
            }
        },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = colors.secondaryText,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = YueJingSpacing.MinTouchTarget),
            contentAlignment = Alignment.Center,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(colors.surfaceElevated)
                    .border(0.5.dp, colors.divider, RoundedCornerShape(17.dp)),
                contentAlignment = Alignment.CenterStart,
            ) {
            val trackWidthPx = with(density) { maxWidth.toPx() }
            val thumbSizeDp = 26.dp
            val thumbSizePx = with(density) { thumbSizeDp.toPx() }
            val horizontalPadPx = with(density) { 4.dp.toPx() }
            val usableWidthPx = (trackWidthPx - thumbSizePx - horizontalPadPx * 2f).coerceAtLeast(1f)

            fun indexForX(x: Float): Int {
                val ratio = ((x - horizontalPadPx - thumbSizePx / 2f) / usableWidthPx).coerceIn(0f, 1f)
                return (ratio * maxStep).roundToInt().coerceIn(0, maxStep)
            }

            // 交互层：支持点击与水平拖动
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(stepCount, trackWidthPx) {
                        detectTapGestures { offset ->
                            currentOnSelect(indexForX(offset.x))
                            currentOnFinish()
                        }
                    }
                    .pointerInput(stepCount, trackWidthPx) {
                        var lastDispatched = -1
                        detectHorizontalDragGestures(
                            onDragEnd = { currentOnFinish() },
                            onDragCancel = { currentOnFinish() },
                            onDragStart = { offset ->
                                val idx = indexForX(offset.x)
                                lastDispatched = idx
                                currentOnSelect(idx)
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                val idx = indexForX(change.position.x)
                                if (idx != lastDispatched) {
                                    lastDispatched = idx
                                    currentOnSelect(idx)
                                }
                            },
                        )
                    },
            ) {
                // 两端文案与中间档位圆点
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = leftLabel,
                        fontSize = 11.sp,
                        color = colors.secondaryText,
                    )
                    Text(
                        text = rightLabel,
                        fontSize = 11.sp,
                        color = colors.secondaryText,
                    )
                }

                // 圆形滑块
                val thumbOffsetX = horizontalPadPx + usableWidthPx * (clampedIndex.toFloat() / maxStep)
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .offset { IntOffset(thumbOffsetX.roundToInt(), 0) }
                        .size(thumbSizeDp)
                        .shadow(2.dp, CircleShape)
                        .clip(CircleShape)
                        // Solid light thumb like the reference app: ~#D0D0D0 on dark themes, near white on light ones.
                        .background(lerp(colors.background, Color.White, 0.8f)),
                )
            }
            }
        }
    }
}

@Composable
private fun StepButton(
    label: String,
    enabled: Boolean,
    colors: ReaderPanelColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(19.dp))
            .background(colors.surfaceElevated)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = if (enabled) colors.text else colors.secondaryText.copy(alpha = 0.4f),
        )
    }
}

@Composable
private fun PageTurnOptionChip(
    label: String,
    selected: Boolean,
    colors: ReaderPanelColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (selected) colors.accent.copy(alpha = 0.14f) else colors.surfaceElevated)
            .border(
                width = if (selected) 1.5.dp else 0.5.dp,
                color = if (selected) colors.accent else colors.divider,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) colors.accent else colors.text,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderMoreSettingsBottomSheet(
    settings: ReaderSettings,
    isCurrentFontVariable: Boolean,
    viewportWidthDp: Float,
    colors: ReaderPanelColors,
    onBack: () -> Unit,
    onUpdateThrottled: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onUpdateImmediate: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onOpenTapZones: () -> Unit,
    onResetTypography: () -> Unit,
) {
    val defaultMarginDp = (viewportWidthDp * 0.056f).coerceIn(12f, 36f)
    val effectiveMarginDp = settings.horizontalMarginDp ?: defaultMarginDp

    var lineHeightSlider by remember(settings.lineHeightMultiplier) {
        mutableFloatStateOf(settings.lineHeightMultiplier)
    }
    var paragraphSlider by remember(settings.paragraphSpacingEm) {
        mutableFloatStateOf(settings.paragraphSpacingEm)
    }
    var letterSlider by remember(settings.letterSpacingEm) {
        mutableFloatStateOf(settings.letterSpacingEm)
    }
    var marginSlider by remember(settings.horizontalMarginDp, defaultMarginDp) {
        mutableFloatStateOf(effectiveMarginDp)
    }
    var weightSlider by remember(settings.fontWeight) {
        mutableFloatStateOf(settings.fontWeight.toFloat())
    }

    ModalBottomSheet(
        onDismissRequest = onBack,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.background,
        scrimColor = Color.Transparent,
    ) {
        ModalBottomSheetSystemBarsEffect(colors.background)
        YueJingBottomSheetScaffold(
            title = stringResource(R.string.reader_more_title), onDismiss = onBack,
            modifier = Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * 0.60f),
            containerColor = colors.background, contentColor = colors.text,
            secondaryContentColor = colors.secondaryText, dividerColor = colors.divider,
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 行距 1.15–2.00x，步进 0.05
            SettingSliderRow(
                label = stringResource(R.string.reader_more_line_height),
                valueText = String.format(Locale.US, "%.2fx", lineHeightSlider),
                value = lineHeightSlider,
                valueRange = 1.15f..2.00f,
                steps = 16,
                colors = colors,
                onValueChange = { raw ->
                    val snapped = ((raw / 0.05f).roundToInt() * 0.05f).coerceIn(1.15f, 2.00f)
                    lineHeightSlider = snapped
                    onUpdateThrottled { it.copy(lineHeightMultiplier = snapped) }
                },
                onValueChangeFinished = {
                    val snapped = ((lineHeightSlider / 0.05f).roundToInt() * 0.05f).coerceIn(1.15f, 2.00f)
                    onUpdateImmediate { it.copy(lineHeightMultiplier = snapped) }
                },
            )

            // 段距 0.0–1.5em，步进 0.1
            SettingSliderRow(
                label = stringResource(R.string.reader_more_paragraph_spacing),
                valueText = String.format(Locale.US, "%.1fem", paragraphSlider),
                value = paragraphSlider,
                valueRange = 0.0f..1.5f,
                steps = 14,
                colors = colors,
                onValueChange = { raw ->
                    val snapped = ((raw / 0.1f).roundToInt() * 0.1f).coerceIn(0f, 1.5f)
                    paragraphSlider = snapped
                    onUpdateThrottled { it.copy(paragraphSpacingEm = snapped) }
                },
                onValueChangeFinished = {
                    val snapped = ((paragraphSlider / 0.1f).roundToInt() * 0.1f).coerceIn(0f, 1.5f)
                    onUpdateImmediate { it.copy(paragraphSpacingEm = snapped) }
                },
            )

            // 字距 -0.05–0.20em，步进 0.01
            SettingSliderRow(
                label = stringResource(R.string.reader_more_letter_spacing),
                valueText = String.format(Locale.US, "%.2fem", letterSlider),
                value = letterSlider,
                valueRange = -0.05f..0.20f,
                steps = 24,
                colors = colors,
                onValueChange = { raw ->
                    val snapped = ((raw / 0.01f).roundToInt() * 0.01f).coerceIn(-0.05f, 0.20f)
                    letterSlider = snapped
                    onUpdateThrottled { it.copy(letterSpacingEm = snapped) }
                },
                onValueChangeFinished = {
                    val snapped = ((letterSlider / 0.01f).roundToInt() * 0.01f).coerceIn(-0.05f, 0.20f)
                    onUpdateImmediate { it.copy(letterSpacingEm = snapped) }
                },
            )

            // 左右边距 12–36dp，步进 2dp（默认 null 显示换算 dp，拖动后才写入具体值）
            SettingSliderRow(
                label = stringResource(R.string.reader_more_horizontal_margin),
                valueText = "${marginSlider.roundToInt()}dp",
                value = marginSlider,
                valueRange = 12f..36f,
                steps = 11,
                colors = colors,
                onValueChange = { raw ->
                    val snapped = (((raw - 12f) / 2f).roundToInt() * 2f + 12f).coerceIn(12f, 36f)
                    marginSlider = snapped
                    onUpdateThrottled { it.copy(horizontalMarginDp = snapped) }
                },
                onValueChangeFinished = {
                    val snapped = (((marginSlider - 12f) / 2f).roundToInt() * 2f + 12f).coerceIn(12f, 36f)
                    onUpdateImmediate { it.copy(horizontalMarginDp = snapped) }
                },
            )

            // 字重 350–500，步进 10（仅可变字体显示）
            if (isCurrentFontVariable) {
                SettingSliderRow(
                    label = stringResource(R.string.reader_more_font_weight),
                    valueText = weightSlider.roundToInt().toString(),
                    value = weightSlider,
                    valueRange = 350f..500f,
                    steps = 14,
                    colors = colors,
                    onValueChange = { raw ->
                        val snapped = (((raw - 350f) / 10f).roundToInt() * 10 + 350).coerceIn(350, 500)
                        weightSlider = snapped.toFloat()
                        onUpdateThrottled { it.copy(fontWeight = snapped) }
                    },
                    onValueChangeFinished = {
                        val snapped = (((weightSlider - 350f) / 10f).roundToInt() * 10 + 350).coerceIn(350, 500)
                        onUpdateImmediate { it.copy(fontWeight = snapped) }
                    },
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            // 开关项
            SettingSwitchRow(
                label = stringResource(R.string.reader_more_first_line_indent),
                checked = settings.firstLineIndent,
                colors = colors,
                onCheckedChange = { checked -> onUpdateImmediate { it.copy(firstLineIndent = checked) } },
            )
            SettingSwitchRow(
                label = stringResource(R.string.reader_more_justify),
                checked = settings.justify,
                colors = colors,
                onCheckedChange = { checked -> onUpdateImmediate { it.copy(justify = checked) } },
            )
            SettingSwitchRow(
                label = stringResource(R.string.reader_more_punctuation_compression),
                checked = settings.punctuationCompression,
                colors = colors,
                onCheckedChange = { checked -> onUpdateImmediate { it.copy(punctuationCompression = checked) } },
            )
            SettingSwitchRow(
                label = stringResource(R.string.reader_more_volume_key_turn),
                checked = settings.volumeKeyTurn,
                colors = colors,
                onCheckedChange = { checked -> onUpdateImmediate { it.copy(volumeKeyTurn = checked) } },
            )
            if (settings.volumeKeyTurn) {
                SettingSwitchRow(
                    label = stringResource(R.string.reader_more_volume_key_reversed),
                    checked = settings.volumeKeyReversed,
                    colors = colors,
                    onCheckedChange = { checked -> onUpdateImmediate { it.copy(volumeKeyReversed = checked) } },
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = colors.divider)

            // 点击区域入口
            val tapModeLabel = when (settings.tapZoneMode) {
                TapZoneMode.STANDARD -> stringResource(R.string.reader_tap_mode_standard)
                TapZoneMode.FULL_SCREEN_NEXT -> stringResource(R.string.reader_tap_mode_full_next)
                TapZoneMode.LEFT_HAND -> stringResource(R.string.reader_tap_mode_left_hand)
                TapZoneMode.CUSTOM -> stringResource(R.string.reader_tap_mode_custom)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenTapZones)
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.reader_more_tap_zones),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.text,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tapModeLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colors.secondaryText,
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // 恢复默认排版
            OutlinedButton(
                onClick = onResetTypography,
                border = BorderStroke(1.dp, colors.divider),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.reader_more_reset_typography),
                    color = colors.accent,
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
        }
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    colors: ReaderPanelColors,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.text,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.secondaryText,
            )
        }
        SettingSlider(label, valueText, value, valueRange, steps, colors, onValueChange, onValueChangeFinished)
    }
}

@Composable
private fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    colors: ReaderPanelColors,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Slider(
        modifier = Modifier.semantics {
            contentDescription = label
            stateDescription = valueText
        },
        value = value.coerceIn(valueRange.start, valueRange.endInclusive),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        steps = steps,
        colors = SliderDefaults.colors(
            thumbColor = colors.accent,
            activeTrackColor = colors.accent,
            inactiveTrackColor = colors.divider,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

@Composable
private fun SettingSwitchRow(
    label: String,
    checked: Boolean,
    colors: ReaderPanelColors,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
) {
    Row(
        modifier = modifier
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(end = 8.dp),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.text,
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.secondaryText,
                uncheckedTrackColor = colors.surfaceElevated,
                uncheckedBorderColor = colors.divider,
            ),
        )
    }
}

@Composable
internal fun TapZonesOverlay(
    settings: ReaderSettings,
    colors: ReaderPanelColors,
    onBack: () -> Unit,
    onSelectMode: (TapZoneMode) -> Unit,
    onSaveCustomGrid: (List<TapAction>) -> Unit,
) {
    var draftGrid by remember(settings.customTapGrid) {
        mutableStateOf(
            if (settings.customTapGrid.size == 9) settings.customTapGrid
            else List(9) { idx ->
                when (idx % 3) {
                    0 -> TapAction.PREV
                    1 -> TapAction.MENU
                    else -> TapAction.NEXT
                }
            },
        )
    }
    var selectedMode by remember(settings.tapZoneMode) { mutableStateOf(settings.tapZoneMode) }
    val hasMenuCell = TapAction.MENU in draftGrid

    FullScreenPanelScaffold(
        title = stringResource(R.string.reader_tap_zones_title),
        colors = colors,
        onBack = onBack,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val modes = listOf(
                Triple(
                    TapZoneMode.STANDARD,
                    R.string.reader_tap_mode_standard,
                    R.string.reader_tap_mode_standard_desc,
                ),
                Triple(
                    TapZoneMode.FULL_SCREEN_NEXT,
                    R.string.reader_tap_mode_full_next,
                    R.string.reader_tap_mode_full_next_desc,
                ),
                Triple(
                    TapZoneMode.LEFT_HAND,
                    R.string.reader_tap_mode_left_hand,
                    R.string.reader_tap_mode_left_hand_desc,
                ),
                Triple(
                    TapZoneMode.CUSTOM,
                    R.string.reader_tap_mode_custom,
                    R.string.reader_tap_mode_custom_desc,
                ),
            )

            for ((mode, titleRes, descRes) in modes) {
                val isSelected = selectedMode == mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) colors.surfaceElevated else Color.Transparent)
                        .clickable {
                            selectedMode = mode
                            if (mode != TapZoneMode.CUSTOM) {
                                onSelectMode(mode)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = {
                            selectedMode = mode
                            if (mode != TapZoneMode.CUSTOM) {
                                onSelectMode(mode)
                            }
                        },
                        colors = RadioButtonDefaults.colors(
                            selectedColor = colors.accent,
                            unselectedColor = colors.secondaryText,
                        ),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(titleRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.text,
                        )
                        Text(
                            text = stringResource(descRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                    }
                }
            }

            if (selectedMode == TapZoneMode.CUSTOM) {
                Spacer(modifier = Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (row in 0 until 3) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            for (col in 0 until 3) {
                                val cellIndex = row * 3 + col
                                val action = draftGrid[cellIndex]
                                val cellLabel = when (action) {
                                    TapAction.PREV -> stringResource(R.string.reader_tap_action_prev)
                                    TapAction.MENU -> stringResource(R.string.reader_tap_action_menu)
                                    TapAction.NEXT -> stringResource(R.string.reader_tap_action_next)
                                }
                                val isMenu = action == TapAction.MENU
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isMenu) colors.accent.copy(alpha = 0.18f)
                                            else colors.surfaceElevated,
                                        )
                                        .border(
                                            width = 1.dp,
                                            color = if (isMenu) colors.accent else colors.divider,
                                            shape = RoundedCornerShape(10.dp),
                                        )
                                        .clickable {
                                            val nextAction = when (action) {
                                                TapAction.PREV -> TapAction.MENU
                                                TapAction.MENU -> TapAction.NEXT
                                                TapAction.NEXT -> TapAction.PREV
                                            }
                                            draftGrid = draftGrid.toMutableList().apply {
                                                this[cellIndex] = nextAction
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = cellLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (isMenu) colors.accent else colors.text,
                                        fontWeight = if (isMenu) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }

                if (!hasMenuCell) {
                    Text(
                        text = stringResource(R.string.reader_tap_custom_need_menu),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.accent,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Button(
                    enabled = hasMenuCell,
                    onClick = { onSaveCustomGrid(draftGrid) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = YueJingSpacing.MinTouchTarget),
                ) {
                    Text(text = stringResource(R.string.reader_tap_custom_save))
                }
            }
        }
    }
}

@Composable
private fun FullScreenPanelScaffold(
    title: String,
    colors: ReaderPanelColors,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        color = colors.background,
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = YueJingSpacing.SubPageMaxWidth)
                    .fillMaxSize(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.reader_back),
                            tint = colors.text,
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(thickness = 0.5.dp, color = colors.divider)
                Box(modifier = Modifier.weight(1f)) {
                    content()
                }
            }
        }
    }
}
