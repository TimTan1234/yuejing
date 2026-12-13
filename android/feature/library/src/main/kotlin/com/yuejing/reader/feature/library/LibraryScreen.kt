package com.yuejing.reader.feature.library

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
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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

@Composable
fun LibraryScreen(
    modifier: Modifier = Modifier,
    onReadBook: (String) -> Unit = {},
    onOpenBookDetail: (bookId: String?, rankedBookId: String?) -> Unit = { _, _ -> },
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

    var toolsOpen by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var onlineSearchKeyword by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = onlineSearchKeyword != null && uiState.currentPage == LibraryPage.Home) {
        onlineSearchKeyword = null
    }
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
        when (uiState.currentPage) {
            LibraryPage.Home -> when {
                onlineSearchKeyword != null -> OnlineSearchPage(
                    initialKeyword = onlineSearchKeyword!!,
                    onBack = { onlineSearchKeyword = null },
                    onReadBook = onReadBook,
                )

                !toolsOpen -> DiscoveryScreen(
                    onLibrary = { toolsOpen = true },
                    onSearchSources = { keyword -> onlineSearchKeyword = keyword },
                    onOpenBookDetail = onOpenBookDetail,
                )

                else -> LibraryScreenContent(
                    uiState = uiState,
                    enabledSourceCount = sourceUiState.enabledCount,
                    totalSourceCount = sourceUiState.totalCount,
                    onImportClick = { launcher.launch(SUPPORTED_IMPORT_MIME_TYPES) },
                    onAddRemoteClick = viewModel::openAddRemote,
                    onOpenRemoteClick = viewModel::openRemoteLibrary,
                    onEditRemoteClick = viewModel::openEditRemote,
                    onDeleteRemoteConfirm = viewModel::deleteRemoteLibrary,
                    onOpenBookSourcesClick = viewModel::openBookSources,
                )
            }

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
                onLongPressItem = sourceViewModel::enterSelectionMode,
                onToggleSelection = sourceViewModel::toggleSelection,
                onToggleSelectAll = sourceViewModel::toggleSelectAllFiltered,
                onExitSelection = sourceViewModel::exitSelectionMode,
                onBatchEnable = { sourceViewModel.batchSetEnabled(true) },
                onBatchDisable = { sourceViewModel.batchSetEnabled(false) },
                onBatchDelete = sourceViewModel::batchDeleteSelected,
            )

            LibraryPage.SourceSubscriptions -> SourceSubscriptionsPage(
                subscriptions = sourceUiState.subscriptions,
                refreshingIds = sourceUiState.refreshingSubscriptionIds,
                isAdding = sourceUiState.isAddingSubscription,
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
    enabledSourceCount: Int = 0,
    totalSourceCount: Int = 0,
    onImportClick: () -> Unit,
    onAddRemoteClick: () -> Unit = {},
    onOpenRemoteClick: (RemoteLibrary) -> Unit = {},
    onEditRemoteClick: (RemoteLibrary) -> Unit = {},
    onDeleteRemoteConfirm: (String) -> Unit = {},
    onOpenBookSourcesClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var pendingDeleteLibrary by remember { mutableStateOf<RemoteLibrary?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(R.string.library_title),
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

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 本地导入区（保持不变）
            item(key = "import_action") {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Button(
                            onClick = onImportClick,
                            enabled = !uiState.isImporting,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (uiState.isImporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(text = stringResource(R.string.library_importing))
                            } else {
                                Text(text = stringResource(R.string.library_import_button))
                            }
                        }
                        Text(
                            text = stringResource(R.string.library_import_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            val result = uiState.lastResult
            if (result != null) {
                item(key = "import_summary") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.library_import_summary,
                                    result.imported,
                                    result.reused,
                                    result.failures.size,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (result.failures.isNotEmpty()) {
                    item(key = "failures_header") {
                        Text(
                            text = stringResource(R.string.library_import_failures_header),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    itemsIndexed(
                        items = result.failures,
                        key = { index, item -> "$index-${item.fileName}" },
                    ) { _, failure ->
                        ImportFailureRow(failure = failure)
                    }
                }
            }

            // 远程书库区
            item(key = "remote_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = stringResource(R.string.library_remote_section_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    TextButton(onClick = onAddRemoteClick) {
                        Text(
                            text = stringResource(R.string.library_remote_add),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            if (uiState.remoteLibraries.isEmpty()) {
                item(key = "remote_empty") {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.library_remote_empty_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(
                                onClick = onAddRemoteClick,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(text = stringResource(R.string.library_remote_add))
                            }
                        }
                    }
                }
            } else {
                items(
                    items = uiState.remoteLibraries,
                    key = { "remote-${it.id}" },
                ) { library ->
                    RemoteLibraryRow(
                        library = library,
                        onClick = { onOpenRemoteClick(library) },
                        onEdit = { onEditRemoteClick(library) },
                        onDelete = { pendingDeleteLibrary = library },
                    )
                }
            }

            // 书源区
            item(key = "source_header") {
                Text(
                    text = stringResource(R.string.library_source_section_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 8.dp, start = 4.dp),
                )
            }

            item(key = "source_manage_entry") {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenBookSourcesClick),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.library_source_manage),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = stringResource(
                                R.string.library_source_count_summary,
                                enabledSourceCount,
                                totalSourceCount,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }

    pendingDeleteLibrary?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteLibrary = null },
            containerColor = MaterialTheme.colorScheme.surface,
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
