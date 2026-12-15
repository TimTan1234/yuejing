package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingFormField
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingToggleableRow
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.SourceSubscription
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourceSubscriptionsPage(
    subscriptions: List<SourceSubscription>,
    refreshingIds: Set<String>,
    isAdding: Boolean,
    addError: String? = null,
    addSuccessId: Long = 0L,
    onClearAddError: () -> Unit = {},
    onBack: () -> Unit,
    onAddSubscription: (name: String, url: String) -> Unit,
    onRefreshSubscription: (id: String) -> Unit,
    onDeleteSubscription: (id: String, deleteSources: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAddDialog by rememberSaveable { mutableStateOf(false) }
    var handledAddSuccessId by rememberSaveable { mutableLongStateOf(addSuccessId) }
    var pendingDeleteSub by remember { mutableStateOf<SourceSubscription?>(null) }

    LaunchedEffect(addSuccessId) {
        if (addSuccessId != handledAddSuccessId) {
            handledAddSuccessId = addSuccessId
            showAddDialog = false
        }
    }

    YueJingSubPageScaffold(modifier) {
        YueJingTopBar(
            onBack = onBack,
            title = stringResource(R.string.library_sub_title),
            actions = {
                TextButton(
                    enabled = !isAdding,
                    onClick = { showAddDialog = true },
                ) {
                    Text(
                        text = stringResource(R.string.library_sub_add),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            },
        )

        if (isAdding) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            HorizontalDivider(
                thickness = 0.5.dp,
                color = YueJingThemeTokens.extendedColors.divider,
            )
        }

        if (subscriptions.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.library_sub_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = subscriptions,
                    key = { it.id },
                ) { sub ->
                    SubscriptionRow(
                        subscription = sub,
                        isRefreshing = sub.id in refreshingIds,
                        onRefresh = { onRefreshSubscription(sub.id) },
                        onDelete = { pendingDeleteSub = sub },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddSubscriptionDialog(
            isSubmitting = isAdding,
            serverError = addError,
            onClearServerError = onClearAddError,
            onDismiss = {
                if (!isAdding) {
                    onClearAddError()
                    showAddDialog = false
                }
            },
            onConfirm = onAddSubscription,
        )
    }

    pendingDeleteSub?.let { target ->
        DeleteSubscriptionDialog(
            subscription = target,
            onDismiss = { pendingDeleteSub = null },
            onConfirm = { deleteSources ->
                pendingDeleteSub = null
                onDeleteSubscription(target.id, deleteSources)
            },
        )
    }
}

@Composable
private fun SubscriptionRow(
    subscription: SourceSubscription,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    val fetchedAt = subscription.lastFetchedAt
    val lastFetchedText = if (fetchedAt != null) {
        val formatted = remember(fetchedAt) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(fetchedAt))
        }
        stringResource(R.string.library_sub_last_fetched, formatted)
    } else {
        stringResource(R.string.library_sub_never_fetched)
    }
    val countText = stringResource(R.string.library_sub_source_count, subscription.sourceCount)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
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
                Text(
                    text = subscription.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subscription.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "$lastFetchedText · $countText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isRefreshing) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.library_sub_refresh),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            var menuExpanded by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = stringResource(R.string.library_sub_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.library_sub_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AddSubscriptionDialog(
    isSubmitting: Boolean,
    serverError: String?,
    onClearServerError: () -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (name: String, url: String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    fun submit() {
        if (isSubmitting) return
        val trimmedName = name.trim()
        val trimmedUrl = url.trim()
        if (trimmedName.isEmpty() || trimmedUrl.isEmpty()) {
            showError = true
        } else {
            onConfirm(trimmedName, trimmedUrl)
        }
    }

    YueJingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_sub_add_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                YueJingFormField(
                    value = name,
                    onValueChange = {
                        name = it
                        showError = false
                        if (serverError != null) onClearServerError()
                    },
                    label = stringResource(R.string.library_sub_name_label),
                    placeholder = stringResource(R.string.library_sub_name_hint),
                    enabled = !isSubmitting,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                YueJingFormField(
                    value = url,
                    onValueChange = {
                        url = it
                        showError = false
                        if (serverError != null) onClearServerError()
                    },
                    label = stringResource(R.string.library_sub_url_label),
                    placeholder = stringResource(R.string.library_sub_url_hint),
                    errorText = when {
                        showError -> stringResource(R.string.library_sub_input_required)
                        !serverError.isNullOrBlank() -> serverError
                        else -> null
                    },
                    enabled = !isSubmitting,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = { submit() },
            ) {
                Text(
                    text = stringResource(R.string.library_remote_confirm),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.library_remote_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}

@Composable
private fun DeleteSubscriptionDialog(
    subscription: SourceSubscription,
    onDismiss: () -> Unit,
    onConfirm: (deleteSources: Boolean) -> Unit,
) {
    var deleteSources by rememberSaveable(subscription.id) { mutableStateOf(false) }

    YueJingDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_sub_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.library_sub_delete_message, subscription.name),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                YueJingToggleableRow(
                    checked = deleteSources,
                    onCheckedChange = { deleteSources = it },
                    label = stringResource(R.string.library_sub_delete_with_sources),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(deleteSources) }) {
                Text(
                    text = stringResource(R.string.library_sub_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.library_remote_cancel),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
    )
}
