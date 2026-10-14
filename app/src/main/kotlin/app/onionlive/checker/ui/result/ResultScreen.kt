package app.onionlive.checker.ui.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.onionlive.checker.R
import app.onionlive.checker.probe.ProbeOutcome
import app.onionlive.checker.ui.components.LabeledValue
import app.onionlive.checker.ui.components.MonospaceText
import app.onionlive.checker.ui.components.StatusChip

/**
 * Detailansicht einer Pruefung: alle erhobenen Metadaten, uebersichtlich
 * gruppiert. Zeigt bewusst **keinen** Seiteninhalt - das bleibt lokal und
 * wuerde sonst den Grundsatz "keine Nutzerdaten ausserhalb des Geraets"
 * aufweichen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    outcome: ProbeOutcome,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.details_title)) },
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
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(16.dp))

            Column(Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatusChip(status = outcome.status)
                        MonospaceText(outcome.address?.host ?: outcome.rawInput, maxLines = 3)
                    }
                }

                Spacer(Modifier.height(20.dp))

                DetailSection(stringResource(R.string.section_connection)) {
                    outcome.address?.let {
                        LabeledValue(stringResource(R.string.field_host), it.host, monospace = true)
                        LabeledValue(
                            stringResource(R.string.field_fingerprint),
                            it.fingerprint,
                            monospace = true,
                        )
                        LabeledValue(
                            stringResource(R.string.field_public_key),
                            it.publicKeyBase32,
                            monospace = true,
                        )
                    }
                    LabeledValue(
                        stringResource(R.string.field_latency),
                        stringResource(R.string.value_ms, outcome.elapsedMs),
                        monospace = true,
                    )
                    LabeledValue(
                        stringResource(R.string.field_attempts),
                        outcome.attempts.toString(),
                        monospace = true,
                    )
                }

                Spacer(Modifier.height(16.dp))

                DetailSection(stringResource(R.string.section_http)) {
                    outcome.httpStatus?.let {
                        LabeledValue(stringResource(R.string.field_http_status), it.toString(), monospace = true)
                    } ?: LabeledValue(
                        stringResource(R.string.field_http_status),
                        stringResource(R.string.value_none),
                        monospace = true,
                    )
                    LabeledValue(
                        stringResource(R.string.field_title),
                        outcome.title ?: stringResource(R.string.value_none),
                    )
                    outcome.serverHeader?.let {
                        LabeledValue(stringResource(R.string.field_server), it, monospace = true)
                    }
                    outcome.contentType?.let {
                        LabeledValue(stringResource(R.string.field_content_type), it, monospace = true)
                    }
                    outcome.location?.let {
                        LabeledValue(stringResource(R.string.field_location), it, monospace = true)
                    }
                }

                if (outcome.tlsProtocol != null || outcome.tlsSubject != null) {
                    Spacer(Modifier.height(16.dp))
                    DetailSection(stringResource(R.string.section_tls)) {
                        outcome.tlsProtocol?.let {
                            LabeledValue(stringResource(R.string.field_tls_protocol), it, monospace = true)
                        }
                        outcome.tlsCipher?.let {
                            LabeledValue(stringResource(R.string.field_tls_cipher), it, monospace = true)
                        }
                        outcome.tlsSubject?.let {
                            LabeledValue(stringResource(R.string.field_tls_subject), it)
                        }
                        outcome.tlsIssuer?.let {
                            LabeledValue(stringResource(R.string.field_tls_issuer), it)
                        }
                        outcome.tlsNotAfter?.let {
                            LabeledValue(stringResource(R.string.field_tls_valid_until), it)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                DetailSection(stringResource(R.string.section_notes)) {
                    if (outcome.externalRedirect) {
                        LabeledValue(
                            stringResource(R.string.field_redirect),
                            stringResource(R.string.notice_external_redirect),
                        )
                    }
                    outcome.detail?.let {
                        LabeledValue(stringResource(R.string.field_detail), it, monospace = true)
                    }
                    Text(
                        text = stringResource(R.string.details_no_content),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun DetailSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = title, style = MaterialTheme.typography.titleMedium)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            content()
        }
    }
}
