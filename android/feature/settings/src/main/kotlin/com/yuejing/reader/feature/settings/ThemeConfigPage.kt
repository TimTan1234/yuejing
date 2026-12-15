package com.yuejing.reader.feature.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import com.yuejing.reader.core.designsystem.theme.YueJingColors
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.designsystem.theme.parseThemeColorOrNull
import com.yuejing.reader.core.model.CustomThemeConfig
import com.yuejing.reader.core.model.ThemePreferences
import kotlinx.coroutines.launch

@Composable
internal fun ThemeConfigPage(
    preferences: ThemePreferences,
    onBack: () -> Unit,
    onSelectLightTheme: (String?) -> Unit,
    onSelectDarkTheme: (String?) -> Unit,
    onImportJson: suspend (String) -> Result<Unit>,
    onReadFileUri: suspend (Uri) -> String?,
    onDeleteTheme: (CustomThemeConfig) -> Unit,
    onExportThemeJson: (CustomThemeConfig) -> String,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = YueJingThemeTokens.extendedColors

    var showImportDialog by rememberSaveable { mutableStateOf(false) }
    var importJsonInput by rememberSaveable { mutableStateOf("") }
    var importError by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<CustomThemeConfig?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val content = onReadFileUri(uri)
                if (content == null) {
                    importError = context.getString(R.string.mine_theme_import_read_failed)
                } else {
                    importJsonInput = content
                    importError = null
                }
            }
        }
    }

    val lightThemes = remember(preferences.savedThemes) { preferences.lightThemes() }
    val darkThemes = remember(preferences.savedThemes) { preferences.darkThemes() }

    YueJingSubPageScaffold {
        YueJingTopBar(
            title = stringResource(R.string.mine_theme_title),
            onBack = onBack,
            actions = {
                TextButton(
                    onClick = {
                        importError = null
                        showImportDialog = true
                    },
                ) {
                    Text(
                        text = stringResource(R.string.mine_theme_import_action),
                        color = tokens.onTopBarBackground,
                        fontWeight = FontWeight.Medium,
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = YueJingSpacing.ScreenHorizontal,
                vertical = 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro_card") {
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
                            text = stringResource(R.string.mine_theme_empty_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(
                            onClick = {
                                importError = null
                                showImportDialog = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(text = stringResource(R.string.mine_theme_import_action))
                        }
                    }
                }
            }

            item(key = "header_light") {
                ThemeSectionHeader(title = stringResource(R.string.mine_theme_section_light))
            }

            item(key = "default_light") {
                ThemeCard(
                    title = stringResource(R.string.mine_theme_default_name),
                    isSelected = preferences.activeLightThemeName == null,
                    primaryColor = YueJingColors.LightPageBackground,
                    backgroundColor = YueJingColors.LightPageBackground,
                    bottomColor = YueJingColors.LightCardSurface,
                    accentColor = YueJingColors.LightPrimary,
                    onClick = { onSelectLightTheme(null) },
                )
            }

            items(
                items = lightThemes,
                key = { it.storageKey },
            ) { theme ->
                CustomThemeCard(
                    config = theme,
                    isSelected = preferences.activeLightThemeName == theme.themeName,
                    onSelect = { onSelectLightTheme(theme.themeName) },
                    onCopyJson = {
                        copyTextToClipboard(
                            context = context,
                            label = theme.themeName,
                            text = onExportThemeJson(theme),
                        )
                        Toast.makeText(
                            context,
                            context.getString(R.string.mine_theme_copied_toast, theme.themeName),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onDelete = { pendingDelete = theme },
                )
            }

            item(key = "header_dark") {
                Spacer(modifier = Modifier.height(4.dp))
                ThemeSectionHeader(title = stringResource(R.string.mine_theme_section_dark))
            }

            item(key = "default_dark") {
                ThemeCard(
                    title = stringResource(R.string.mine_theme_default_name),
                    isSelected = preferences.activeDarkThemeName == null,
                    primaryColor = YueJingColors.DarkPageBackground,
                    backgroundColor = YueJingColors.DarkPageBackground,
                    bottomColor = YueJingColors.DarkCardSurface,
                    accentColor = YueJingColors.DarkPrimary,
                    onClick = { onSelectDarkTheme(null) },
                )
            }

            items(
                items = darkThemes,
                key = { it.storageKey },
            ) { theme ->
                CustomThemeCard(
                    config = theme,
                    isSelected = preferences.activeDarkThemeName == theme.themeName,
                    onSelect = { onSelectDarkTheme(theme.themeName) },
                    onCopyJson = {
                        copyTextToClipboard(
                            context = context,
                            label = theme.themeName,
                            text = onExportThemeJson(theme),
                        )
                        Toast.makeText(
                            context,
                            context.getString(R.string.mine_theme_copied_toast, theme.themeName),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                    onDelete = { pendingDelete = theme },
                )
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showImportDialog) {
        YueJingDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(text = stringResource(R.string.mine_theme_import_title)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.mine_theme_import_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val pasted = readClipboardText(context)
                                if (pasted.isNullOrBlank()) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.mine_theme_clipboard_empty),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                } else {
                                    importJsonInput = pasted
                                    importError = null
                                }
                            },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.mine_theme_import_paste),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.mine_theme_import_file),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedTextField(
                        value = importJsonInput,
                        onValueChange = {
                            importJsonInput = it
                            importError = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 220.dp),
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                        ),
                        placeholder = {
                            Text(
                                text = "{\n  \"themeName\": \"小被子·白猫\",\n  \"primaryColor\": \"#ffdbdbd9\",\n  \"accentColor\": \"#ffae6b62\",\n  \"backgroundColor\": \"#ffdbdbd9\",\n  \"bottomBackground\": \"#ffdbdbd9\",\n  \"isNightTheme\": false\n}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        },
                        isError = importError != null,
                    )
                    if (importError != null) {
                        Text(
                            text = importError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            val result = onImportJson(importJsonInput)
                            result.onSuccess {
                                importJsonInput = ""
                                importError = null
                                showImportDialog = false
                            }.onFailure { err ->
                                importError = err.message ?: context.getString(R.string.mine_theme_import_read_failed)
                            }
                        }
                    },
                ) {
                    Text(text = stringResource(R.string.mine_theme_import_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(text = stringResource(R.string.mine_theme_import_cancel))
                }
            },
        )
    }

    val targetDelete = pendingDelete
    if (targetDelete != null) {
        YueJingDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(text = stringResource(R.string.mine_theme_delete_confirm_title)) },
            text = {
                Text(
                    text = stringResource(R.string.mine_theme_delete_confirm_body, targetDelete.themeName),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTheme(targetDelete)
                        pendingDelete = null
                    },
                ) {
                    Text(
                        text = stringResource(R.string.mine_theme_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(text = stringResource(R.string.mine_theme_import_cancel))
                }
            },
        )
    }
}

@Composable
private fun ThemeSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

@Composable
private fun CustomThemeCard(
    config: CustomThemeConfig,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onCopyJson: () -> Unit,
    onDelete: () -> Unit,
) {
    val fallbackBg = if (config.isNightTheme) YueJingColors.DarkBackground else YueJingColors.LightBackground
    val fallbackAccent = if (config.isNightTheme) YueJingColors.DarkPrimary else YueJingColors.LightPrimary

    ThemeCard(
        title = config.themeName,
        isSelected = isSelected,
        primaryColor = parseThemeColorOrNull(config.primaryColor) ?: fallbackBg,
        backgroundColor = parseThemeColorOrNull(config.backgroundColor) ?: fallbackBg,
        bottomColor = parseThemeColorOrNull(config.bottomBackground) ?: fallbackBg,
        accentColor = parseThemeColorOrNull(config.accentColor) ?: fallbackAccent,
        onClick = onSelect,
        actions = {
            TextButton(
                onClick = onCopyJson,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.mine_theme_copy_json),
                    fontSize = 12.sp,
                )
            }
            TextButton(
                onClick = onDelete,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.mine_theme_delete),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
    )
}

@Composable
private fun ThemeCard(
    title: String,
    isSelected: Boolean,
    primaryColor: Color,
    backgroundColor: Color,
    bottomColor: Color,
    accentColor: Color,
    onClick: () -> Unit,
    actions: (@Composable () -> Unit)? = null,
) {
    val tokens = YueJingThemeTokens.extendedColors
    val borderColor = if (isSelected) MaterialTheme.colorScheme.primary else tokens.divider
    val borderWidth = if (isSelected) 1.5.dp else 0.5.dp

    Surface(
        color = tokens.cardSurface,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(borderWidth, borderColor, RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ThemeSwatchPreview(
                    primaryColor = primaryColor,
                    backgroundColor = backgroundColor,
                    bottomColor = bottomColor,
                    accentColor = accentColor,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.mine_theme_active_badge),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ColorDot(primaryColor)
                        ColorDot(backgroundColor)
                        ColorDot(bottomColor)
                        ColorDot(accentColor)
                    }
                }
            }
            if (actions != null) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = tokens.divider,
                    modifier = Modifier.padding(horizontal = 14.dp),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    actions()
                }
            }
        }
    }
}

@Composable
private fun ThemeSwatchPreview(
    primaryColor: Color,
    backgroundColor: Color,
    bottomColor: Color,
    accentColor: Color,
) {
    val tokens = YueJingThemeTokens.extendedColors
    Column(
        modifier = Modifier
            .size(width = 48.dp, height = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(0.5.dp, tokens.divider, RoundedCornerShape(8.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(9.dp)
                .background(primaryColor),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(backgroundColor)
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(accentColor),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(bottomColor),
        )
    }
}

@Composable
private fun ColorDot(color: Color) {
    val tokens = YueJingThemeTokens.extendedColors
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
            .border(0.5.dp, tokens.divider, CircleShape),
    )
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount <= 0) return null
    return clip.getItemAt(0).coerceToText(context)?.toString()
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
