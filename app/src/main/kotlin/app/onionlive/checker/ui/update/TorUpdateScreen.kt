package app.onionlive.checker.ui.update

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.onionlive.checker.BuildConfig
import app.onionlive.checker.R
import app.onionlive.checker.ui.components.LabeledValue
import app.onionlive.checker.update.ApkDownloader
import app.onionlive.checker.update.AppRelease
import app.onionlive.checker.update.CheckStep
import app.onionlive.checker.update.TorUpdateStatus
import app.onionlive.checker.update.TorVersion
import java.io.File

/** Ergebnis des Versuchs, den System-Installer zu oeffnen. */
sealed interface InstallRequest {
    data object Launched : InstallRequest

    /** Die Berechtigung "Unbekannte Apps installieren" fehlt; die Einstellungen wurden geoeffnet. */
    data object PermissionRequired : InstallRequest

    data class Failed(val detail: String) : InstallRequest
}

private sealed interface InstallMessage {
    data object Started : InstallMessage

    data object Permission : InstallMessage

    data class Failed(val detail: String) : InstallMessage
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorUpdateScreen(
    viewModel: UpdateViewModel,
    onBack: () -> Unit,
    onInstall: (File) -> InstallRequest,
    onOpenReleasePage: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    var installMessage by remember { mutableStateOf<InstallMessage?>(null) }

    LaunchedEffect(state.download is DownloadPhase.Prepared) {
        if (state.download !is DownloadPhase.Prepared) installMessage = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.update_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            VersionCard()

            Text(
                text = stringResource(
                    if (viewModel.selfUpdateSupported) {
                        R.string.update_idle_hint
                    } else {
                        R.string.update_debug_hint
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (state.checking) {
                CheckingCard(step = state.step)
            } else {
                StatusSection(
                    state = state,
                    selfUpdateSupported = viewModel.selfUpdateSupported,
                    onDownload = viewModel::download,
                    onRetry = viewModel::download,
                    onResetDownload = viewModel::resetDownload,
                    onInstall = { file ->
                        when (val result = onInstall(file)) {
                            InstallRequest.Launched -> installMessage = InstallMessage.Started
                            InstallRequest.PermissionRequired -> installMessage = InstallMessage.Permission
                            is InstallRequest.Failed -> installMessage = InstallMessage.Failed(result.detail)
                        }
                    },
                )
            }

            installMessage?.let { InstallMessageText(it) }

            Button(
                onClick = viewModel::check,
                enabled = !state.busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(26.dp),
            ) {
                if (state.checking) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_tor_update),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(
                        if (state.hasResult) R.string.update_recheck_action
                        else R.string.update_check_action,
                    ),
                )
            }

            TextButton(
                onClick = onOpenReleasePage,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.update_release_page))
            }

            Text(
                text = stringResource(
                    if (state.checking) R.string.update_open_release_hint
                    else R.string.update_note_security,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(32.dp))
        }
    }

}

@Composable
private fun VersionCard() {
    val installedTor = remember { TorVersion.parse(BuildConfig.TOR_VERSION) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LabeledValue(
                label = stringResource(R.string.update_installed),
                value = installedTor?.toString() ?: stringResource(R.string.update_unknown),
                monospace = true,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            LabeledValue(
                label = stringResource(R.string.update_app_version),
                value = BuildConfig.VERSION_NAME,
                monospace = true,
            )
        }
    }
}

