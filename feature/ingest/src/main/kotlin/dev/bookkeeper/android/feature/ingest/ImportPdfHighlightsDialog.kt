package dev.bookkeeper.android.feature.ingest

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ImportPdfHighlightsDialog(
    highlightCount: Int,
    onConfirm: () -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Embedded PDF Highlights") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This PDF contains $highlightCount embedded highlight " +
                        if (highlightCount == 1) "annotation." else "annotations."
                )
                Text(
                    "You can import them into Bookkeeper so they sync across devices, or strip them from the stored PDF.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("Skip")
                }
                TextButton(onClick = onReset) {
                    Text("Strip", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onConfirm) {
                    Text("Import")
                }
            }
        },
    )
}
