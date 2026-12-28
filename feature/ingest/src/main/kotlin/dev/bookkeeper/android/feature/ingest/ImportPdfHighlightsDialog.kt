package dev.bookkeeper.android.feature.ingest

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun ImportPdfHighlightsDialog(
    highlightCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import PDF Highlights?") },
        text = {
            Text(
                "This PDF contains $highlightCount embedded highlight annotations. " +
                    "Would you like to import them into Bookkeeper so they sync across devices?"
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Import")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Skip")
            }
        },
    )
}
