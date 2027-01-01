package io.openbox.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.SystemUpdateAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.openbox.vpn.core.AppThemeMode
import io.openbox.vpn.core.ByteFormat
import io.openbox.vpn.core.EngineType
import io.openbox.vpn.core.ProfileSortMode
import io.openbox.vpn.core.RoutingMode
import io.openbox.vpn.core.SidecarProfileCodec
import io.openbox.vpn.core.UpdateState
import io.openbox.vpn.core.sortProfiles
import kotlinx.coroutines.delay
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

private fun desktopLanIpv4(): String? = runCatching {
    for (ni in Collections.list(NetworkInterface.getNetworkInterfaces())) {
        if (!ni.isUp || ni.isLoopback) continue
        val n = ni.name.lowercase()
        if (n.startsWith("tun") || n.startsWith("tap") || n.startsWith("dummy")) continue
        for (addr in Collections.list(ni.inetAddresses)) {
            if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                return@runCatching addr.hostAddress
            }
        }
    }
    null
}.getOrNull()

@Composable
fun DesktopHomeScreen(
    activeProfile: DesktopProfile?,
    settings: DesktopSettings,
    vpnState: DesktopVpnState,
    liveTraffic: LiveTrafficState,
    trafficSnapshot: TrafficSnapshot,
    onToggleConnect: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenRouting: () -> Unit,
    onOpenDataUsage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLogs: () -> Unit,
    onCopyProxy: (String) -> Unit
) {
    val isProxyMode = settings.connectionMode == DesktopConnectionMode.SYSTEM_PROXY
    val lanIp = remember(isProxyMode, settings.allowLanProxy, vpnState) {
        if (isProxyMode && settings.allowLanProxy) desktopLanIpv4() else null
    }
    val proxyAddr = remember(settings.proxyPort, settings.allowLanProxy, lanIp) {
        val host = if (settings.allowLanProxy && !lanIp.isNullOrBlank()) lanIp else "127.0.0.1"
        "$host:${settings.proxyPort}"
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vpnState) {
        if (vpnState is DesktopVpnState.Connected) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val isConnected = vpnState is DesktopVpnState.Connected
    val isConnecting = vpnState is DesktopVpnState.Connecting
    val isError = vpnState is DesktopVpnState.Error

    val badgeTint by animateColorAsState(
        when {
            isConnected -> OpenBoxColors.ConnectedTint
            isConnecting -> OpenBoxColors.ConnectingTint
            isError -> OpenBoxColors.ErrorTint
            else -> OpenBoxColors.DisconnectedTint
        },
        tween(240)
    )
    val badgeIcon by animateColorAsState(
        when {
            isConnected -> OpenBoxColors.Connected
            isConnecting -> OpenBoxColors.Connecting
            isError -> OpenBoxColors.Error
            else -> OpenBoxColors.TextSecondary
        },
        tween(240)
    )

    val pulse = rememberInfiniteTransition()
    val pulseScale by pulse.animateFloat(1f, if (isConnecting) 1.24f else 1f, infiniteRepeatable(tween(950), RepeatMode.Reverse))
    val pulseAlpha by pulse.animateFloat(0.45f, if (isConnecting) 0.08f else 0f, infiniteRepeatable(tween(950), RepeatMode.Reverse))

    val headline = when (vpnState) {
        DesktopVpnState.Disconnected -> "Disconnected"
        is DesktopVpnState.Connecting -> "Connecting…"
        is DesktopVpnState.Connected -> "Connected"
        is DesktopVpnState.Error -> "Connection failed"
    }
    val subtitle = when (vpnState) {
        DesktopVpnState.Disconnected -> "OpenBox isn't routing traffic."
        is DesktopVpnState.Connecting -> {
            val engLabel = activeProfile?.let { SidecarProfileCodec.detectEngine(it.ovpnUri).label } ?: "VPN"
            "Establishing $engLabel tunnel to ${vpnState.profileName}…"
        }
        is DesktopVpnState.Connected -> {
            val sec = ((nowMs - vpnState.sinceMs) / 1000L).coerceAtLeast(0L)
            "${vpnState.profileName} • %02d:%02d".format(sec / 60, sec % 60)
        }
        is DesktopVpnState.Error -> vpnState.message
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(Modifier.height(22.dp))

        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                if (isConnecting) {
                    Box(Modifier.size(56.dp).scale(pulseScale).alpha(pulseAlpha).clip(RoundedCornerShape(16.dp)).background(OpenBoxColors.Connecting))
                }
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(badgeTint), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Shield, null, tint = badgeIcon, modifier = Modifier.size(28.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(headline, style = MaterialTheme.typography.displaySmall, color = if (isConnected) OpenBoxColors.Connected else OpenBoxColors.TextPrimary)
            Spacer(Modifier.height(8.dp))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isError) OpenBoxColors.Error else OpenBoxColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isError) Modifier.clickable { onOpenLogs() } else Modifier
            )

            if (activeProfile != null && !isError) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaPill(activeProfile.proto.uppercase())
                    MetaPill(
                        when {
                            settings.connectionMode == DesktopConnectionMode.TUN -> "TUN"
                            settings.allowLanProxy -> "LAN :${settings.proxyPort}"
                            else -> "Proxy :${settings.proxyPort}"
                        }
                    )
                    val ms = activeProfile.lastLatencyMs
                    if (ms != null) {
                        val c = OpenBoxColors.latencyColor(ms)
                        MetaPill(if (ms < 0) "timeout" else "$ms ms", color = c, dotColor = c)
                    }
                }
            }

            if (isConnected) {
                Spacer(Modifier.height(14.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(OpenBoxColors.Surface)
                        .clickable { onOpenDataUsage() }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("↑ ${ByteFormat.speed(liveTraffic.upSpeedBps)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = OpenBoxColors.TextPrimary)
                            Text("Out: ${ByteFormat.bytes(liveTraffic.sessionUpBytes)}", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextSecondary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("↓ ${ByteFormat.speed(liveTraffic.downSpeedBps)}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = OpenBoxColors.Connected)
                            Text("In: ${ByteFormat.bytes(liveTraffic.sessionDownBytes)}", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextSecondary)
                        }
                    }
                    CalmHairline()
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Exit IP", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                            Text(
                                liveTraffic.exitIp.ifBlank { "Checking…" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (liveTraffic.exitIp.isNotBlank()) OpenBoxColors.Connected else OpenBoxColors.TextSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Endpoint", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                            Text(
                                liveTraffic.endpointAddr.ifBlank { activeProfile?.let { "${it.server}:${it.port}" }.orEmpty() },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = OpenBoxColors.TextPrimary
                            )
                        }
                    }
                    if (isProxyMode) {
                        CalmHairline()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onCopyProxy(proxyAddr) },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("SOCKS5 / HTTP proxy", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                                Text(proxyAddr, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = OpenBoxColors.Connected)
                            }
                            Text("Click to copy", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextSecondary)
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            PrimaryPillButton(
                text = when {
                    isConnected -> "Disconnect"
                    isConnecting -> "Cancel"
                    else -> "Connect"
                },
                icon = Icons.Outlined.PowerSettingsNew,
                containerColor = if (isConnected || isConnecting) OpenBoxColors.SurfaceElevated else OpenBoxColors.PrimaryPill,
                contentColor = if (isConnected || isConnecting) OpenBoxColors.TextPrimary else OpenBoxColors.PrimaryPillContent,
                border = if (isConnected || isConnecting) BorderStroke(1.dp, OpenBoxColors.Hairline) else null,
                onClick = onToggleConnect
            )
        }

        Spacer(Modifier.height(22.dp))
        CalmHairline()
        NavRow("Profile", activeProfile?.name ?: "Tap to add an OpenVPN profile", Icons.Outlined.AccountCircle, onOpenProfiles)
        CalmHairline()
        NavRow("Routing", "${settings.routingMode.label} • ${if (settings.connectionMode == DesktopConnectionMode.TUN) "TUN" else "Proxy :${settings.proxyPort}"}", Icons.AutoMirrored.Outlined.AltRoute, onOpenRouting)
        CalmHairline()
        val totalToday = trafficSnapshot.today.totalBytes
        NavRow("Data usage", "Today: ${ByteFormat.bytes(totalToday)} • All time: ${ByteFormat.bytes(trafficSnapshot.allTime.totalBytes)}", Icons.Outlined.DataUsage, onOpenDataUsage)
        CalmHairline()
        NavRow(
            "Settings",
            listOfNotNull(if (settings.splitDns) "Split DNS" else "Single DNS", if (settings.blockAds) "Adblock" else null, if (settings.enableIpv6) "IPv6" else "IPv4 only").joinToString(" • "),
            Icons.Outlined.Settings,
            onOpenSettings
        )
        CalmHairline()
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
fun DesktopProfilesScreen(
    profiles: List<DesktopProfile>,
    activeId: String?,
    sortMode: ProfileSortMode,
    pingingIds: Set<String>,
    isBusy: Boolean,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onPingAll: () -> Unit,
    onPingOne: (DesktopProfile) -> Unit,
    onSortModeChange: (ProfileSortMode) -> Unit,
    onSelect: (DesktopProfile) -> Unit,
    onShare: (DesktopProfile) -> Unit,
    onEdit: (DesktopProfile) -> Unit,
    onDelete: (DesktopProfile) -> Unit,
    onDeleteAll: () -> Unit
) {
    var selectedCategory by remember { mutableStateOf<io.openbox.vpn.core.EngineCategory?>(null) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var confirmRemoveAll by remember { mutableStateOf(false) }
    val availableCategories = remember(profiles) {
        io.openbox.vpn.core.EngineCategory.entries.filter { cat ->
            profiles.any { SidecarProfileCodec.detectEngine(it.ovpnUri).category == cat }
        }
    }
    val categoryFiltered = remember(profiles, selectedCategory) {
        val cat = selectedCategory ?: return@remember profiles
        profiles.filter { SidecarProfileCodec.detectEngine(it.ovpnUri).category == cat }
    }
    val visible = remember(categoryFiltered, sortMode) {
        sortProfiles(
            categoryFiltered,
            sortMode,
            nameSelector = { it.name },
            latencySelector = { it.lastLatencyMs },
            typeSelector = { SidecarProfileCodec.detectEngine(it.ovpnUri).label }
        )
    }
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Profiles", onBack) {
            IconButton(onClick = onPingAll, enabled = !isBusy && profiles.isNotEmpty()) {
                Icon(Icons.Outlined.Speed, "Ping all", tint = OpenBoxColors.TextSecondary)
            }
            IconButton(onClick = { confirmRemoveAll = true }, enabled = !isBusy && profiles.any { !it.isSystem }) {
                Icon(Icons.Outlined.DeleteSweep, "Remove all profiles", tint = OpenBoxColors.Error)
            }
        }
        if (isBusy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.SurfaceElevated)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(onClick = onAdd, shape = RoundedCornerShape(24.dp), colors = ButtonDefaults.filledTonalButtonColors(OpenBoxColors.SoftAction, OpenBoxColors.TextPrimary)) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Add profile")
            }
            Box {
                FilledTonalButton(
                    onClick = { sortMenuOpen = true },
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = OpenBoxColors.SurfaceElevated,
                        contentColor = if (sortMode == ProfileSortMode.DEFAULT) OpenBoxColors.TextSecondary else OpenBoxColors.Connected
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Sort, "Sort", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(sortMode.label, style = MaterialTheme.typography.labelMedium)
                }
                DropdownMenu(sortMenuOpen, { sortMenuOpen = false }, containerColor = OpenBoxColors.SurfaceElevated) {
                    ProfileSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (mode == ProfileSortMode.DEFAULT) "Default order" else "Sort by ${mode.label}",
                                    color = if (mode == sortMode) OpenBoxColors.Connected else OpenBoxColors.TextPrimary,
                                    fontWeight = if (mode == sortMode) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            onClick = {
                                sortMenuOpen = false
                                onSortModeChange(mode)
                            }
                        )
                    }
                }
            }
        }
        if (availableCategories.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${profiles.size})") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OpenBoxColors.ConnectedTint,
                            selectedLabelColor = OpenBoxColors.Connected
                        )
                    )
                }
                items(availableCategories) { cat ->
                    val count = profiles.count { SidecarProfileCodec.detectEngine(it.ovpnUri).category == cat }
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text("${cat.label} ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = OpenBoxColors.ConnectedTint,
                            selectedLabelColor = OpenBoxColors.Connected
                        )
                    )
                }
            }
        }
        CalmHairline()
        if (visible.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                Text("No profiles yet. Tap Add profile to import an ovpn:// link or .ovpn file.", color = OpenBoxColors.TextSecondary)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(visible, key = { it.id }) { p ->
                    val selected = p.id == activeId
                    var menuOpen by remember { mutableStateOf(false) }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(p) }
                            .padding(horizontal = 24.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color.Transparent)
                        ) {
                            RadioOptionDotOnly(selected)
                        }
                        Spacer(Modifier.width(18.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge, color = OpenBoxColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text("${p.server}:${p.port}", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                val eng = SidecarProfileCodec.detectEngine(p.ovpnUri)
                                Surface(
                                    color = if (p.proto.equals("tcp", true)) OpenBoxColors.SoftAction else OpenBoxColors.ConnectedTint,
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        if (eng == EngineType.OPENVPN) p.proto.uppercase() else eng.shortBadge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (p.proto.equals("tcp", true)) OpenBoxColors.TextPrimary else OpenBoxColors.Connected,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                                if (p.isSystem) {
                                    Surface(color = OpenBoxColors.SurfaceElevated, shape = RoundedCornerShape(6.dp)) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Icon(Icons.Outlined.Lock, null, tint = OpenBoxColors.Connected, modifier = Modifier.size(11.dp))
                                            Text("OpenBox", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = OpenBoxColors.Connected)
                                        }
                                    }
                                }
                                if (selected) {
                                    Text("Selected", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.Connected)
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (p.id in pingingIds) {
                                Row(Modifier.padding(end = 4.dp).clip(RoundedCornerShape(99.dp)).background(OpenBoxColors.SurfaceElevated).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("…", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextSecondary)
                                }
                            } else {
                                p.lastLatencyMs?.let { ms ->
                                    val c = OpenBoxColors.latencyColor(ms)
                                    Row(Modifier.padding(end = 4.dp).clip(RoundedCornerShape(99.dp)).background(c.copy(alpha = 0.14f)).clickable { onPingOne(p) }.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(6.dp).clip(CircleShape).background(c))
                                        Spacer(Modifier.width(5.dp))
                                        Text(if (ms < 0) "timeout" else "$ms ms", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = c)
                                    }
                                }
                            }
                            Box {
                                IconButton({ menuOpen = true }) { Icon(Icons.Default.MoreVert, "Options", tint = OpenBoxColors.TextSecondary) }
                                DropdownMenu(menuOpen, { menuOpen = false }, containerColor = OpenBoxColors.SurfaceElevated) {
                                    DropdownMenuItem({ Text("Ping") }, { menuOpen = false; onPingOne(p) }, leadingIcon = { Icon(Icons.Outlined.Speed, null) })
                                    if (!p.isSystem) {
                                        DropdownMenuItem({ Text("Share / QR / JSON") }, { menuOpen = false; onShare(p) }, leadingIcon = { Icon(Icons.Outlined.Share, null) })
                                        DropdownMenuItem({ Text("Edit") }, { menuOpen = false; onEdit(p) }, leadingIcon = { Icon(Icons.Outlined.Edit, null) })
                                        DropdownMenuItem({ Text("Delete", color = OpenBoxColors.Error) }, { menuOpen = false; onDelete(p) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = OpenBoxColors.Error) })
                                    }
                                }
                            }
                        }
                    }
                    CalmHairline()
                }
            }
        }
    }
    if (confirmRemoveAll) {
        val customCount = profiles.count { !it.isSystem }
        val hasSys = profiles.any { it.isSystem }
        AlertDialog(
            onDismissRequest = { confirmRemoveAll = false },
            containerColor = OpenBoxColors.SurfaceElevated,
            title = { Text("Remove custom profiles?", color = OpenBoxColors.TextPrimary) },
            text = {
                Text(
                    if (hasSys) "This will delete $customCount custom profile(s). OpenBox system profiles stay until you log out."
                    else "This will delete all $customCount saved profiles.",
                    color = OpenBoxColors.TextSecondary
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemoveAll = false
                    onDeleteAll()
                }) { Text("Remove all", color = OpenBoxColors.Error, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoveAll = false }) { Text("Cancel", color = OpenBoxColors.TextSecondary) }
            }
        )
    }
}

