package io.openbox.vpn.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun ShareDialog(
    profile: OpenBoxProfile,
    rawOvpn: String,
    singBoxJson: String,
    onCopy: (label: String, value: String) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf("qr") }
    val qrBitmap = remember(profile.ovpnUri) { QrHelper.generate(profile.ovpnUri, 640) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpenBoxColors.SurfaceElevated,
        title = { Text(profile.name) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { mode = "qr" }) { Text("QR") }
                    TextButton(onClick = { mode = "uri" }) { Text("ovpn://") }
                    TextButton(onClick = { mode = "json" }) { Text("sing-box") }
                }

                when (mode) {
                    "qr" -> {
                        if (qrBitmap != null) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "Profile QR",
                                modifier = Modifier
                                    .size(220.dp)
                                    .background(Color.White, RoundedCornerShape(10.dp))
                                    .padding(8.dp)
                            )
                            Text(
                                "${profile.ovpnUri.length} chars",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text("URI too large for QR code — copy the link instead.")
                        }
                    }
                    "uri" -> Text(
                        text = profile.ovpnUri,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                    "json" -> Text(
                        text = singBoxJson,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onCopy("ovpn:// link", profile.ovpnUri) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Copy Link") }
                    OutlinedButton(
                        onClick = { onCopy("raw .ovpn", rawOvpn) },
                        modifier = Modifier.weight(1f)
                    ) { Text("Copy .ovpn") }
                }
                OutlinedButton(
                    onClick = { onCopy("sing-box JSON", singBoxJson) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Copy sing-box 1.14 JSON") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
