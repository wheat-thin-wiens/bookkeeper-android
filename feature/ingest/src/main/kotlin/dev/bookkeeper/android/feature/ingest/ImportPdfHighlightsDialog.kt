package dev.bookkeeper.android.feature.ingest

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

@Composable
fun ImportPdfHighlightsDialog(
    bookTitle: String,
    highlightCount: Int,
    isApplying: Boolean,
    error: String?,
    onKeep: () -> Unit,
    onRemove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { /* User must explicitly choose keep or remove, matching bookkeeper-web */ },
        title = { Text("Existing highlights detected") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val noun = if (highlightCount == 1) "highlight" else "highlights"
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append(bookTitle)
                        }
                        append(" contains ")
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                            append(highlightCount.toString())
                        }
                        append(" embedded $noun. Would you like to keep them or remove them?")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (!error.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onKeep,
                enabled = !isApplying,
            ) {
                Text(if (isApplying) "Applying…" else "Keep highlights")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onRemove,
                enabled = !isApplying,
            ) {
                Text(
                    text = if (isApplying) "Applying…" else "Remove highlights",
                    color = MaterialTheme.colorScheme.error.copy(alpha = if (isApplying) 0.38f else 1f),
                )
            }
        },
    )
}