@Composable
fun DesktopAddProfileScreen(
    onBack: () -> Unit,
    onPasteClipboard: () -> Unit,
    onPickFile: () -> Unit,
    onImportText: (String) -> Unit,
    onOpenSubs: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Add profile", onBack)
        Column(Modifier.padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(8.dp))
            Text("Import ovpn://, .ovpn, skirk:, goose://, flow://, DNS tunnels (masterdns://, cottendns://, soar://, dnstt://, noizdns://, vaydns://, slipstream://), or a subscription.", style = MaterialTheme.typography.bodyLarge, color = OpenBoxColors.TextSecondary)
            Spacer(Modifier.height(22.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("ovpn://, skirk:, goose://, flow://, soar://, dnstt://…", color = OpenBoxColors.TextMuted) },
                modifier = Modifier.fillMaxWidth().height(116.dp),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = OpenBoxColors.Connected, unfocusedBorderColor = OpenBoxColors.Hairline, focusedTextColor = OpenBoxColors.TextPrimary, unfocusedTextColor = OpenBoxColors.TextPrimary)
            )
            Spacer(Modifier.height(16.dp))
            if (text.isBlank()) PrimaryPillButton("Paste profile", onClick = onPasteClipboard, icon = Icons.Outlined.ContentPaste)
            else PrimaryPillButton(text = "Import profile", onClick = { onImportText(text) })
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth().clickable { onPickFile() }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.FolderOpen, null, tint = OpenBoxColors.TextPrimary)
                Spacer(Modifier.width(16.dp))
                Text("Choose profile file (.ovpn / .skirk / .json)", style = MaterialTheme.typography.bodyLarge, color = OpenBoxColors.TextPrimary)
            }
            Row(Modifier.fillMaxWidth().clickable { onOpenSubs() }.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.CloudSync, null, tint = OpenBoxColors.TextPrimary)
                Spacer(Modifier.width(16.dp))
                Text("Add subscription URL", style = MaterialTheme.typography.bodyLarge, color = OpenBoxColors.TextPrimary)
            }
        }
    }
}

