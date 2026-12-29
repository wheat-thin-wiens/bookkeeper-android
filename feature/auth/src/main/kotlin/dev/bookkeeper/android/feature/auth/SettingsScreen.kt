package dev.bookkeeper.android.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bookkeeper.android.core.storage.PdfLayoutMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: AuthViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.settingsState.collectAsStateWithLifecycle()
    val localNetworkPermission = rememberLocalNetworkPermissionState()

    LaunchedEffect(Unit) {
        viewModel.refreshStorageStats()
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = { TopAppBar(title = { Text("Settings") }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Account", style = MaterialTheme.typography.titleMedium)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Server: ${state.session.serverUrl}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Signed in as: ${state.session.username} (${state.session.userRole})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                ) {
                    Text("Local network access", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (localNetworkPermission.isGranted) {
                            "Allowed for servers on your home network"
                        } else {
                            "Required to reach servers on your home Wi-Fi or LAN"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (localNetworkPermission.isGranted) {
                    Text(
                        text = "Allowed",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    OutlinedButton(
                        onClick = {
                            if (localNetworkPermission.isPermanentlyDenied) {
                                localNetworkPermission.openSettings()
                            } else {
                                localNetworkPermission.requestPermission()
                            }
                        },
                    ) {
                        Text(if (localNetworkPermission.isPermanentlyDenied) "Settings" else "Allow")
                    }
                }
            }

            HorizontalDivider()

            Text("PDF Reader Defaults", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.readerPreferences.pdfLayoutMode == PdfLayoutMode.CONTINUOUS,
                    onClick = { viewModel.setPdfLayoutMode(PdfLayoutMode.CONTINUOUS) },
                    label = { Text("Continuous Scroll") },
                )
                FilterChip(
                    selected = state.readerPreferences.pdfLayoutMode == PdfLayoutMode.PAGINATED,
                    onClick = { viewModel.setPdfLayoutMode(PdfLayoutMode.PAGINATED) },
                    label = { Text("Page-by-Page") },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Invert PDF colors in dark theme", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Applies a dark-mode color inversion filter to PDF pages",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = state.readerPreferences.pdfInvertInDarkMode,
                    onCheckedChange = viewModel::setPdfInvertInDarkMode,
                )
            }

            HorizontalDivider()

            Text("Offline Storage", style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Downloaded books: ${formatBytes(state.downloadedBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = viewModel::clearDownloadedBooks,
                    enabled = state.downloadedBytes > 0L,
                ) {
                    Text("Clear Files")
                }
            }

            state.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            Spacer(Modifier.height(8.dp))
            HorizontalDivider()

            OutlinedButton(
                onClick = viewModel::signOut,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Sign Out")
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "%.2f GB".format(bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> "%.1f MB".format(bytes / 1_000_000.0)
    bytes >= 1_000L -> "%.1f KB".format(bytes / 1_000.0)
    else -> "$bytes B"
}
