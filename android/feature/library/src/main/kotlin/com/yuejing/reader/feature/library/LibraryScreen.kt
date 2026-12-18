package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.YueJingPageTransition
import com.yuejing.reader.core.designsystem.component.YueJingBadgeTone
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingSectionHeader
import com.yuejing.reader.core.designsystem.component.YueJingSettingRow
import com.yuejing.reader.core.designsystem.component.YueJingStatusBadge
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.ImportFailure
import com.yuejing.reader.core.data.ImportResult
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.RemoteLibrary
import com.yuejing.reader.core.model.RemoteProtocol
import com.yuejing.reader.feature.library.telegram.TelegramPage

private val SUPPORTED_IMPORT_MIME_TYPES = arrayOf(
    "text/plain",
    "application/epub+zip",
    // Many file providers do not know the EPUB MIME type; the importer still rejects non-txt/epub names.
    "application/octet-stream",
)

private val SOURCE_IMPORT_MIME_TYPES = arrayOf(
    "application/json",
    "text/plain",
    "*/*",
)

private data class LibraryFrame(
    val library: LibraryUiState,
    val sources: BookSourceUiState,
    val toolsOpen: Boolean,
    val keyword: String?,
) {
    val depth: Int get() = when (library.currentPage) {
        LibraryPage.Home -> if (toolsOpen || keyword != null) 1 else 0
        LibraryPage.SourceSubscriptions, is LibraryPage.DebugSource -> 3
        else -> 2
    }
}

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    onReadBook: (String) -> Unit = {},
    onOpenBookDetail: (bookId: String?, rankedBookId: String?) -> Unit = { _, _ -> },
    initialSearchKeyword: String? = null,
    manageSources: Boolean = false,
    importLocal: Boolean = false,
    onOpenWork: (BookDetailRoute) -> Unit = {},
    /** Set when the page was opened for a tag: leaving the results returns to the book. */
    onCatalogBack: (() -> Unit)? = null,
) {
    val viewModel: LibraryViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sourceViewModel: BookSourceViewModel = hiltViewModel()
    val sourceUiState by sourceViewModel.uiState.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importBooks(uris)
        }
    }

    val sourceFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            sourceViewModel.importFromUri(uri)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val pending = uiState.pendingSnackbar
    val snackbarMessage = pending?.let { snackbarMessage(it) }
    LaunchedEffect(pending) {
        if (pending != null && snackbarMessage != null) {
            // Clear only after showing: clearing first would change the key and cancel this effect.
            snackbarHostState.showSnackbar(snackbarMessage)
            viewModel.onSnackbarShown()
        }
    }

    val pendingSourceSnackbar = sourceUiState.pendingSnackbar
    val sourceSnackbarText = pendingSourceSnackbar?.let { sourceSnackbarMessage(it) }
    LaunchedEffect(pendingSourceSnackbar) {
        if (pendingSourceSnackbar != null && sourceSnackbarText != null) {
            snackbarHostState.showSnackbar(sourceSnackbarText)
            sourceViewModel.onSnackbarShown()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            sourceViewModel.stopDebug()
            if (uiState.currentPage is LibraryPage.BrowseWebDav ||
                uiState.currentPage is LibraryPage.BrowseOpds
            ) {
                viewModel.leaveBrowsePage()
            }
        }
    }

    var toolsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(importLocal) }
    var pendingImport by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(importLocal) }
    LaunchedEffect(pendingImport) {
        if (pendingImport) {
            pendingImport = false
            launcher.launch(SUPPORTED_IMPORT_MIME_TYPES)
        }
    }
    var onlineSearchKeyword by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(initialSearchKeyword) }
    LaunchedEffect(manageSources) { if (manageSources) viewModel.openBookSources() }
    var onlineSearchSessionId by androidx.compose.runtime.saveable.rememberSaveable { mutableLongStateOf(0L) }
    BackHandler(enabled = onlineSearchKeyword == null && toolsOpen && uiState.currentPage == LibraryPage.Home) {
        toolsOpen = false
    }
    BackHandler(enabled = uiState.currentPage != LibraryPage.Home) {
        if (uiState.currentPage is LibraryPage.DebugSource) {
            sourceViewModel.stopDebug()
        }
        viewModel.navigateBack()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(YueJingThemeTokens.extendedColors.pageBackground)
            .statusBarsPadding(),
    ) {
        YueJingPageTransition(
            target = LibraryFrame(uiState, sourceUiState, toolsOpen, onlineSearchKeyword),
            pageKey = { Triple(it.library.currentPage, it.toolsOpen, it.keyword) },
            depth = { it.depth },
        ) { (uiState, sourceUiState, showingTools, keyword) ->
            when (uiState.currentPage) {
                LibraryPage.Home -> when {
                    keyword != null -> OnlineSearchPage(
                        sessionId = onlineSearchSessionId,
                        initialKeyword = keyword,
                        onBack = { onlineSearchKeyword = null },
                        onReadBook = onReadBook,
                    )

                    !showingTools -> DiscoveryScreen(
                        onLibrary = { toolsOpen = true },
                        onSearchSources = { keyword ->
                            onlineSearchSessionId++
                            onlineSearchKeyword = keyword
                        },
                        onOpenBookDetail = onOpenBookDetail,
                        onOpenWork = { onOpenWork(workRoute(it)) },
                        onCatalogBack = onCatalogBack,
                    )

                    else -> LibraryScreenContent(
                        onBack = { toolsOpen = false },
                        uiState = uiState,
                        enabledSourceCount = sourceUiState.enabledCount,
                        totalSourceCount = sourceUiState.totalCount,
                        onImportClick = { launcher.launch(SUPPORTED_IMPORT_MIME_TYPES) },
                        onAddRemoteClick = viewModel::openAddRemote,
                        onTelegramClick = viewModel::openTelegram,
                        onOpenRemoteClick = viewModel::openRemoteLibrary,
                        onEditRemoteClick = viewModel::openEditRemote,
                        onDeleteRemoteConfirm = viewModel::deleteRemoteLibrary,
                        onOpenBookSourcesClick = viewModel::openBookSources,
                    )
                }

                LibraryPage.Telegram -> TelegramPage(
                    onBack = { viewModel.navigateBack() },
                    onReadBook = onReadBook,
                )

                is LibraryPage.EditRemote -> RemoteLibraryFormPage(
                    state = uiState.formState,
                    onBack = { viewModel.navigateBack() },
                    onProtocolChange = viewModel::updateFormProtocol,
                    onUrlChange = viewModel::updateFormUrl,
                    onNameChange = viewModel::updateFormName,
                    onUsernameChange = viewModel::updateFormUsername,
                    onPasswordChange = viewModel::updateFormPassword,
                    onTestAndSave = { viewModel.testAndSaveRemote() },
                    onDismissCertPrompt = viewModel::dismissFormCertPrompt,
                    onTrustCertAndRetry = viewModel::trustFormCertificateAndRetry,
                )

                is LibraryPage.BrowseWebDav -> WebDavBrowsePage(
                    state = uiState.webDavState,
                    onBack = { viewModel.navigateBack() },
                    onEnterDirectory = viewModel::enterWebDavDirectory,
                    onDownloadBook = viewModel::downloadWebDavBook,
                    onImportFolder = viewModel::importCurrentWebDavFolder,
                    onRetry = viewModel::retryWebDav,
                    onDismissCertPrompt = viewModel::dismissWebDavCertPrompt,
                    onTrustCertAndRetry = viewModel::trustWebDavCertAndRetry,
                )

                is LibraryPage.BrowseOpds -> OpdsBrowsePage(
                    state = uiState.opdsState,
                    httpClientProvider = viewModel::getOpdsHttpClient,
                    onBack = { viewModel.navigateBack() },
                    onOpenNavigation = viewModel::openOpdsNavigation,
                    onSearchInputChange = viewModel::updateOpdsSearchInput,
                    onSubmitSearch = viewModel::submitOpdsSearch,
                    onLoadMore = viewModel::loadNextOpdsPage,
                    onDownloadBook = viewModel::downloadOpdsBook,
                    onRetry = viewModel::retryOpds,
                    onDismissCertPrompt = viewModel::dismissOpdsCertPrompt,
                    onTrustCertAndRetry = viewModel::trustOpdsCertAndRetry,
                )

                LibraryPage.BookSources -> BookSourcesPage(
                    state = sourceUiState,
                    onBack = { viewModel.navigateBack() },
                    onOpenSearch = sourceViewModel::openSearch,
                    onSearchQueryChange = sourceViewModel::updateSearchQuery,
                    onCloseSearch = sourceViewModel::closeSearch,
                    onSelectFilter = sourceViewModel::selectFilter,
                    onSelectSortOrder = sourceViewModel::selectSortOrder,
                    onStartBatchCheck = sourceViewModel::startBatchCheck,
                    onCancelBatchCheck = sourceViewModel::cancelBatchCheck,
                    onDisableInvalidSources = sourceViewModel::disableInvalidSources,
                    onImportFromFile = { sourceFileLauncher.launch(SOURCE_IMPORT_MIME_TYPES) },
                    onImportFromClipboard = {
                        val text = clipboardManager.getText()?.text
                        sourceViewModel.importFromClipboardText(text)
                    },
                    onImportFromUrl = sourceViewModel::importFromUrl,
                    onOpenSubscriptions = viewModel::openSourceSubscriptions,
                    onOpenDebug = { item ->
                        sourceViewModel.prepareDebug(item.id, item.name)
                        viewModel.openDebugSource(item.id, item.name)
                    },
                    onToggleEnabled = sourceViewModel::setSourceEnabled,
                    onEnterBatchManage = sourceViewModel::enterBatchManageMode,
                    onLongPressItem = sourceViewModel::enterSelectionMode,
                    onToggleSelection = sourceViewModel::toggleSelection,
                    onToggleSelectAll = sourceViewModel::toggleSelectAllFiltered,
                    onSelectInvalid = sourceViewModel::selectInvalidFiltered,
                    onSelectAbnormal = sourceViewModel::selectAbnormalFiltered,
                    onSelectSlow = sourceViewModel::selectSlowSearchFiltered,
                    onClearSelection = sourceViewModel::clearSelection,
                    onExitSelection = sourceViewModel::exitSelectionMode,
                    onBatchEnable = { sourceViewModel.batchSetEnabled(true) },
                    onBatchDisable = { sourceViewModel.batchSetEnabled(false) },
                    onBatchDelete = sourceViewModel::batchDeleteSelected,
                )

                LibraryPage.SourceSubscriptions -> SourceSubscriptionsPage(
                    subscriptions = sourceUiState.subscriptions,
                    refreshingIds = sourceUiState.refreshingSubscriptionIds,
                    isAdding = sourceUiState.isAddingSubscription,
                    addError = sourceUiState.addSubscriptionError,
                    addSuccessId = sourceUiState.addSubscriptionSuccessId,
                    onClearAddError = sourceViewModel::clearAddSubscriptionError,
                    onBack = { viewModel.navigateBack() },
                    onAddSubscription = sourceViewModel::addSubscription,
                    onRefreshSubscription = sourceViewModel::refreshSubscription,
                    onDeleteSubscription = sourceViewModel::deleteSubscription,
                )

                is LibraryPage.DebugSource -> SourceDebugPage(
                    state = sourceUiState.debugState,
                    onBack = { viewModel.navigateBack() },
                    onKeywordChange = sourceViewModel::updateDebugKeyword,
                    onStart = sourceViewModel::startDebug,
                    onStop = sourceViewModel::stopDebug,
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Composable
private fun sourceSnackbarMessage(msg: SourceSnackbarMessage): String = when (msg) {
    is SourceSnackbarMessage.ImportSummary -> {
        val r = msg.result
        if (r.invalid > 0) {
            stringResource(R.string.library_source_import_result_with_invalid, r.added, r.updated, r.invalid)
        } else {
            stringResource(R.string.library_source_import_result, r.added, r.updated)
        }
    }

    is SourceSnackbarMessage.SubscriptionSummary -> {
        val r = msg.result
        if (r.invalid > 0) {
            stringResource(R.string.library_sub_result_with_invalid, r.added, r.updated, r.removed, r.invalid)
        } else {
            stringResource(R.string.library_sub_result, r.added, r.updated, r.removed)
        }
    }

    is SourceSnackbarMessage.ImportFailed ->
        stringResource(R.string.library_source_import_failed, msg.reason)

    is SourceSnackbarMessage.SubscriptionFailed ->
        stringResource(R.string.library_sub_failed, msg.reason)

    SourceSnackbarMessage.ClipboardEmpty ->
        stringResource(R.string.library_source_clipboard_empty)

    is SourceSnackbarMessage.NetworkSkipped -> stringResource(R.string.library_source_network_skipped, msg.count)
    is SourceSnackbarMessage.CheckFinished ->
        if (msg.internalErrorCount > 0) {
            stringResource(
                R.string.library_source_check_finished_with_errors,
                msg.completed,
                msg.total,
                msg.abnormalCount,
                msg.internalErrorCount,
            )
        } else {
            stringResource(R.string.library_source_check_finished, msg.completed, msg.total, msg.abnormalCount)
        }

    is SourceSnackbarMessage.CheckCancelled ->
        stringResource(R.string.library_source_check_cancelled, msg.completed, msg.total)

    SourceSnackbarMessage.CheckFailed ->
        stringResource(R.string.library_source_check_failed)

    is SourceSnackbarMessage.InvalidDisabled ->
        if (msg.disabledCount > 0) {
            stringResource(R.string.library_source_disable_invalid_done, msg.disabledCount)
        } else {
            stringResource(R.string.library_source_disable_invalid_none)
        }

    SourceSnackbarMessage.DisableInvalidFailed ->
        stringResource(R.string.library_source_disable_invalid_failed)

    is SourceSnackbarMessage.BatchEnabled ->
        stringResource(R.string.library_source_batch_enabled_done, msg.count)

    is SourceSnackbarMessage.BatchDisabled ->
        stringResource(R.string.library_source_batch_disabled_done, msg.count)

    is SourceSnackbarMessage.BatchDeleted ->
        stringResource(R.string.library_source_batch_deleted_done, msg.count)
}

@Composable
private fun snackbarMessage(result: ImportResult): String {
    val titles = result.reusedTitles
    if (result.imported == 0 && result.failures.isEmpty() && titles.size == 1) {
        return stringResource(R.string.library_snackbar_single_reused, titles.single())
    }
    val summary = stringResource(
        R.string.library_import_summary,
        result.imported,
        result.reused,
        result.failures.size,
    )
    if (titles.isEmpty()) return summary
    val shown = titles.take(3).joinToString("") { "《$it》" }
    val names = if (titles.size > 3) {
        stringResource(R.string.library_snackbar_more_titles, shown, titles.size)
    } else {
        shown
    }
    return summary + "\n" + stringResource(R.string.library_snackbar_reused_titles, names)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryScreenContent(
    uiState: LibraryUiState,
    onBack: () -> Unit = {},
    enabledSourceCount: Int = 0,
    totalSourceCount: Int = 0,
    onImportClick: () -> Unit,
    onAddRemoteClick: () -> Unit = {},
    onTelegramClick: () -> Unit = {},
    onOpenRemoteClick: (RemoteLibrary) -> Unit = {},
    onEditRemoteClick: (RemoteLibrary) -> Unit = {},
    onDeleteRemoteConfirm: (String) -> Unit = {},
    onOpenBookSourcesClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var pendingDeleteLibrary by remember { mutableStateOf<RemoteLibrary?>(null) }

    YueJingSubPageScaffold(modifier) {
        YueJingTopBar(
            onBack = onBack,
            title = stringResource(R.string.library_title),
        )
        HorizontalDivider(
            thickness = 0.5.dp,
            color = YueJingThemeTokens.extendedColors.divider,
        )

        val tokens = YueJingThemeTokens.extendedColors
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            // 分区一：本地文件
            item(key = "local_header") {
                YueJingSectionHeader(title = stringResource(R.string.library_local_section_title))
            }
            item(key = "import_action") {
                Surface(
                    color = tokens.cardSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        YueJingSettingRow(
                            title = stringResource(
                                if (uiState.isImporting) R.string.library_importing else R.string.library_import_button,
                            ),
                            leadingIcon = Icons.Default.Add,
                            enabled = !uiState.isImporting,
                            showChevron = !uiState.isImporting,
                            trailing = if (uiState.isImporting) {
                                {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                }
                            } else {
                                null
                            },
                            onClick = onImportClick,
                        )
                        val result = uiState.lastResult
                        if (result != null) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = tokens.divider,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.library_import_summary,
                                        result.imported,
                                        result.reused,
                                        result.failures.size,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (result.failures.isNotEmpty()) {
                                    YueJingStatusBadge(
                                        text = "${result.failures.size}",
                                        tone = YueJingBadgeTone.Error,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val result = uiState.lastResult
            if (result != null && result.failures.isNotEmpty()) {
                item(key = "failures_header") {
                    Text(
                        text = stringResource(R.string.library_import_failures_header),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                    )
                }
                itemsIndexed(
                    items = result.failures,
                    key = { index, item -> "$index-${item.fileName}" },
                ) { _, failure ->
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        ImportFailureRow(failure = failure)
                    }
                }
            }

            // 分区二：远程书库
            item(key = "remote_header") {
                Spacer(modifier = Modifier.height(12.dp))
                YueJingSectionHeader(
                    title = stringResource(R.string.library_remote_section_title),
                    badgeText = if (uiState.remoteLibraries.isNotEmpty()) "${uiState.remoteLibraries.size}" else null,
                    trailing = if (uiState.remoteLibraries.isNotEmpty()) {
                        {
                            TextButton(onClick = onAddRemoteClick) {
                                Text(
                                    text = stringResource(R.string.library_remote_add),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    } else {
                        null
                    },
                )
            }

            if (uiState.remoteLibraries.isEmpty()) {
                item(key = "remote_empty") {
                    Surface(
                        color = tokens.cardSurface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        YueJingSettingRow(
                            title = stringResource(R.string.library_remote_add_protocol),
                            leadingIcon = Icons.Default.Add,
                            onClick = onAddRemoteClick,
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = uiState.remoteLibraries,
                    key = { _, it -> "remote-${it.id}" },
                ) { idx, library ->
                    if (idx > 0) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = tokens.divider,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    RemoteLibraryRow(
                        library = library,
                        onClick = { onOpenRemoteClick(library) },
                        onEdit = { onEditRemoteClick(library) },
                        onDelete = { pendingDeleteLibrary = library },
                    )
                }
            }

            item(key = "telegram") {
                Surface(color = tokens.cardSurface, modifier = Modifier.fillMaxWidth()) {
                    YueJingSettingRow(
                        title = stringResource(R.string.telegram_title),
                        leadingIcon = Icons.Default.Search,
                        onClick = onTelegramClick,
                    )
                }
            }

            // 分区三：书源管理
            item(key = "source_header") {
                Spacer(modifier = Modifier.height(12.dp))
                YueJingSectionHeader(
                    title = stringResource(R.string.library_source_section_title),
                )
            }

            item(key = "source_manage_entry") {
                Surface(
                    color = tokens.cardSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    YueJingSettingRow(
                        title = stringResource(R.string.library_source_manage),
                        leadingIcon = Icons.Default.Settings,
                        trailingText = stringResource(
                            R.string.library_source_count_summary,
                            enabledSourceCount,
                            totalSourceCount,
                        ),
                        onClick = onOpenBookSourcesClick,
                    )
                }
            }
        }
    }

    pendingDeleteLibrary?.let { target ->
        YueJingDialog(
            onDismissRequest = { pendingDeleteLibrary = null },
            title = { Text(stringResource(R.string.library_remote_delete_title)) },
            text = {
                Text(
                    text = stringResource(R.string.library_remote_delete_message, target.name),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteRemoteConfirm(target.id)
                        pendingDeleteLibrary = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.library_remote_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteLibrary = null }) {
                    Text(
                        text = stringResource(R.string.library_remote_cancel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
        )
    }
}

@Composable
private fun RemoteLibraryRow(
    library: RemoteLibrary,
    onClick: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val host = remember(library.baseUrl) { LibraryViewModel.extractHost(library.baseUrl) }
    val protocolLabel = stringResource(
        if (library.protocol == RemoteProtocol.WEBDAV) {
            R.string.library_remote_protocol_webdav
        } else {
            R.string.library_remote_protocol_opds
        },
    )

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = library.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = protocolLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Text(
                    text = host,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.library_remote_edit),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.library_remote_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ImportFailureRow(failure: ImportFailure) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = failure.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = failure.reason,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LibraryScreenLightPreview() {
    YueJingTheme(darkTheme = false) {
        LibraryScreenContent(
            uiState = LibraryUiState(
                isImporting = false,
                lastResult = ImportResult(
                    imported = 2,
                    reused = 1,
                    failures = listOf(ImportFailure("坏文件.epub", "EPUB 文件已损坏或格式无效")),
                ),
            ),
            onImportClick = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun LibraryScreenDarkPreview() {
    YueJingTheme(darkTheme = true) {
        LibraryScreenContent(
            uiState = LibraryUiState(isImporting = true),
            onImportClick = {},
        )
    }
}