@Composable
fun DesktopSettingsScreen(
    settings: DesktopSettings,
    subCount: Int,
    updateState: UpdateState,
    onBack: () -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onOpenMode: () -> Unit,
    onOpenEngineSettings: () -> Unit,
    onOpenRouting: () -> Unit,
    onOpenDns: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenDataUsage: () -> Unit,
    onOpenSubs: () -> Unit,
    onOpenRuleSets: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenAccount: () -> Unit,
    systemProfileCount: Int = 0
) {
    var showThemeDialog by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Settings", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionLabel("Account")
            NavRow(
                "OpenBox Account",
                if (settings.isLoggedIn) "Signed in as ${settings.authUsername} • $systemProfileCount OpenBox profile(s)" else "Optional sign in to unlock OpenBox profiles",
                Icons.Outlined.Person,
                onOpenAccount
            )
            Spacer(Modifier.height(6.dp)); CalmHairline(); Spacer(Modifier.height(6.dp))
            SectionLabel("Connection")
            val modeSummary = if (settings.connectionMode == DesktopConnectionMode.SYSTEM_PROXY) {
                val lan = if (settings.allowLanProxy) " • LAN" else ""
                "System Proxy :${settings.proxyPort}$lan"
            } else {
                settings.connectionMode.label
            }
            NavRow("Connection mode", modeSummary, Icons.Outlined.Tune, onOpenMode)
            NavRow("Engine settings & scanners", "Google, 7 DNS engines, presets, DNS & GFE scanners", Icons.Outlined.Dns, onOpenEngineSettings)
            NavRow("Routing mode", settings.routingMode.label, Icons.AutoMirrored.Outlined.AltRoute, onOpenRouting)
            NavRow("DNS & Privacy", listOfNotNull(if (settings.splitDns) "Split DNS" else "Single DNS", if (settings.blockAds) "Adblock" else null, if (settings.enableIpv6) "IPv6" else "IPv4 only").joinToString(" • "), Icons.Outlined.Dns, onOpenDns)
            NavRow("Custom rules", "Domains & CIDR overrides", Icons.AutoMirrored.Outlined.Rule, onOpenRules)
            Spacer(Modifier.height(6.dp)); CalmHairline(); Spacer(Modifier.height(6.dp))
            SectionLabel("Tools")
            NavRow(
                "Appearance",
                when (settings.themeMode) {
                    AppThemeMode.SYSTEM -> "System default"
                    AppThemeMode.DARK -> "Dark"
                    AppThemeMode.LIGHT -> "Light"
                },
                Icons.Outlined.Palette
            ) { showThemeDialog = true }
            NavRow("Data usage", "Session, daily & per-profile traffic", Icons.Outlined.DataUsage, onOpenDataUsage)
            NavRow("Subscriptions", if (subCount == 0) "Manage https:// links" else "$subCount active", Icons.Outlined.CloudSync, onOpenSubs)
            NavRow("Rule sets", "Offline bundled .srs files", Icons.Outlined.Layers, onOpenRuleSets)
            NavRow("Connection logs", "Troubleshoot connection issues", Icons.AutoMirrored.Outlined.ReceiptLong, onOpenLogs)
            val updateSubtitle = when (updateState) {
                is UpdateState.Available -> "Update available: v${updateState.info.version}"
                is UpdateState.Downloading -> "Downloading v${updateState.info.version}…"
                is UpdateState.ReadyToInstall -> "Ready to install v${updateState.info.version}"
                else -> "v$DESKTOP_APP_VERSION • Auto-check ${if (settings.autoUpdateEnabled) "on" else "off"}"
            }
            NavRow("Updates", updateSubtitle, Icons.Outlined.SystemUpdateAlt, onOpenUpdates)
            Spacer(Modifier.height(22.dp))
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text("OpenBox Desktop $DESKTOP_APP_VERSION • sing-box 1.14.12", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextMuted)
                Spacer(Modifier.height(4.dp))
                Text("GNU GPLv3 open-source client", style = MaterialTheme.typography.bodyMedium, color = OpenBoxColors.TextSecondary)
            }
        }
    }
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = OpenBoxColors.SurfaceElevated,
            title = { Text("Appearance", color = OpenBoxColors.TextPrimary) },
            text = {
                Column {
                    AppThemeMode.entries.forEach { mode ->
                        RadioOptionRow(
                            mode.label,
                            when (mode) {
                                AppThemeMode.SYSTEM -> "Match Windows theme"
                                AppThemeMode.DARK -> "Midnight Obsidian"
                                AppThemeMode.LIGHT -> "Clean light theme"
                            },
                            settings.themeMode == mode,
                            onClick = {
                                onThemeModeChange(mode)
                                showThemeDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Close", color = OpenBoxColors.TextSecondary) }
            }
        )
    }
}

@Composable
fun DesktopConnectionModeScreen(
    settings: DesktopSettings,
    onBack: () -> Unit,
    onUpdate: ((DesktopSettings) -> DesktopSettings) -> Unit
) {
    var portText by remember(settings.proxyPort) { mutableStateOf(settings.proxyPort.toString()) }
    val parsedPort = portText.toIntOrNull()
    val portError = portText.isNotEmpty() && (parsedPort == null || parsedPort !in 1024..65535)
    val lanIp = remember(settings.allowLanProxy) { if (settings.allowLanProxy) desktopLanIpv4() else null }

    LaunchedEffect(portText) {
        val valid = portText.toIntOrNull()
        if (valid != null && valid in 1024..65535 && valid != settings.proxyPort) {
            onUpdate { it.copy(proxyPort = valid) }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = OpenBoxColors.Connected,
        unfocusedBorderColor = OpenBoxColors.Hairline,
        focusedTextColor = OpenBoxColors.TextPrimary,
        unfocusedTextColor = OpenBoxColors.TextPrimary,
        focusedLabelColor = OpenBoxColors.Connected,
        unfocusedLabelColor = OpenBoxColors.TextSecondary,
        cursorColor = OpenBoxColors.Connected
    )

    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Connection mode", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionLabel("Desktop networking mode")
            DesktopConnectionMode.entries.forEach { mode ->
                RadioOptionRow(
                    mode.label,
                    mode.description,
                    settings.connectionMode == mode,
                    onClick = { onUpdate { it.copy(connectionMode = mode) } }
                )
            }

            Spacer(Modifier.height(8.dp))
            CalmHairline()
            Spacer(Modifier.height(8.dp))

            SectionLabel("Local proxy settings")
            Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { raw ->
                        if (raw.all { it.isDigit() } && raw.length <= 5) portText = raw
                    },
                    label = { Text("SOCKS5 / HTTP port") },
                    supportingText = {
                        Text(
                            if (portError) "Enter a valid port between 1024 and 65535"
                            else "Default: 10808 (supports both SOCKS5 and HTTP)",
                            color = if (portError) OpenBoxColors.Error else OpenBoxColors.TextMuted
                        )
                    },
                    isError = portError,
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            CalmSwitchRow(
                title = "Allow LAN connections",
                subtitle = if (settings.allowLanProxy) {
                    val host = lanIp ?: "0.0.0.0"
                    "Listening on $host:${settings.proxyPort} for Wi-Fi / LAN devices."
                } else {
                    "Bind to 127.0.0.1 only (apps on this PC)."
                },
                checked = settings.allowLanProxy,
                onCheckedChange = { checked -> onUpdate { it.copy(allowLanProxy = checked) } }
            )

            Spacer(Modifier.height(8.dp))
            CalmHairline()
            Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
                Text(
                    "Reconnect after changing connection mode or proxy port.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpenBoxColors.TextMuted
                )
                if (settings.connectionMode == DesktopConnectionMode.SYSTEM_PROXY) {
                    Spacer(Modifier.height(8.dp))
                    val previewAddr = if (settings.allowLanProxy && !lanIp.isNullOrBlank()) {
                        "$lanIp:${settings.proxyPort}"
                    } else {
                        "127.0.0.1:${settings.proxyPort}"
                    }
                    Text(
                        "Endpoint: socks5://$previewAddr  •  http://$previewAddr",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpenBoxColors.Connected
                    )
                }
            }
        }
    }
}

