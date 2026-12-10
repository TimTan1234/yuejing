package com.yuejing.reader.feature.library

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.ImportFailure
import com.yuejing.reader.core.data.ImportResult
import com.yuejing.reader.core.designsystem.theme.YueJingTheme
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens

private val SUPPORTED_IMPORT_MIME_TYPES = arrayOf(
    "text/plain",
    "application/epub+zip",
    // Many file providers do not know the EPUB MIME type; the importer still rejects non-txt/epub names.
    "application/octet-stream",
)

@Composable
fun LibraryScreen(modifier: Modifier = Modifier) {
    val viewModel: LibraryViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importBooks(uris)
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

    Box(modifier = modifier) {
        LibraryScreenContent(
            uiState = uiState,
            onImportClick = { launcher.launch(SUPPORTED_IMPORT_MIME_TYPES) },
        )
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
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
    onImportClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
