package com.yuejing.reader.feature.library

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.OnlineSearchGroup

@Composable
internal fun OnlineSearchPage(
    initialKeyword: String,
    onBack: () -> Unit,
    onReadBook: (String) -> Unit,
) {
    val vm: OnlineSearchViewModel = hiltViewModel()
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val searchState = uiState.searchState
    var queryInput by rememberSaveable(initialKeyword) { mutableStateOf(initialKeyword) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    val addedToast = stringResource(R.string.online_detail_added_toast)

    LaunchedEffect(initialKeyword) {
        queryInput = initialKeyword
        vm.startSearch(initialKeyword)
    }

    LaunchedEffect(uiState.addedToShelfEventCount) {
        if (uiState.addedToShelfEventCount > 0) {
            Toast.makeText(context, addedToast, Toast.LENGTH_SHORT).show()
        }
    }

    DisposableEffect(Unit) {
        onDispose { vm.cancelSearch() }
    }

    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val metaSeparator = stringResource(R.string.discovery_meta_separator)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = {
                    vm.cancelSearch()
                    onBack()
                },
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.library_back),
                    tint = colors.onSurface,
                )
            }
            OutlinedTextField(
                value = queryInput,
                onValueChange = { queryInput = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        text = stringResource(R.string.online_search_placeholder),
                        fontSize = 14.sp,
                        color = colors.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                    )
                },
                trailingIcon = {
                    if (queryInput.isNotEmpty()) {
                        IconButton(onClick = { queryInput = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.online_search_clear),
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboardController?.hide()
                        vm.startSearch(queryInput)
                    },
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = Color.Transparent,
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                    focusedContainerColor = colors.surfaceContainerHigh,
                ),
            )
        }

        if (!searchState.finished) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (searchState.totalSources > 0) {
                    val progress = (searchState.doneSources.toFloat() / searchState.totalSources)
                        .coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Text(
                    text = stringResource(
                        R.string.online_search_progress,
                        searchState.doneSources,
                        searchState.totalSources,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)

        Box(modifier = Modifier.fillMaxSize()) {
            when {
                searchState.groups.isEmpty() && !searchState.finished -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.online_search_searching),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                searchState.groups.isEmpty() && searchState.finished -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.online_search_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                        if (searchState.failedSources > 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.online_search_failed_sources,
                                    searchState.failedSources,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(searchState.groups, key = { it.bookKey }) { group ->
                            OnlineSearchGroupRow(
                                group = group,
                                metaSeparator = metaSeparator,
                                onClick = { vm.openDetail(group) },
                            )
                        }
                        if (searchState.failedSources > 0) {
                            item(key = "failed_sources_footer") {
                                Text(
                                    text = stringResource(
                                        R.string.online_search_failed_sources,
                                        searchState.failedSources,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    uiState.selectedGroup?.let { group ->
        OnlineBookDetailSheet(
            group = group,
            selectedHitIndex = uiState.selectedHitIndex,
            isAdding = uiState.isAdding,
            addError = uiState.addError,
            onDismiss = vm::dismissDetail,
            onSelectHit = vm::selectHit,
            onAddToShelf = { vm.addOrRead(openReaderAfterAdd = false, onOpenReader = onReadBook) },
            onStartReading = { vm.addOrRead(openReaderAfterAdd = true, onOpenReader = onReadBook) },
        )
    }
}

@Composable
private fun OnlineSearchGroupRow(
    group: OnlineSearchGroup,
    metaSeparator: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val kind = remember(group) {
        group.hits.firstNotNullOfOrNull { it.kind?.takeIf(String::isNotBlank) }
    }
    val latestChapter = remember(group) {
        group.hits.firstNotNullOfOrNull { it.lastChapter?.takeIf(String::isNotBlank) }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OnlineBookCover(
                title = group.name,
                coverUrl = group.coverUrl,
                modifier = Modifier.width(62.dp),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (group.shelfBookId != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.secondaryContainer)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.online_search_on_shelf),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSecondaryContainer,
                            )
                        }
                    }
                }
                val metaText = listOfNotNull(
                    group.author.ifBlank { stringResource(R.string.online_detail_author_unknown) },
                    kind,
                ).joinToString(metaSeparator)
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!latestChapter.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.online_search_latest_chapter, latestChapter),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(R.string.online_search_source_count, group.hits.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.primary,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OnlineBookDetailSheet(
    group: OnlineSearchGroup,
    selectedHitIndex: Int,
    isAdding: Boolean,
    addError: String?,
    onDismiss: () -> Unit,
    onSelectHit: (Int) -> Unit,
    onAddToShelf: () -> Unit,
    onStartReading: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                OnlineBookCover(
                    title = group.name,
                    coverUrl = group.coverUrl,
                    modifier = Modifier.width(72.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                    )
                    Text(
                        text = group.author.ifBlank { stringResource(R.string.online_detail_author_unknown) },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            if (!group.intro.isNullOrBlank()) {
                Text(
                    text = group.intro.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = tokens.divider)

            Text(
                text = stringResource(R.string.online_detail_sources_title, group.hits.size),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface,
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                group.hits.forEachIndexed { index, hit ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isAdding) { onSelectHit(index) }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = index == selectedHitIndex,
                            onClick = if (isAdding) null else {
                                { onSelectHit(index) }
                            },
                            enabled = !isAdding,
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 4.dp),
                        ) {
                            Text(
                                text = hit.sourceName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!hit.lastChapter.isNullOrBlank()) {
                                Text(
                                    text = stringResource(
                                        R.string.online_search_latest_chapter,
                                        hit.lastChapter.orEmpty(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (isAdding) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            if (addError != null) {
                Text(
                    text = addError.ifBlank { stringResource(R.string.online_detail_add_failed) },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = onAddToShelf,
                    enabled = !isAdding && group.shelfBookId == null,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isAdding) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = stringResource(
                            if (group.shelfBookId != null) {
                                R.string.online_search_on_shelf
                            } else {
                                R.string.online_detail_add_to_shelf
                            },
                        ),
                    )
                }
                Button(
                    onClick = onStartReading,
                    enabled = !isAdding,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.online_detail_start_reading))
                }
            }
        }
    }
}

@Composable
private fun OnlineBookCover(
    title: String,
    coverUrl: String?,
    modifier: Modifier = Modifier,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = modifier
            .aspectRatio(.75f)
            .clip(RoundedCornerShape(4.dp))
            .background(tokens.discoveryCoverPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title,
            modifier = Modifier.padding(5.dp),
            color = tokens.discoveryOnCoverPlaceholder,
            fontFamily = FontFamily.Serif,
            maxLines = 3,
            fontSize = 12.sp,
            overflow = TextOverflow.Ellipsis,
        )
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