@Composable
fun DesktopRoutingModeScreen(settings: DesktopSettings, onBack: () -> Unit, onSelect: (RoutingMode) -> Unit) {
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Routing mode", onBack)
        SectionLabel("Traffic routing")
        listOf(
            Triple(RoutingMode.BYPASS_IRAN, "Bypass LAN & Iran", "Local network and Iranian domains/IPs go direct."),
            Triple(RoutingMode.BYPASS_LAN, "Bypass LAN", "Only local/private ranges go direct."),
            Triple(RoutingMode.GLOBAL, "Global (Proxy All)", "Send all traffic through OpenVPN."),
            Triple(RoutingMode.CUSTOM, "Custom Rules", "Only apply custom domain/CIDR rules.")
        ).forEach { (m, t, d) -> RadioOptionRow(t, d, settings.routingMode == m, onClick = { onSelect(m) }) }
    }
}

@Composable
fun DesktopDnsScreen(settings: DesktopSettings, onBack: () -> Unit, onUpdate: ((DesktopSettings) -> DesktopSettings) -> Unit) {
    val fc = OutlinedTextFieldDefaults.colors(focusedBorderColor = OpenBoxColors.Connected, unfocusedBorderColor = OpenBoxColors.Hairline, focusedTextColor = OpenBoxColors.TextPrimary, unfocusedTextColor = OpenBoxColors.TextPrimary)
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("DNS & Privacy", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            CalmSwitchRow("Split DNS", "Resolve bypassed domains directly, others via OpenVPN.", settings.splitDns) { v -> onUpdate { it.copy(splitDns = v) } }
            CalmHairline()
            CalmSwitchRow("Block ads", "Drop known ad domains using geosite-category-ads-all.", settings.blockAds) { v -> onUpdate { it.copy(blockAds = v) } }
            CalmHairline()
            CalmSwitchRow("Enable IPv6", "Keep off for IPv4-only OpenVPN servers.", settings.enableIpv6) { v -> onUpdate { it.copy(enableIpv6 = v) } }
            CalmHairline()
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(settings.remoteDns, { v -> onUpdate { it.copy(remoteDns = v) } }, label = { Text("Remote DNS") }, singleLine = true, colors = fc, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(settings.directDns, { v -> onUpdate { it.copy(directDns = v) } }, label = { Text("Direct DNS") }, singleLine = true, colors = fc, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
fun DesktopCustomRulesScreen(settings: DesktopSettings, onBack: () -> Unit, onUpdate: ((DesktopSettings) -> DesktopSettings) -> Unit) {
    val fc = OutlinedTextFieldDefaults.colors(focusedBorderColor = OpenBoxColors.Connected, unfocusedBorderColor = OpenBoxColors.Hairline, focusedTextColor = OpenBoxColors.TextPrimary, unfocusedTextColor = OpenBoxColors.TextPrimary)
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Custom rules", onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("One per line. Prefixes: full:, keyword:, domain:", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
            OutlinedTextField(settings.proxyDomainsText, { v -> onUpdate { it.copy(proxyDomainsText = v) } }, label = { Text("Force proxy domains") }, minLines = 3, colors = fc, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(settings.directDomainsText, { v -> onUpdate { it.copy(directDomainsText = v) } }, label = { Text("Force direct domains") }, minLines = 3, colors = fc, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(settings.proxyCidrsText, { v -> onUpdate { it.copy(proxyCidrsText = v) } }, label = { Text("Force proxy CIDRs") }, minLines = 2, colors = fc, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(settings.directCidrsText, { v -> onUpdate { it.copy(directCidrsText = v) } }, label = { Text("Force direct CIDRs") }, minLines = 2, colors = fc, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun DesktopDataUsageScreen(
    liveTraffic: LiveTrafficState,
    snapshot: TrafficSnapshot,
    profiles: List<DesktopProfile>,
    isConnected: Boolean,
    onReset: () -> Unit,
    onBack: () -> Unit
) {
    val names = remember(profiles) { profiles.associate { it.id to it.name } }
    val sorted = remember(snapshot.byProfile) { snapshot.byProfile.entries.filter { it.value.totalBytes > 0L }.sortedByDescending { it.value.totalBytes } }
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Data usage", onBack) {
            IconButton(onClick = onReset) { Icon(Icons.Outlined.DeleteOutline, "Reset", tint = OpenBoxColors.TextSecondary) }
        }
        LazyColumn(Modifier.weight(1f)) {
            item {
                SectionLabel("This session")
                Surface(color = OpenBoxColors.Surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Upload", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                            Text(ByteFormat.bytes(liveTraffic.sessionUpBytes), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OpenBoxColors.TextPrimary)
                            Text(if (isConnected) "↑ ${ByteFormat.speed(liveTraffic.upSpeedBps)}" else "Idle", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Download", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                            Text(ByteFormat.bytes(liveTraffic.sessionDownBytes), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = OpenBoxColors.Connected)
                            Text(if (isConnected) "↓ ${ByteFormat.speed(liveTraffic.downSpeedBps)}" else "Idle", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp)); CalmHairline(); SectionLabel("Summary")
                UsageRow("Today (${snapshot.todayDate})", snapshot.today); CalmHairline()
                UsageRow("All time", snapshot.allTime); CalmHairline()
                SectionLabel("By profile")
            }
            items(sorted, key = { it.key }) { (k, c) -> UsageRow(names[k] ?: k, c); CalmHairline() }
        }
    }
}

@Composable
private fun UsageRow(title: String, c: TrafficCounters) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = OpenBoxColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Out: ${ByteFormat.bytes(c.upBytes)}  •  In: ${ByteFormat.bytes(c.downBytes)}", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
        }
        Text(ByteFormat.bytes(c.totalBytes), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = OpenBoxColors.TextPrimary)
    }
}

@Composable
fun DesktopSubsScreen(
    subs: List<DesktopSubscription>,
    isBusy: Boolean,
    onBack: () -> Unit,
    onAdd: (String, String) -> Unit,
    onRefresh: (DesktopSubscription) -> Unit,
    onDelete: (DesktopSubscription) -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Subscriptions", onBack)
        if (isBusy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = OpenBoxColors.Connected)
        Row(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
            FilledTonalButton({ showAdd = true }, shape = RoundedCornerShape(24.dp), colors = ButtonDefaults.filledTonalButtonColors(OpenBoxColors.SoftAction, OpenBoxColors.TextPrimary)) {
                Icon(Icons.Default.Add, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Add subscription")
            }
        }
        CalmHairline()
        LazyColumn(Modifier.weight(1f)) {
            items(subs, key = { it.id }) { s ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, color = OpenBoxColors.TextPrimary)
                        Text(s.url, style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${s.profileCount} profile(s)", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.Connected)
                    }
                    IconButton({ onRefresh(s) }, enabled = !isBusy) { Icon(Icons.Outlined.Refresh, null, tint = OpenBoxColors.TextSecondary) }
                    IconButton({ onDelete(s) }) { Icon(Icons.Outlined.Delete, null, tint = OpenBoxColors.Error) }
                }
                CalmHairline()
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
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(url, { url = it }, label = { Text("https://... URL") }, singleLine = true)
                }
            },
            confirmButton = { Button({ onAdd(name, url); showAdd = false }, enabled = url.isNotBlank()) { Text("Add & Sync") } },
            dismissButton = { TextButton({ showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun DesktopRuleSetsScreen(isBusy: Boolean, onBack: () -> Unit, onUpdateRuleSets: () -> Unit) {
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Rule sets", onBack)
        if (isBusy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = OpenBoxColors.Connected)
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Binary .srs rule sets are bundled inside OpenBox Desktop so routing works offline instantly.", color = OpenBoxColors.TextSecondary)
            PrimaryPillButton(if (isBusy) "Updating…" else "Update rule sets online", onUpdateRuleSets, enabled = !isBusy)
        }
    }
}

@Composable
fun DesktopLogsScreen(logs: List<String>, onBack: () -> Unit, onCopy: (String) -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader("Connection logs", onBack) {
            IconButton({ onCopy(logs.joinToString("\n")) }, enabled = logs.isNotEmpty()) { Icon(Icons.Outlined.ContentCopy, "Copy", tint = OpenBoxColors.TextSecondary) }
            IconButton(onClear, enabled = logs.isNotEmpty()) { Icon(Icons.Outlined.DeleteSweep, "Clear", tint = OpenBoxColors.TextSecondary) }
        }
        CalmHairline()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(20.dp, 12.dp)) {
            items(logs) { line ->
                val c = when {
                    line.contains("ERROR", true) || line.contains("failed", true) -> OpenBoxColors.Error
                    line.contains("tunnel established", true) -> OpenBoxColors.Connected
                    else -> OpenBoxColors.TextSecondary
                }
                Text(line, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = c, modifier = Modifier.padding(vertical = 2.dp))
            }
        }
    }
}

@Composable
fun DesktopShareDialog(profile: DesktopProfile, rawOvpn: String, sbJson: String, onCopy: (String) -> Unit, onDismiss: () -> Unit) {
    var tab by remember { mutableStateOf("qr") }
    val qr = remember(profile.ovpnUri) { QrDesktop.generate(profile.ovpnUri, 512) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpenBoxColors.SurfaceElevated,
        title = { Text(profile.name) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ tab = "qr" }) { Text("QR") }
                    TextButton({ tab = "uri" }) { Text("ovpn://") }
                    TextButton({ tab = "json" }) { Text("sing-box") }
                }
                when (tab) {
                    "qr" -> if (qr != null) Image(qr, "QR", Modifier.size(210.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(6.dp))
                    "uri" -> Text(profile.ovpnUri, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    "json" -> Text(sbJson, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ onCopy(profile.ovpnUri) }, Modifier.weight(1f)) { Text("Copy Link") }
                    OutlinedButton({ onCopy(rawOvpn) }, Modifier.weight(1f)) { Text("Copy .ovpn") }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } }
    )
}

@Composable
fun DesktopEditDialog(profile: DesktopProfile, initUser: String, initPass: String, onSave: (String, String, String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(profile.name) }
    var group by remember { mutableStateOf(profile.group) }
    var user by remember { mutableStateOf(initUser) }
    var pass by remember { mutableStateOf(initPass) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OpenBoxColors.SurfaceElevated,
        title = { Text("Edit Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(group, { group = it }, label = { Text("Group") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button({ onSave(name, group, user, pass); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } }
    )
}