@Composable
private fun CheckingCard(step: CheckStep?) {
    val label = when (step) {
        CheckStep.STARTING_TOR -> R.string.update_checking_tor
        CheckStep.ANDROID_TOR -> R.string.update_checking_android
        CheckStep.OFFICIAL_TOR -> R.string.update_checking_official
        CheckStep.APP_RELEASE -> R.string.update_checking_app
        null -> R.string.update_checking_android
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(14.dp))
            Text(text = stringResource(label), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun StatusSection(
    state: UpdateUiState,
    selfUpdateSupported: Boolean,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onResetDownload: () -> Unit,
    onInstall: (File) -> Unit,
) {
    when (val status = state.status) {
        TorUpdateStatus.Idle -> Unit

        is TorUpdateStatus.UpToDate -> StatusCard(
            container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer,
            icon = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
            title = stringResource(R.string.update_up_to_date_title),
            body = stringResource(R.string.update_up_to_date_text),
        ) {
            LabeledValue(
                label = stringResource(R.string.update_installed),
                value = status.installed.toString(),
                monospace = true,
            )
            status.official?.let {
                LabeledValue(
                    label = stringResource(R.string.update_official),
                    value = it.toString(),
                    monospace = true,
                )
            }
        }

        is TorUpdateStatus.WaitingForApp -> StatusCard(
            container = MaterialTheme.colorScheme.tertiaryContainer,
            content = MaterialTheme.colorScheme.onTertiaryContainer,
            icon = { Icon(Icons.Filled.Info, contentDescription = null) },
            title = stringResource(R.string.update_waiting_title),
            body = stringResource(
                R.string.update_waiting_text,
                status.latest.toString(),
            ),
        ) {
            LabeledValue(
                label = stringResource(R.string.update_installed),
                value = status.installed.toString(),
                monospace = true,
            )
            LabeledValue(
                label = stringResource(R.string.update_latest_android),
                value = status.latest.toString(),
                monospace = true,
            )
            status.official?.let {
                LabeledValue(
                    label = stringResource(R.string.update_official),
                    value = it.toString(),
                    monospace = true,
                )
            }
        }

        is TorUpdateStatus.UpdateAvailable -> UpdateAvailableCard(
            status = status,
            state = state,
            selfUpdateSupported = selfUpdateSupported,
            onDownload = onDownload,
            onRetry = onRetry,
            onResetDownload = onResetDownload,
            onInstall = onInstall,
        )

        is TorUpdateStatus.Failed -> StatusCard(
            container = MaterialTheme.colorScheme.errorContainer,
            content = MaterialTheme.colorScheme.onErrorContainer,
            icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
            title = stringResource(R.string.update_failed_title),
            body = failureText(status),
        ) {
            status.detail?.let { detail ->
                LabeledValue(
                    label = stringResource(R.string.field_detail),
                    value = detail,
                    monospace = true,
                )
            }
        }
    }
}

@Composable
private fun UpdateAvailableCard(
    status: TorUpdateStatus.UpdateAvailable,
    state: UpdateUiState,
    selfUpdateSupported: Boolean,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onResetDownload: () -> Unit,
    onInstall: (File) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_tor_update),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.update_available_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            Text(
                text = stringResource(
                    R.string.update_available_text,
                    status.latest.toString(),
                    status.installed.toString(),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            Text(
                text = stringResource(R.string.update_new_app, status.release.versionName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            status.official?.let {
                Text(
                    text = stringResource(R.string.update_official_line, it.toString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            DownloadSection(
                release = status.release,
                installedTor = status.installed,
                state = state,
                selfUpdateSupported = selfUpdateSupported,
                onDownload = onDownload,
                onRetry = onRetry,
                onResetDownload = onResetDownload,
                onInstall = onInstall,
            )
        }
    }
}

@Composable
private fun DownloadSection(
    release: AppRelease,
    installedTor: TorVersion,
    state: UpdateUiState,
    selfUpdateSupported: Boolean,
    onDownload: () -> Unit,
    onRetry: () -> Unit,
    onResetDownload: () -> Unit,
    onInstall: (File) -> Unit,
) {
    val context = LocalContext.current

    when (val download = state.download) {
        DownloadPhase.None -> {
            if (selfUpdateSupported) {
                Button(
                    onClick = onDownload,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.update_download_action))
                }
            } else {
                Text(
                    text = stringResource(R.string.update_debug_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }

        is DownloadPhase.Running -> {
            val total = download.totalBytes ?: release.sizeBytes
            LinearProgressIndicator(
                progress = {
                    if (total == null || total <= 0L) 0f
                    else (download.bytesRead.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (total != null && total > 0L) {
                    stringResource(
                        R.string.update_downloading_progress,
                        Formatter.formatShortFileSize(context, download.bytesRead),
                        Formatter.formatShortFileSize(context, total),
                    )
                } else {
                    stringResource(
                        R.string.update_progress_unknown,
                        Formatter.formatShortFileSize(context, download.bytesRead),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = stringResource(R.string.update_downloading),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }

        is DownloadPhase.Prepared -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.update_verified_cert),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            Text(
                text = download.apk.torVersion?.let {
                    stringResource(
                        R.string.update_ready_text,
                        download.appVersion,
                        it.toString(),
                    )
                } ?: stringResource(R.string.update_ready_text_unknown_tor, download.appVersion),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )

            val apkTor = download.apk.torVersion
            if (apkTor != null && apkTor <= installedTor) {
                Text(
                    text = stringResource(R.string.update_tor_not_newer, apkTor.toString()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = { onInstall(download.apk.file) },
                enabled = selfUpdateSupported,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.update_install_action))
            }

            TextButton(
                onClick = onResetDownload,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.update_download_again))
            }
        }

        is DownloadPhase.Failed -> {
            Text(
                text = when (download.reason) {
                    ApkDownloader.Reason.VERIFY -> stringResource(
                        R.string.update_verify_failed,
                        download.detail ?: stringResource(R.string.update_failed_verify, ""),
                    )

                    ApkDownloader.Reason.TOR_UNAVAILABLE -> stringResource(R.string.update_failed_tor, "TOR_UNAVAILABLE")

                    else -> stringResource(
                        R.string.update_download_failed,
                        download.detail ?: stringResource(R.string.update_check_failed_generic),
                    )
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )

            Button(
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.update_download_again))
            }
        }
    }
}

@Composable
private fun InstallMessageText(message: InstallMessage) {
    val text = when (message) {
        InstallMessage.Started -> stringResource(R.string.update_install_started)
        InstallMessage.Permission -> stringResource(R.string.update_install_permission)
        is InstallMessage.Failed -> stringResource(R.string.update_install_failed, message.detail)
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = if (message is InstallMessage.Failed) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.primary
        },
    )
}

@Composable
private fun failureText(status: TorUpdateStatus.Failed): String = when (status.reason) {
    TorUpdateStatus.Failure.TOR_UNAVAILABLE -> stringResource(
        R.string.update_failed_tor,
        status.detail ?: "TOR_UNAVAILABLE",
    )

    TorUpdateStatus.Failure.NETWORK -> stringResource(R.string.update_failed_network)
    TorUpdateStatus.Failure.METADATA -> stringResource(R.string.update_failed_metadata)
    TorUpdateStatus.Failure.INTERNAL -> stringResource(R.string.update_check_failed_generic)
}

@Composable
private fun StatusCard(
    container: Color,
    content: Color,
    icon: @Composable () -> Unit,
    title: String,
    body: String,
    details: @Composable () -> Unit = {},
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(
                    LocalContentColor provides content,
                    content = icon,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = content,
                )
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodyMedium,
                color = content,
            )
            CompositionLocalProvider(
                LocalContentColor provides content,
                content = details,
            )
        }
    }
}
