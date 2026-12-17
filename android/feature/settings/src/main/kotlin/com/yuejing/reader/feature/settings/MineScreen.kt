package com.yuejing.reader.feature.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.ReadingOverview
import com.yuejing.reader.core.designsystem.theme.AppAppearance
import com.yuejing.reader.core.designsystem.theme.ReportStatusBarAppearance
import com.yuejing.reader.core.designsystem.theme.SystemBarRouteKeys
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.ThemePreferences

@Composable
fun MineScreen(
    appearance: AppAppearance,
    onAppearance: (AppAppearance) -> Unit,
    onReadBook: (String) -> Unit,
    onOpenNote: (bookId: String, chapterIndex: Int, charOffset: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: MineViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val light = YueJingThemeTokens.extendedColors.pageBackground.luminance() > 0.5f
    var homeScrolledPastHeader by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshTodayIfNeeded()
    }

    val darkStatusIcons = when {
        uiState.currentPage != MinePage.Home -> light
        homeScrolledPastHeader -> light
        else -> false
    }
    ReportStatusBarAppearance(
        routeKey = SystemBarRouteKeys.MINE,
        darkIcons = darkStatusIcons,
    )

    LaunchedEffect(uiState.transientMessage) {
        val msg = uiState.transientMessage
        if (msg != null) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearTransientMessage()
        }
    }

    BackHandler(enabled = uiState.currentPage != MinePage.Home) {
        viewModel.navigateBack()
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (uiState.currentPage) {
            MinePage.Home -> MineHomeContent(
                insights = viewModel.insights,
                appearance = appearance,
                onAppearance = onAppearance,
                themePreferences = uiState.themePreferences,
                todayEpochDay = uiState.todayEpochDay,
                overview = uiState.overview,
                onNavigate = viewModel::navigateTo,
                onScrolledPastHeaderChanged = { homeScrolledPastHeader = it },
            )

            MinePage.Recent -> {
                val books by viewModel.recentBooks.collectAsStateWithLifecycle(initialValue = null)
                RecentReadingPage(books, onReadBook, onBack = { viewModel.navigateBack() })
            }

            MinePage.StatsDetail -> StatsDetailPage(
                todayEpochDay = uiState.todayEpochDay,
                last30Days = uiState.last30Days,
                topBooks = uiState.topBooks,
                onBack = { viewModel.navigateBack() },
            )

            MinePage.NotesList -> NotesSummaryPage(
                books = uiState.booksWithNotes,
                onBack = { viewModel.navigateBack() },
                onOpenBookNotes = { bookId -> viewModel.navigateTo(MinePage.BookNotesDetail(bookId)) },
                onExportAllMarkdown = viewModel::exportAllMarkdownToUri,
            )

            is MinePage.BookNotesDetail -> BookNotesDetailPage(
                bookNotes = uiState.currentBookNotes,
                onBack = { viewModel.navigateBack() },
                onOpenNote = onOpenNote,
                onExportBookMarkdown = viewModel::exportBookMarkdownToUri,
                onLoadBookMarkdownForShare = viewModel::loadBookMarkdown,
            )

            MinePage.Backup -> BackupRestorePage(
                state = uiState.backupState,
                onBack = { viewModel.navigateBack() },
                onToggleIncludeBooks = viewModel::setIncludeBookFiles,
                onToggleIncludeFonts = viewModel::setIncludeFonts,
                onExportBackup = viewModel::exportBackup,
                onSelectRestoreFile = viewModel::inspectBackupForRestore,
                onDismissRestoreDialog = viewModel::dismissRestoreDialog,
                onConfirmRestore = viewModel::confirmRestore,
            )

            MinePage.About -> AboutPage(
                onBack = { viewModel.navigateBack() },
            )

            MinePage.ThemeConfig -> ThemeConfigPage(
                preferences = uiState.themePreferences,
                onBack = { viewModel.navigateBack() },
                onSelectLightTheme = viewModel::selectLightTheme,
                onSelectDarkTheme = viewModel::selectDarkTheme,
                onImportJson = viewModel::importThemeJson,
                onReadFileUri = viewModel::readTextFromUri,
                onDeleteTheme = viewModel::deleteTheme,
                onExportThemeJson = viewModel::exportThemeJson,
            )
        }
    }
}

