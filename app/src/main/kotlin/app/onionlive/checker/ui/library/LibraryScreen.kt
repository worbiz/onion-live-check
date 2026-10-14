package app.onionlive.checker.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.onionlive.checker.R
import app.onionlive.checker.data.library.EncryptedLibraryStore
import app.onionlive.checker.data.library.EncryptedLibraryStore.Reason
import app.onionlive.checker.data.library.LibraryEntry
import app.onionlive.checker.data.library.LibraryRepository
import app.onionlive.checker.data.library.LibraryState
import app.onionlive.checker.ui.components.LabeledValue
import app.onionlive.checker.ui.components.MonospaceText
import app.onionlive.checker.ui.components.StatusDot
import app.onionlive.checker.ui.components.StatusChip
import app.onionlive.checker.ui.components.TorStatusBar
import app.onionlive.checker.tor.TorConnectionState
import java.text.DateFormat
import java.util.Date

/**
 * Bibliothek: gespeicherte Hidden Services mit ihrem Status.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    torState: TorConnectionState,
    torSource: app.onionlive.checker.tor.TorSource? = null,
    onBack: () -> Unit,
    onOpenDetail: (LibraryEntry) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var loeschenOffen by remember { mutableStateOf<LibraryEntry?>(null) }
    var allesLoeschenOffen by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.library_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semanticsLabel(stringResource(R.string.settings_title)),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                    IconButton(
                        onClick = viewModel::recheckAll,
                        enabled = state.visibleEntries.isNotEmpty() &&
                            state.recheckProgress?.isRunning != true,
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_recheck_all))
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = state.filter,
                    onValueChange = viewModel::onFilterChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    placeholder = { Text(stringResource(R.string.library_filter_hint)) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                )

                state.recheckProgress?.let { fortschritt ->
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        LinearProgressIndicator(
                            progress = {
                                if (fortschritt.total == 0) 0f
                                else fortschritt.done.toFloat() / fortschritt.total
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = pluralStringResource(
                                R.plurals.library_recheck_progress,
                                fortschritt.done,
                                fortschritt.done,
                                fortschritt.total,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Box(Modifier.weight(1f)) {
                    when (val libState = state.state) {
                        LibraryState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                            CircularProgressIndicator()
                        }

                        is LibraryState.Unreadable -> UnreadableNotice(
                            reason = libState.reason,
                            onReload = viewModel::reload,
                            onDeleteAll = { allesLoeschenOffen = true },
                        )

                        is LibraryState.Ready -> if (libState.entries.isEmpty()) {
                            EmptyNotice(hasFilter = state.filter.isNotBlank())
                        } else {
                            LibraryList(
                                entries = state.visibleEntries,
                                onClick = onOpenDetail,
                                onDelete = { loeschenOffen = it },
                            )
                        }
                    }
                }
            }

            TorStatusBar(
                state = torState,
                source = torSource,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }

    loeschenOffen?.let { eintrag ->
        AlertDialog(
            onDismissRequest = { loeschenOffen = null },
            title = { Text(stringResource(R.string.library_delete_title)) },
            text = { Text(stringResource(R.string.library_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.remove(eintrag.address)
                    loeschenOffen = null
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { loeschenOffen = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (allesLoeschenOffen) {
        AlertDialog(
            onDismissRequest = { allesLoeschenOffen = false },
            title = { Text(stringResource(R.string.library_clear_title)) },
            text = { Text(stringResource(R.string.library_clear_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearAll()
                    allesLoeschenOffen = false
                }) { Text(stringResource(R.string.action_delete_all)) }
            },
            dismissButton = {
                TextButton(onClick = { allesLoeschenOffen = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

@Composable
private fun LibraryList(
    entries: List<LibraryEntry>,
    onClick: (LibraryEntry) -> Unit,
    onDelete: (LibraryEntry) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it.address }) { eintrag ->
            LibraryRow(
                entry = eintrag,
                onClick = { onClick(eintrag) },
                onDelete = { onDelete(eintrag) },
            )
        }
    }
}

@Composable
private fun LibraryRow(
    entry: LibraryEntry,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(status = LibraryRepository.statusOf(entry))

            Spacer(Modifier.width(12.dp))

            Column(Modifier.weight(1f)) {
                MonospaceText(entry.address, maxLines = 1)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (entry.isNeverChecked) {
                        stringResource(R.string.library_never_checked)
                    } else {
                        stringResource(
                            R.string.library_last_checked,
                            formatTimestamp(entry.lastCheckedAt),
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyNotice(hasFilter: Boolean) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Text(
                text = stringResource(
                    if (hasFilter) R.string.library_empty_filtered else R.string.library_empty,
                ),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.library_empty_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Hinweis, wenn die Bibliothek nicht lesbar ist.
 *
 * Wichtig: Es wird **nichts automatisch geloescht**. Die Entscheidung liegt
 * beim Nutzer - sonst koennte ein Schluesselverlust (z. B. nach dem
 * Zuruecksetzen des Geraeteschlosses) stillschweigend Daten vernichten.
 */
@Composable
private fun UnreadableNotice(
    reason: Reason,
    onReload: () -> Unit,
    onDeleteAll: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Card(
            modifier = Modifier.padding(24.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
            ),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.library_unreadable_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = stringResource(
                        when (reason) {
                            Reason.WRONG_KEY -> R.string.library_wrong_key
                            Reason.DAMAGED -> R.string.library_damaged
                            Reason.TRUNCATED -> R.string.library_truncated
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onReload) {
                        Text(stringResource(R.string.action_retry))
                    }
                    TextButton(onClick = onDeleteAll) {
                        Text(
                            text = stringResource(R.string.action_delete_all),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.semanticsLabel(label: String): Modifier =
    this.semantics { contentDescription = label }

private fun formatTimestamp(epochMs: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epochMs))
