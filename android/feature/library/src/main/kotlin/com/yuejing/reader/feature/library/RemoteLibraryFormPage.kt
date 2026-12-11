package com.yuejing.reader.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens
import com.yuejing.reader.core.model.RemoteProtocol
import com.yuejing.reader.core.remote.CertificateInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RemoteLibraryFormPage(
    state: RemoteFormState,
    onBack: () -> Unit,
    onProtocolChange: (RemoteProtocol) -> Unit,
    onUrlChange: (String) -> Unit,
    onNameChange: (String) -> Unit,
    onUsernameChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onTestAndSave: () -> Unit,
    onDismissCertPrompt: () -> Unit,
    onTrustCertAndRetry: () -> Unit,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val isEditing = state.editingId != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(
                        if (isEditing) R.string.library_form_edit_title else R.string.library_form_add_title,
                    ),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.library_back),
                    )
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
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
            // 协议分段按钮
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.library_form_protocol),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val protocols = listOf(RemoteProtocol.WEBDAV, RemoteProtocol.OPDS)
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    protocols.forEachIndexed { idx, proto ->
                        SegmentedButton(
                            selected = state.protocol == proto,
                            onClick = { onProtocolChange(proto) },
                            enabled = !state.isTesting,
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = protocols.size),
                            label = {
                                Text(
                                    text = stringResource(
                                        if (proto == RemoteProtocol.WEBDAV) {
                                            R.string.library_remote_protocol_webdav
                                        } else {
                                            R.string.library_remote_protocol_opds
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            // 地址
            OutlinedTextField(
                value = state.baseUrl,
                onValueChange = onUrlChange,
                enabled = !state.isTesting,
                singleLine = true,
                label = { Text(stringResource(R.string.library_form_url)) },
                placeholder = {
                    Text(
                        text = stringResource(
                            if (state.protocol == RemoteProtocol.WEBDAV) {
                                R.string.library_form_url_hint_webdav
                            } else {
                                R.string.library_form_url_hint_opds
                            },
                        ),
                    )
                },
                isError = state.urlError != null,
                supportingText = state.urlError?.let { err -> { Text(err) } },
                modifier = Modifier.fillMaxWidth(),
            )

            // 名称（选填）
            OutlinedTextField(
                value = state.name,
                onValueChange = onNameChange,
                enabled = !state.isTesting,
                singleLine = true,
                label = { Text(stringResource(R.string.library_form_name)) },
                placeholder = { Text(stringResource(R.string.library_form_name_hint)) },
                modifier = Modifier.fillMaxWidth(),
            )

            // 用户名
            OutlinedTextField(
                value = state.username,
                onValueChange = onUsernameChange,
                enabled = !state.isTesting,
                singleLine = true,
                label = { Text(stringResource(R.string.library_form_username)) },
                modifier = Modifier.fillMaxWidth(),
            )

            // 密码（带显示切换）
            OutlinedTextField(
                value = state.password,
                onValueChange = onPasswordChange,
                enabled = !state.isTesting,
                singleLine = true,
                label = { Text(stringResource(R.string.library_form_password)) },
                placeholder = if (isEditing && state.hasExistingPassword) {
                    { Text(stringResource(R.string.library_form_password_keep_hint)) }
                } else {
                    null
                },
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    TextButton(onClick = { passwordVisible = !passwordVisible }) {
                        Text(
                            text = stringResource(
                                if (passwordVisible) {
                                    R.string.library_form_hide_password
                                } else {
                                    R.string.library_form_show_password
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                },
                isError = state.passwordError != null,
                supportingText = when {
                    state.passwordError != null -> {
                        { Text(state.passwordError) }
                    }
                    isEditing && state.hasExistingPassword -> {
                        { Text(stringResource(R.string.library_form_password_clear_tip)) }
                    }
                    else -> null
                },
                modifier = Modifier.fillMaxWidth(),
            )

            // 通用错误提示
            state.generalError?.let { err ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                enabled = !state.isTesting && state.baseUrl.isNotBlank() && state.urlError == null,
                onClick = onTestAndSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.library_form_testing))
                } else {
                    Text(text = stringResource(R.string.library_form_test_and_save))
                }
            }
        }
    }

    state.certPrompt?.let { prompt ->
        CertificateTrustDialog(
            prompt = prompt,
            onDismiss = onDismissCertPrompt,
            onTrust = onTrustCertAndRetry,
        )
    }
}

/**
 * 证书信任 / 证书变更警告对话框（表单测试与浏览页共用）。
 */
@Composable
internal fun CertificateTrustDialog(
    prompt: CertificatePrompt,
    onDismiss: () -> Unit,
    onTrust: () -> Unit,
) {
    val cert = prompt.certificate
    val formattedFingerprint = remember(cert.sha256) { formatSha256Fingerprint(cert.sha256) }
    val validityText = remember(cert.notBefore, cert.notAfter) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        "${fmt.format(Date(cert.notBefore))} ~ ${fmt.format(Date(cert.notAfter))}"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                text = stringResource(
                    if (prompt.isChanged) R.string.library_cert_changed_title else R.string.library_cert_untrusted_title,
                ),
                color = if (prompt.isChanged) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (prompt.isChanged) {
                    Text(
                        text = stringResource(R.string.library_cert_changed_warning),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                CertInfoField(
                    label = stringResource(R.string.library_cert_sha256),
                    value = formattedFingerprint,
                    monospace = true,
                )
                CertInfoField(
                    label = stringResource(R.string.library_cert_subject),
                    value = cert.subject,
                )
                CertInfoField(
                    label = stringResource(R.string.library_cert_issuer),
                    value = cert.issuer,
                )
                CertInfoField(
                    label = stringResource(R.string.library_cert_validity),
                    value = validityText,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onTrust) {
                Text(
                    text = stringResource(
                        if (prompt.isChanged) R.string.library_cert_trust_anyway else R.string.library_cert_trust_continue,
                    ),
                    color = if (prompt.isChanged) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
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

@Composable
private fun CertInfoField(
    label: String,
    value: String,
    monospace: Boolean = false,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (monospace) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * 将 64 位十六进制 SHA-256 格式化为：每两位大写加冒号，分 4 行（每行 8 字节）。
 */
internal fun formatSha256Fingerprint(rawHex: String): String {
    val clean = rawHex.replace(":", "").replace(" ", "").uppercase(Locale.US)
    val pairs = clean.chunked(2)
    return pairs.chunked(8).joinToString("\n") { line -> line.joinToString(":") }
}
