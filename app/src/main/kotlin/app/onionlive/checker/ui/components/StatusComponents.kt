package app.onionlive.checker.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.onionlive.checker.R
import app.onionlive.checker.domain.CheckStatus
import app.onionlive.checker.tor.TorConnectionState
import app.onionlive.checker.ui.theme.statusColors
import androidx.compose.foundation.isSystemInDarkTheme

/** Symbol und Text zum Status - Farbe allein ist nicht ausreichend. */
@Composable
fun statusVisuals(status: CheckStatus): Pair<ImageVector, Int> = when (status) {
    CheckStatus.ONLINE -> Icons.Filled.CheckCircle to R.string.status_online
    CheckStatus.REACHABLE -> Icons.Filled.Warning to R.string.status_reachable
    CheckStatus.OFFLINE -> Icons.Filled.LinkOff to R.string.status_offline
    CheckStatus.UNSTABLE -> Icons.Filled.Error to R.string.status_unstable
    CheckStatus.TIMEOUT -> Icons.Filled.HourglassEmpty to R.string.status_timeout
    CheckStatus.TOR_UNAVAILABLE -> Icons.Filled.Block to R.string.status_tor_unavailable
    CheckStatus.INVALID -> Icons.Filled.HelpOutline to R.string.status_invalid
    CheckStatus.UNKNOWN -> Icons.Filled.HelpOutline to R.string.status_unknown
}

/**
 * Statuszeile mit Symbol, Text und Farbe.
 *
 * Die Farbe wird zusaetzlich ueber `contentDescription` beschrieben - damit
 * bleibt die Information auch fuer Screenreader-Nutzende erhalten.
 */
@Composable
fun StatusChip(
    status: CheckStatus,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true,
) {
    val colors = statusColors(isSystemInDarkTheme())
    val (icon, labelRes) = statusVisuals(status)
    val text = stringResource(labelRes)
    val color by animateColorAsState(colors.of(status), label = "statusColor")

    Row(
        modifier = modifier.semantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = color)
        if (showLabel) {
            Spacer(Modifier.width(10.dp))
            Text(text = text, style = MaterialTheme.typography.titleMedium, color = color)
        }
    }
}

/**
 * Tor-Statusleiste am unteren Rand.
 *
 * Zeigt den echten Zustand inklusive Bootstrap-Fortschritt. Bei Fehlern wird
 * unterschaidlich, **warum** Tor nicht bereit ist.
 */
@Composable
fun TorStatusBar(
    state: TorConnectionState,
    modifier: Modifier = Modifier,
    /** Welche Tor-Quelle genutzt wird - fuer den Nutzer sichtbar. */
    source: app.onionlive.checker.tor.TorSource? = null,
    onStartClick: (() -> Unit)? = null,
) {
    val (icon, labelRes, progress) = when (state) {
        TorConnectionState.Idle -> Triple(Icons.Filled.PowerSettingsNew, R.string.tor_status_idle, null)
        TorConnectionState.Starting ->
            Triple(Icons.Filled.PowerSettingsNew, R.string.tor_status_booting, 0)

        is TorConnectionState.Bootstrapping ->
            Triple(Icons.Filled.PowerSettingsNew, R.string.tor_status_booting, state.percent)

        TorConnectionState.Ready -> Triple(Icons.Filled.CheckCircle, R.string.tor_status_ready, 100)
        is TorConnectionState.Failed -> when (state.reason) {
            app.onionlive.checker.tor.FailureReason.START_FAILED ->
                Triple(Icons.Filled.Error, R.string.tor_status_start_failed, null)

            app.onionlive.checker.tor.FailureReason.NETWORK_UNREACHABLE ->
                Triple(Icons.Filled.Error, R.string.tor_status_network, null)

            app.onionlive.checker.tor.FailureReason.BOOTSTRAP_TIMEOUT ->
                Triple(Icons.Filled.Error, R.string.tor_status_timeout, null)

            app.onionlive.checker.tor.FailureReason.DAEMON_CRASHED ->
                Triple(Icons.Filled.Error, R.string.tor_status_crashed, null)

            app.onionlive.checker.tor.FailureReason.BRIDGE_CONFIG ->
                Triple(Icons.Filled.Error, R.string.tor_status_bridge_config, null)

            app.onionlive.checker.tor.FailureReason.GUARD_CONFIG ->
                Triple(Icons.Filled.Error, R.string.tor_status_guard_config, null)

            app.onionlive.checker.tor.FailureReason.PT_MISSING ->
                Triple(Icons.Filled.Error, R.string.tor_status_pt_missing, null)
        }
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (progress != null && progress < 100) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(12.dp))
            } else {
                Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(12.dp))
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(labelRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (progress != null && progress in 1..<100) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.tor_progress, progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Die genutzte Quelle offenlegen: ein stiller Wechsel auf eine
                // Fremd-App waere unhinweisend.
                source?.let { used ->
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(
                            when (used) {
                                app.onionlive.checker.tor.TorSource.EMBEDDED -> R.string.tor_source_embedded
                                app.onionlive.checker.tor.TorSource.ORBOT -> R.string.tor_source_orbot
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (state is TorConnectionState.Failed && state.detail != null) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = state.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state is TorConnectionState.Failed && onStartClick != null) {
                androidx.compose.material3.TextButton(onClick = onStartClick) {
                    Text(stringResource(R.string.tor_start))
                }
            }
        }
    }
}

/** Kleiner farbiger Punkt, z. B. in Listen. */
@Composable
fun StatusDot(status: CheckStatus, modifier: Modifier = Modifier) {
    val colors = statusColors(isSystemInDarkTheme())
    val color: Color = colors.of(status)
    Box(
        modifier = modifier
            .size(10.dp)
            .background(color, CircleShape)
    )
}

/** Adresszeile im Monospace-Satz - Onion-Adressen sind keine Fliesstext. */
@Composable
fun MonospaceText(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
    )
}

/** Beschriftete Zeile fuer Detailangaben. */
@Composable
fun LabeledValue(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    monospace: Boolean = false,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (monospace) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            fontFamily = if (monospace) FontFamily.Monospace else null,
        )
    }
}