package io.openbox.vpn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportSheet(
    onDismiss: () -> Unit,
    onImportClipboard: () -> Unit,
    onPickOvpnFile: () -> Unit,
    onImportManualText: (String) -> Unit,
    onGoSubscriptions: () -> Unit
) {
    var pasteText by remember { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Import Profile", style = MaterialTheme.typography.titleLarge)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onImportClipboard(); onDismiss() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.ContentPaste, null)
                    Spacer(Modifier.height(0.dp))
                    Text("  Clipboard")
                }
                OutlinedButton(
                    onClick = { onPickOvpnFile(); onDismiss() },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.FileOpen, null)
                    Text("  .ovpn File")
                }
            }

            OutlinedButton(
                onClick = { onGoSubscriptions(); onDismiss() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.CloudSync, null)
                Text("  Add Subscription URL (https://)")
            }

            OutlinedTextField(
                value = pasteText,
                onValueChange = { pasteText = it },
                label = { Text("Paste ovpn://v1/... URI or raw .ovpn") },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
                maxLines = 6
            )

            Button(
                onClick = {
                    if (pasteText.isNotBlank()) {
                        onImportManualText(pasteText)
                        onDismiss()
                    }
                },
                enabled = pasteText.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Import Text")
            }
        }
    }
}
