package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.openbox.vpn.BuildConfig
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.data.VpnConnectionState
import io.openbox.vpn.ui.theme.AmberWarn
import io.openbox.vpn.ui.theme.EmeraldOk
import io.openbox.vpn.ui.theme.RoseErr

enum class AppTab(val label: String) {
    PROFILES("Profiles"),
    ROUTING("Routing"),
    APPS("Apps"),
    SUBS("Subs"),
    LOGS("Logs")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(
    profiles: List<OpenBoxProfile>,
    settings: AppSettings,
    vpnState: VpnConnectionState,
    isBusy: Boolean,
    onSelect: (OpenBoxProfile) -> Unit,
    onToggleConnect: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenLogs: () -> Unit,
    onPingAll: () -> Unit,
    onShare: (OpenBoxProfile) -> Unit,
    onEdit: (OpenBoxProfile) -> Unit,
    onDelete: (OpenBoxProfile) -> Unit
) {
    var selectedGroup by remember { mutableStateOf("All") }
    val groups = remember(profiles) {
        listOf("All") + profiles.map { it.group.ifBlank { "Default" } }.distinct().sorted()
    }
    val visible = remember(profiles, selectedGroup) {
        if (selectedGroup == "All") profiles else profiles.filter { (it.group.ifBlank { "Default" }) == selectedGroup }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text("OpenBox", fontWeight = FontWeight.Bold)
                    Text(
                        text = if (BuildConfig.HAS_LIBBOX) "sing-box OpenVPN core • v${BuildConfig.VERSION_NAME}" else "Preview build (no libbox.aar)",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (BuildConfig.HAS_LIBBOX) MaterialTheme.colorScheme.primary else AmberWarn
                    )
                }
            },
            actions = {
                IconButton(onClick = onPingAll, enabled = !isBusy && profiles.isNotEmpty()) {
                    Icon(Icons.Default.Speed, contentDescription = "Ping all")
                }
                IconButton(onClick = onOpenImport) {
                    Icon(Icons.Default.Add, contentDescription = "Import")
                }
            }
        )

        if (isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (groups.size > 2) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(groups) { g ->
                    FilterChip(
                        selected = selectedGroup == g,
                        onClick = { selectedGroup = g },
                        label = { Text(g) }
                    )
                }
            }
        }

        if (visible.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "No profiles yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Tap + to import an ovpn:// link, raw .ovpn file, or subscription URL.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visible, key = { it.id }) { p ->
                    ProfileCard(
                        profile = p,
                        selected = p.id == settings.activeProfileId,
                        onClick = { onSelect(p) },
                        onShare = { onShare(p) },
                        onEdit = { onEdit(p) },
                        onDelete = { onDelete(p) }
                    )
                }
            }
        }

        BottomStatusBar(
            vpnState = vpnState,
            routingLabel = settings.routingMode.label,
            onToggleConnect = onToggleConnect,
            onClickStatus = onOpenLogs
        )
    }
}

@Composable
private fun ProfileCard(
    profile: OpenBoxProfile,
    selected: Boolean,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .fillMaxHeight()
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
                    )
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp)
            ) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${profile.server}:${profile.port}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = profile.proto.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            LatencyBadge(profile.lastLatencyMs)

            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Actions", modifier = Modifier.size(20.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Share / QR / JSON") },
                        leadingIcon = { Icon(Icons.Default.Share, null) },
                        onClick = { menuOpen = false; onShare() }
                    )
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        leadingIcon = { Icon(Icons.Default.Edit, null) },
                        onClick = { menuOpen = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        leadingIcon = { Icon(Icons.Default.Delete, null) },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}

@Composable
private fun LatencyBadge(latencyMs: Int?) {
    val (label, color) = when {
        latencyMs == null -> return
        latencyMs < 0 -> "timeout" to RoseErr
        latencyMs < 200 -> "${latencyMs} ms" to EmeraldOk
        latencyMs < 500 -> "${latencyMs} ms" to AmberWarn
        else -> "${latencyMs} ms" to RoseErr
    }
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(end = 4.dp)
    )
}

@Composable
private fun BottomStatusBar(
    vpnState: VpnConnectionState,
    routingLabel: String,
    onToggleConnect: () -> Unit,
    onClickStatus: () -> Unit
) {
    val (statusText, statusColor, isActive) = when (vpnState) {
        VpnConnectionState.Disconnected -> Triple("Disconnected • $routingLabel", MaterialTheme.colorScheme.onSurfaceVariant, false)
        is VpnConnectionState.Connecting -> Triple("Connecting to ${vpnState.profileName}…", AmberWarn, true)
        is VpnConnectionState.Connected -> Triple("Connected • ${vpnState.profileName}", EmeraldOk, true)
        is VpnConnectionState.Error -> Triple(vpnState.message, RoseErr, false)
    }

    Surface(
        tonalElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onClickStatus() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            FloatingActionButton(
                onClick = onToggleConnect,
                shape = CircleShape,
                containerColor = if (isActive) RoseErr else MaterialTheme.colorScheme.primary
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Default.Close else Icons.Default.PlayArrow,
                    contentDescription = if (isActive) "Disconnect" else "Connect"
                )
            }
        }
    }
}

@Composable
fun OpenBoxBottomNav(
    activeTab: AppTab,
    onSelect: (AppTab) -> Unit
) {
    NavigationBar {
        NavigationBarItem(
            selected = activeTab == AppTab.PROFILES,
            onClick = { onSelect(AppTab.PROFILES) },
            icon = { Icon(Icons.Default.PlayArrow, null) },
            label = { Text(AppTab.PROFILES.label) }
        )
        NavigationBarItem(
            selected = activeTab == AppTab.ROUTING,
            onClick = { onSelect(AppTab.ROUTING) },
            icon = { Icon(Icons.Default.Route, null) },
            label = { Text(AppTab.ROUTING.label) }
        )
        NavigationBarItem(
            selected = activeTab == AppTab.APPS,
            onClick = { onSelect(AppTab.APPS) },
            icon = { Icon(Icons.Default.Apps, null) },
            label = { Text(AppTab.APPS.label) }
        )
        NavigationBarItem(
            selected = activeTab == AppTab.SUBS,
            onClick = { onSelect(AppTab.SUBS) },
            icon = { Icon(Icons.Default.CloudSync, null) },
            label = { Text(AppTab.SUBS.label) }
        )
        NavigationBarItem(
            selected = activeTab == AppTab.LOGS,
            onClick = { onSelect(AppTab.LOGS) },
            icon = { Icon(Icons.AutoMirrored.Filled.Article, null) },
            label = { Text(AppTab.LOGS.label) }
        )
    }
}
