package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.openbox.vpn.data.SubscriptionItem
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun SubscriptionsScreen(
    subscriptions: List<SubscriptionItem>,
    isBusy: Boolean,
    onBack: () -> Unit,
    onAdd: (name: String, url: String) -> Unit,
    onRefresh: (SubscriptionItem) -> Unit,
    onDelete: (SubscriptionItem) -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Subscriptions", onBack = onBack)
        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = OpenBoxColors.Connected,
                trackColor = OpenBoxColors.SurfaceElevated
            )
        }

        Row(modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
            FilledTonalButton(
                onClick = { showAdd = true },
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = OpenBoxColors.SoftAction,
                    contentColor = OpenBoxColors.TextPrimary
                )
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add subscription")
            }
        }

        CalmHairline()

        if (subscriptions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Supports OpenBox JSON v1, plaintext URI lists, and base64 URI lists.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OpenBoxColors.TextSecondary
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(subscriptions, key = { it.id }) { sub ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(sub.name, style = MaterialTheme.typography.bodyLarge, color = OpenBoxColors.TextPrimary)
                            Text(
                                sub.url,
                                style = MaterialTheme.typography.bodySmall,
                                color = OpenBoxColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${sub.profileCount} profile(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenBoxColors.Connected
                            )
                        }
                        IconButton(onClick = { onRefresh(sub) }, enabled = !isBusy) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Refresh", tint = OpenBoxColors.TextSecondary)
                        }
                        IconButton(onClick = { onDelete(sub) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = OpenBoxColors.Error)
                        }
                    }
                    CalmHairline()
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = OpenBoxColors.SurfaceElevated,
            title = { Text("Add subscription") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("https://... URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { onAdd(name, url); showAdd = false },
                    enabled = url.isNotBlank()
                ) { Text("Add & Sync") }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text("Cancel") }
            }
        )
    }
}
