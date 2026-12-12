package com.yuejing.reader.feature.settings

import android.widget.Toast
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.theme.AppAppearance
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
    appearance: AppAppearance,
    onAppearance: (AppAppearance) -> Unit,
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
                appearance = appearance,
                onAppearance = onAppearance,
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

@Composable
private fun MineHomeContent(
    appearance: AppAppearance,
    onAppearance: (AppAppearance) -> Unit,
    todayEpochDay: Long,
    overview: ReadingOverview,
    onNavigate: (MinePage) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.mine_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            val metrics = listOf(
                R.string.mine_today_reading to formatReadingDuration(overview.todaySeconds),
                R.string.mine_total_reading to formatReadingDuration(overview.totalSeconds),
                R.string.mine_streak_days to stringResource(R.string.mine_streak_days_value, overview.streakDays),
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable { onNavigate(MinePage.StatsDetail) },
            ) {
                Row(
                    Modifier.fillMaxWidth().background(
                        Brush.linearGradient(listOf(Color(0xFF102931), Color(0xFF245453))),
                    ).padding(vertical = 20.dp, horizontal = 6.dp),
                ) {
                    metrics.forEach { (label, value) ->
                        Column(
                            Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(stringResource(label), color = Color(0xFFCDDEDB), fontSize = 12.sp)
                            Text(value, color = Color(0xFFFFE4B2), fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        }
                    }
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.mine_last_7_days), style = MaterialTheme.typography.bodySmall)
                    SevenDayBarChart(days = overview.last7Days, todayEpochDay = todayEpochDay)
                }
            }

            Surface(shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.mine_appearance), style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth().selectableGroup()) {
                        AppAppearance.entries.forEach { mode ->
                            val selected = appearance == mode
                            val label = when (mode) {
                                AppAppearance.SYSTEM -> R.string.mine_system
                                AppAppearance.DARK -> R.string.mine_dark
                                AppAppearance.LIGHT -> R.string.mine_light
                            }
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                    .selectable(selected, role = Role.RadioButton) { onAppearance(mode) }
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(stringResource(label), fontSize = 13.sp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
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
