package com.pixel.companion.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun WakeWordEnrollmentDialog(
    enrolledCount: Int,
    onRecordSample: suspend () -> Boolean,
    onClearSamples: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var isRecording by remember { mutableStateOf(false) }
    var statusText by remember {
        mutableStateOf("Tap Record and say \"Hey Pixel\" clearly within 2 seconds. 3 samples give the best accuracy.")
    }

    AlertDialog(
        onDismissRequest = { if (!isRecording) onDismiss() },
        title = { Text("Train Offline \"Hey Pixel\"") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enrolled voiceprints: $enrolledCount / 3",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium
                )
                if (isRecording) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !isRecording,
                        onClick = {
                            scope.launch {
                                isRecording = true
                                statusText = "Listening now... Say \"Hey Pixel\"!"
                                val ok = onRecordSample()
                                isRecording = false
                                statusText = if (ok) {
                                    "Saved! Record another sample or tap Done."
                                } else {
                                    "Too quiet or short. Try speaking a bit louder right after tapping Record."
                                }
                            }
                        }
                    ) {
                        Text(if (isRecording) "Recording..." else "Record Sample")
                    }
                    if (enrolledCount > 0) {
                        OutlinedButton(
                            enabled = !isRecording,
                            onClick = {
                                onClearSamples()
                                statusText = "Cleared old voiceprints. Record fresh samples anytime."
                            }
                        ) {
                            Text("Reset")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !isRecording, onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}
