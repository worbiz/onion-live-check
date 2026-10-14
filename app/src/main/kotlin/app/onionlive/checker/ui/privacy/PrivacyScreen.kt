package app.onionlive.checker.ui.privacy

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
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

/**
 * Datenschutzerklaerung in der App.
 *
 * Bewusst im Produkt statt nur im Repository: Ein Nutzer, der die App
 * installiert, muss die Zusage lesen koennen, ohne den Quellcode zu
 * vertrauen - das Repository ist eine Massnahme, die Anzeige die Pflicht.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.privacy_title)) },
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
            Spacer(Modifier.height(12.dp))

            Paragraph(stringResource(R.string.privacy_intro))

            Heading(stringResource(R.string.privacy_permissions_title))
            Paragraph(stringResource(R.string.privacy_permissions))

            Heading(stringResource(R.string.privacy_network_title))
            Paragraph(stringResource(R.string.privacy_network))

            Heading(stringResource(R.string.privacy_storage_title))
            Paragraph(stringResource(R.string.privacy_storage))

            Heading(stringResource(R.string.privacy_tor_title))
            Paragraph(stringResource(R.string.privacy_tor))

            Heading(stringResource(R.string.privacy_not_title))
            Paragraph(stringResource(R.string.privacy_not))

            Spacer(Modifier.height(48.dp))
        }
    }
}

@Composable
private fun Heading(text: String) {
    Spacer(Modifier.height(20.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Paragraph(text: String) {
    Spacer(Modifier.height(8.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}
