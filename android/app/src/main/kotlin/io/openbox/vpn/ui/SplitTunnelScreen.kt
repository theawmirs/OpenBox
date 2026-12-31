package io.openbox.vpn.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.data.AppSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SplitTunnelScreen(
    apps: List<InstalledAppItem>,
    settings: AppSettings,
    onEnsureLoaded: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    LaunchedEffect(Unit) { onEnsureLoaded() }

    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }

    val filtered = remember(apps, query, showSystem) {
        apps.filter { app ->
            (showSystem || !app.isSystem) && (
                query.isBlank() ||
                    app.label.contains(query, ignoreCase = true) ||
                    app.packageName.contains(query, ignoreCase = true)
                )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text("Per-App Split Tunnel (${settings.splitTunnelPackages.size})")
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SplitTunnelMode.entries.forEach { mode ->
                    FilterChip(
                        selected = settings.splitTunnelMode == mode,
                        onClick = { onUpdate { it.copy(splitTunnelMode = mode) } },
                        label = {
                            Text(
                                when (mode) {
                                    SplitTunnelMode.OFF -> "Off"
                                    SplitTunnelMode.INCLUDE -> "Only Selected"
                                    SplitTunnelMode.EXCLUDE -> "Bypass Selected"
                                }
                            )
                        }
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search apps or package name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Show system apps", modifier = Modifier.weight(1f))
                Switch(checked = showSystem, onCheckedChange = { showSystem = it })
            }
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(filtered, key = { it.packageName }) { item ->
                val checked = settings.splitTunnelPackages.contains(item.packageName)
                val iconBitmap = remember(item.packageName) {
                    runCatching { item.icon?.toBitmap(96, 96)?.asImageBitmap() }.getOrNull()
                }
                val toggle = {
                    onUpdate { cur ->
                        val next = if (checked) {
                            cur.splitTunnelPackages - item.packageName
                        } else {
                            cur.splitTunnelPackages + item.packageName
                        }
                        cur.copy(splitTunnelPackages = next)
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { toggle() }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (iconBitmap != null) {
                        Image(
                            bitmap = iconBitmap,
                            contentDescription = item.label,
                            modifier = Modifier.size(36.dp)
                        )
                    } else {
                        Spacer(Modifier.size(36.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            item.packageName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Checkbox(checked = checked, onCheckedChange = { toggle() })
                }
            }
        }
    }
}
