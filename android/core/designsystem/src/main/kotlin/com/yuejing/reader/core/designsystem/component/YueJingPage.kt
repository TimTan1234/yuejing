package com.yuejing.reader.core.designsystem.component

import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.R
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens

@Composable
fun YueJingSubPageScaffold(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(
        modifier.fillMaxSize().background(YueJingThemeTokens.extendedColors.pageBackground)
            .statusBarsPadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = YueJingSpacing.SubPageMaxWidth).fillMaxSize(), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YueJingTopBar(
    onBack: () -> Unit,
    title: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val tokens = YueJingThemeTokens.extendedColors
    TopAppBar(
        title = title,
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.yj_back))
            }
        },
        actions = actions,
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = tokens.topBarBackground,
            titleContentColor = tokens.onTopBarBackground,
            navigationIconContentColor = tokens.onTopBarBackground,
            actionIconContentColor = tokens.onTopBarBackground,
        ),
    )
}

@Composable
fun YueJingTopBar(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    YueJingTopBar(
        onBack = onBack,
        title = {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        actions = actions,
    )
}

@Composable
fun YueJingDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: Color = YueJingThemeTokens.extendedColors.cardSurface,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        dismissButton = dismissButton,
        title = title,
        text = text,
        shape = RoundedCornerShape(20.dp),
        containerColor = containerColor,
        tonalElevation = 0.dp,
    )
}
