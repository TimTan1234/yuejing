package com.yuejing.reader.feature.settings

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.ReadingOverview
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens

@Composable
fun MineScreen(
    onOpenNote: (bookId: String, chapterIndex: Int, charOffset: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel: MineViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshTodayIfNeeded()
    }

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
                todayEpochDay = uiState.todayEpochDay,
                overview = uiState.overview,
                onNavigate = viewModel::navigateTo,
            )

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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MineHomeContent(
    todayEpochDay: Long,
    overview: ReadingOverview,
    onNavigate: (MinePage) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.mine_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
            ),
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // 顶部阅读概览卡片
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNavigate(MinePage.StatsDetail) },
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.mine_today_reading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = formatReadingDuration(overview.todaySeconds),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.mine_total_reading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = formatReadingDuration(overview.totalSeconds),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.mine_streak_days),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(R.string.mine_streak_days_value, overview.streakDays),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.mine_last_7_days),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SevenDayBarChart(
                            days = overview.last7Days,
                            todayEpochDay = todayEpochDay,
                        )
                    }
                }
            }

            // 入口列表
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    MineEntryRow(
                        title = stringResource(R.string.mine_entry_stats),
                        onClick = { onNavigate(MinePage.StatsDetail) },
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    MineEntryRow(
                        title = stringResource(R.string.mine_entry_notes),
                        onClick = { onNavigate(MinePage.NotesList) },
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    MineEntryRow(
                        title = stringResource(R.string.mine_entry_backup),
                        onClick = { onNavigate(MinePage.Backup) },
                    )
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = YueJingThemeTokens.extendedColors.divider,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    MineEntryRow(
                        title = stringResource(R.string.mine_entry_about),
                        onClick = { onNavigate(MinePage.About) },
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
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
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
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