@Composable
private fun MineHomeContent(
    insights: com.yuejing.reader.core.data.DiscoveryInsights,
    appearance: AppAppearance,
    onAppearance: (AppAppearance) -> Unit,
    themePreferences: ThemePreferences,
    todayEpochDay: Long,
    overview: ReadingOverview,
    onNavigate: (MinePage) -> Unit,
    onScrolledPastHeaderChanged: (Boolean) -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val isDarkActive = when (appearance) {
        AppAppearance.SYSTEM -> isSystemInDarkTheme()
        AppAppearance.LIGHT -> false
        AppAppearance.DARK -> true
    }
    val activeThemeSummary = themePreferences.activeTheme(isDark = isDarkActive)?.themeName
        ?: stringResource(R.string.mine_theme_default_name)
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val isScrolledPastHeader by remember(statusBarTopPx) {
        derivedStateOf {
            headerHeightPx > 0 && scrollState.value >= (headerHeightPx - statusBarTopPx).coerceAtLeast(1)
        }
    }
    LaunchedEffect(isScrolledPastHeader) {
        onScrolledPastHeaderChanged(isScrolledPastHeader)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.pageBackground),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { headerHeightPx = it.height },
            ) {
                MineCloudSeaHeader(
                    overview = overview,
                    onClick = { onNavigate(MinePage.StatsDetail) },
                )
            }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = YueJingSpacing.ScreenHorizontal,
                    vertical = YueJingSpacing.SectionGap,
                ),
            verticalArrangement = Arrangement.spacedBy(YueJingSpacing.SectionGap),
        ) {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    R.string.mine_shortcut_recent to MinePage.Recent,
                    R.string.mine_entry_notes to MinePage.NotesList,
                    R.string.mine_entry_backup to MinePage.Backup,
                ).forEach { (label, destination) ->
                    Surface(
                        color = tokens.cardSurface,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 58.dp).clickable { onNavigate(destination) },
                    ) {
                        Box(Modifier.padding(horizontal = 6.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }

            // 近 7 天阅读趋势
            Surface(
                color = tokens.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = YueJingSpacing.MinTouchTarget)
                            .clickable { onNavigate(MinePage.StatsDetail) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.mine_last_7_days),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.mine_entry_stats),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    SevenDayBarChart(
                        days = overview.last7Days,
                        todayEpochDay = todayEpochDay,
                    )
                }
            }

            // 界面外观
            Surface(
                color = tokens.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.mine_appearance),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(tokens.cardSurfaceElevated)
                            .padding(3.dp)
                            .selectableGroup(),
                    ) {
                        AppAppearance.entries.forEach { mode ->
                            val selected = appearance == mode
                            val label = when (mode) {
                                AppAppearance.SYSTEM -> R.string.mine_system
                                AppAppearance.DARK -> R.string.mine_dark
                                AppAppearance.LIGHT -> R.string.mine_light
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = YueJingSpacing.MinTouchTarget)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .selectable(selected = selected, role = Role.RadioButton) {
                                        onAppearance(mode)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = stringResource(label),
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = tokens.divider,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onNavigate(MinePage.ThemeConfig) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = stringResource(R.string.mine_theme_entry),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = activeThemeSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // 入口列表
            Surface(
                color = tokens.cardSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    DiscoveryServiceEntry(insights)
                    MineEntryRow(
                        title = stringResource(R.string.mine_entry_about),
                        onClick = { onNavigate(MinePage.About) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
        }

        if (isScrolledPastHeader) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(tokens.pageBackground),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MineCloudSeaHeader(
    overview: ReadingOverview,
    onClick: () -> Unit,
) {
    val tokens = YueJingThemeTokens.extendedColors

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(tokens.mineHeaderBackdrop)
            .clickable(onClick = onClick),
    ) {
        Image(
            painter = painterResource(R.drawable.profile_library),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.CenterEnd,
            modifier = Modifier.matchParentSize(),
        )

        // Left-to-right scrim: keeps left text legible while leaving the pavilion on the right bright
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to Color(0xCC090D1E),
                        0.48f to Color(0x99090D1E),
                        0.72f to Color(0x2E090D1E),
                        1.0f to Color.Transparent,
                    ),
                ),
        )

        // Subtle top/bottom scrim for status bar icons and soft edge transition
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color(0x52090D1E),
                        0.32f to Color.Transparent,
                        0.72f to Color.Transparent,
                        1.0f to Color(0x70090D1E),
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 196.dp)
                .padding(
                    start = YueJingSpacing.ScreenHorizontal,
                    end = YueJingSpacing.ScreenHorizontal,
                    top = 12.dp,
                    bottom = 22.dp,
                ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(0.64f),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.profile_jingling),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .border(
                                width = 1.dp,
                                color = tokens.goldAccent.copy(alpha = 0.55f),
                                shape = CircleShape,
                            ),
                    )
                    Text(
                        text = stringResource(R.string.mine_title),
                        color = tokens.mineHeaderText,
                        fontSize = 21.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                Text(
                    text = stringResource(R.string.mine_today_reading),
                    color = tokens.goldAccentSubtle,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Medium,
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = formatReadingDuration(overview.todaySeconds),
                    color = tokens.mineHeaderText,
                    fontSize = 30.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(10.dp))

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "${stringResource(R.string.mine_total_reading)} ${formatReadingDuration(overview.totalSeconds)}",
                        color = tokens.mineHeaderSubtext,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                    Text(
                        text = "${stringResource(R.string.mine_streak_days)} ${stringResource(R.string.mine_streak_days_value, overview.streakDays)}",
                        color = tokens.mineHeaderSubtext,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun MineEntryRow(
    title: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DiscoveryServiceEntry(api: com.yuejing.reader.core.data.DiscoveryInsights) {
    var open by remember { mutableStateOf(false) }
    MineEntryRow("全平台服务") { open = true }
    if (!open) return
    val revision by api.sessionRevision.collectAsState()
    var message by remember(revision) {
        mutableStateOf(when {
            api.rejected -> "访问码已失效，请在精选重新输入"
            !api.connected -> "未连接，可在精选输入访问码"
            else -> "已连接 · 正在查询额度"
        })
    }
    LaunchedEffect(revision) {
        if (api.connected) try {
            val left = api.load("usage", emptyMap()).remaining
            message = "已连接 · 今日剩余 $left 点"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            message = "已保存访问码，暂时无法查询额度"
        }
    }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("全平台服务") }, text = { Text(message) },
        confirmButton = { androidx.compose.material3.TextButton({ open = false }) { Text("关闭") } },
        dismissButton = {
            if (api.connected) androidx.compose.material3.TextButton({ api.disconnect() }) { Text("断开") }
        },
    )
}
