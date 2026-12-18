package com.yuejing.reader.feature.library.telegram

import com.yuejing.reader.core.designsystem.component.LocalPageActive
import android.app.Activity
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yuejing.reader.core.data.telegram.TelegramProblem
import com.yuejing.reader.core.data.telegram.TelegramStep
import com.yuejing.reader.core.designsystem.component.YueJingDialog
import com.yuejing.reader.core.designsystem.component.YueJingLoadingState
import com.yuejing.reader.core.designsystem.component.YueJingSubPageScaffold
import com.yuejing.reader.core.designsystem.component.YueJingTopBar
import com.yuejing.reader.core.designsystem.component.pageChangeMotion
import com.yuejing.reader.core.designsystem.component.YueJingPageTransition
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.feature.library.R

@Composable
internal fun TelegramPage(
    onBack: () -> Unit,
    onReadBook: (String) -> Unit,
    page: TelegramController = hiltViewModel<TelegramViewModel>().page,
) {
    val ui by page.state.collectAsStateWithLifecycle()
    val step = ui.connection.step
    val channels = ui.connection.channels
    val connected = step == TelegramStep.READY
    var manage by remember(step, channels.isEmpty()) { mutableStateOf(false) }
    var logout by remember(step) { mutableStateOf(false) }
    val configuring = connected && manage
    val keyboard = LocalSoftwareKeyboardController.current
    val back: () -> Unit = {
        keyboard?.hide()
        if (manage) manage = false else onBack()
    }
    BackHandler(enabled = LocalPageActive.current, onBack = back)
    DisposableEffect(page) { onDispose { page.leave() } }
    val uriHandler = LocalUriHandler.current
    LaunchedEffect(ui.postLink) {
        ui.postLink?.let { page.postOpened(runCatching { uriHandler.openUri(it) }.isSuccess) }
    }

    YueJingSubPageScaffold(Modifier.imePadding()) {
        YueJingTopBar(
            title = stringResource(if (configuring) R.string.telegram_channels else R.string.telegram_title),
            onBack = back,
        ) {
            when {
                connected && !configuring && channels.isNotEmpty() -> TextButton(
                    onClick = { keyboard?.hide(); manage = true }, enabled = !ui.busy,
                ) { Text(stringResource(R.string.telegram_channel_count, channels.size)) }
                step !in setOf(TelegramStep.SETUP, TelegramStep.CLOSING, TelegramStep.CONNECTING) ->
                    TextButton(onClick = { logout = true }, enabled = !ui.busy) {
                        Text(stringResource(if (connected) R.string.telegram_logout else R.string.telegram_reset))
                    }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = YueJingThemeTokens.extendedColors.divider)
        Column(Modifier.fillMaxSize().pageChangeMotion(step)) {
            if (ui.busy && ui.operation != Operation.DOWNLOAD) LinearProgressIndicator(Modifier.fillMaxWidth())
            val problem = ui.problem ?: ui.connection.problem
            if (problem != null && ui.botDetail == null) {
                Text(
                    stringResource(problem.label()), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
                )
            }
            if (connected) {
                YueJingPageTransition(configuring, depth = { if (it) 1 else 0 }) { channelsOpen ->
                    if (channelsOpen) TelegramChannels(ui, page) else TelegramSearch(ui, page, onReadBook) {
                        keyboard?.hide()
                        manage = true
                    }
                }
            } else {
                key(step) { TelegramLogin(ui, page) }
            }
        }
    }
    if (logout) {
        YueJingDialog(
            onDismissRequest = { logout = false },
            text = { Text(stringResource(R.string.telegram_logout_prompt)) },
            confirmButton = {
                TextButton(onClick = { logout = false; page.logout() }) { Text(stringResource(R.string.telegram_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { logout = false }) { Text(stringResource(R.string.telegram_cancel)) }
            },
        )
    }
}

@Composable
private fun TelegramLogin(ui: TelegramUiState, page: TelegramController) {
    val step = ui.connection.step
    val keyboard = LocalSoftwareKeyboardController.current
    val uriHandler = LocalUriHandler.current
    val setup = step == TelegramStep.SETUP
    // Secrets are neither ViewModel fields nor rememberSaveable values.
    var id by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    SecureInputWindow()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when (step) {
            TelegramStep.CONNECTING, TelegramStep.CLOSING -> {
                YueJingLoadingState(message = stringResource(
                    if (step == TelegramStep.CONNECTING) R.string.telegram_connecting else R.string.telegram_closing,
                ))
                return@Column
            }
            TelegramStep.UNSUPPORTED -> {
                Text(stringResource(R.string.telegram_unsupported))
                return@Column
            }
            TelegramStep.FAILED -> {
                Button(onClick = page::open, enabled = !ui.busy) { Text(stringResource(R.string.telegram_retry)) }
                return@Column
            }
            else -> Unit
        }
        Text(stringResource(R.string.telegram_config_title), style = MaterialTheme.typography.headlineSmall)
        if (setup) {
            Text(stringResource(R.string.telegram_disclosure), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.telegram_config_info), style = MaterialTheme.typography.bodyMedium)
            OutlinedTextField(
                value = id, onValueChange = { id = it.take(10) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.telegram_api_id)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), enabled = !ui.busy,
            )
        } else if (step == TelegramStep.PHONE) {
            Text(stringResource(R.string.telegram_phone_hint), style = MaterialTheme.typography.bodyMedium)
        }
        val label = when (step) {
            TelegramStep.SETUP -> R.string.telegram_api_hash
            TelegramStep.PHONE -> R.string.telegram_phone
            TelegramStep.EMAIL -> R.string.telegram_email
            TelegramStep.EMAIL_CODE -> R.string.telegram_email_code
            TelegramStep.PASSWORD -> R.string.telegram_password
            else -> R.string.telegram_code
        }
        val inputType = when (step) {
            TelegramStep.PHONE -> KeyboardType.Phone
            TelegramStep.EMAIL -> KeyboardType.Email
            else -> KeyboardType.Password
        }
        OutlinedTextField(
            value = value, onValueChange = { value = it.take(512) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !ui.busy,
            label = { Text(stringResource(label)) },
            keyboardOptions = KeyboardOptions(keyboardType = inputType),
            visualTransformation = if (inputType == KeyboardType.Password) PasswordVisualTransformation()
                else VisualTransformation.None,
        )
        Button(
            modifier = Modifier.fillMaxWidth(), enabled = !ui.busy && value.isNotEmpty() && (!setup || id.isNotBlank()),
            onClick = {
                keyboard?.hide()
                if (setup) page.configure(id, value) else page.submit(step, value)
                value = ""
            },
        ) { Text(stringResource(R.string.telegram_next)) }
        if (setup) {
            TextButton(onClick = {
                if (runCatching { uriHandler.openUri("https://my.telegram.org/apps") }.isFailure) page.postOpened(false)
            }) { Text(stringResource(R.string.telegram_get_params)) }
        }
    }
}

/** Protect authentication and private invite input, restoring the host's previous flag. */
@Composable
internal fun SecureInputWindow() {
    val context = LocalContext.current
    DisposableEffect(context) {
        val window = generateSequence(context) { (it as? ContextWrapper)?.baseContext }
            .filterIsInstance<Activity>().firstOrNull()?.window
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        val alreadySet = window != null && window.attributes.flags and secure != 0
        if (!alreadySet) window?.addFlags(secure)
        onDispose { if (!alreadySet) window?.clearFlags(secure) }
    }
}

internal fun TelegramProblem.label(): Int = when (this) {
    TelegramProblem.CONFIGURATION -> R.string.telegram_error_config
    TelegramProblem.UNAVAILABLE -> R.string.telegram_error_unavailable
    TelegramProblem.TIMEOUT -> R.string.telegram_error_timeout
    TelegramProblem.RATE_LIMIT -> R.string.telegram_error_limit
    TelegramProblem.INVALID_PHONE -> R.string.telegram_error_phone
    TelegramProblem.INVALID_CODE -> R.string.telegram_error_code
    TelegramProblem.CODE_EXPIRED -> R.string.telegram_error_expired
    TelegramProblem.INVALID_PASSWORD -> R.string.telegram_error_password
    TelegramProblem.INVALID_EMAIL -> R.string.telegram_error_email
    TelegramProblem.AUTH_REQUIRED -> R.string.telegram_error_auth
    TelegramProblem.INVALID_CHANNEL -> R.string.telegram_error_channel
    TelegramProblem.JOIN_FIRST -> R.string.telegram_error_join
    TelegramProblem.TOO_MANY_CHANNELS -> R.string.telegram_error_max_channels
    TelegramProblem.NO_ACCESS -> R.string.telegram_error_access
    TelegramProblem.PROTECTED -> R.string.telegram_error_protected
    TelegramProblem.CHANGED -> R.string.telegram_error_changed
    TelegramProblem.INVALID_FILE -> R.string.telegram_error_file
    TelegramProblem.STORAGE -> R.string.telegram_error_storage
    TelegramProblem.DOWNLOAD -> R.string.telegram_error_download
    TelegramProblem.IMPORT -> R.string.telegram_error_import
    TelegramProblem.REQUEST -> R.string.telegram_error_request
    TelegramProblem.BOT_UNAVAILABLE -> R.string.telegram_error_bot_unavailable
    TelegramProblem.BOT_QUERY -> R.string.telegram_error_bot_query
    TelegramProblem.BOT_RESPONSE -> R.string.telegram_error_bot_response
    TelegramProblem.BOT_TIMEOUT -> R.string.telegram_error_bot_timeout
    TelegramProblem.BOT_DOWNLOAD -> R.string.telegram_error_bot_download
}
