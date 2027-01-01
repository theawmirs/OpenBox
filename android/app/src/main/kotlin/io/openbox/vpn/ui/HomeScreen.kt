package io.openbox.vpn.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.openbox.vpn.BuildConfig
import io.openbox.vpn.R
import io.openbox.vpn.core.ByteFormat
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.core.SidecarProfileCodec
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.data.LiveTrafficState
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.data.TrafficSnapshot
import io.openbox.vpn.data.VpnConnectionState
import io.openbox.vpn.ui.theme.OpenBoxColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    activeProfile: OpenBoxProfile?,
    settings: AppSettings,
    vpnState: VpnConnectionState,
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
    val isProxyMode = settings.connectionMode == ConnectionMode.PROXY
    val lanIp = remember(isProxyMode, settings.allowLanProxy, vpnState) {
        if (isProxyMode && settings.allowLanProxy) localLanIpv4() else null
    }
    val proxyAddr = remember(settings.proxyPort, settings.allowLanProxy, lanIp) {
        val host = if (settings.allowLanProxy && !lanIp.isNullOrBlank()) lanIp else "127.0.0.1"
        "$host:${settings.proxyPort}"
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vpnState) {
        if (vpnState is VpnConnectionState.Connected) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val isConnected = vpnState is VpnConnectionState.Connected
    val isConnecting = vpnState is VpnConnectionState.Connecting
    val isError = vpnState is VpnConnectionState.Error

    val badgeTint by animateColorAsState(
        targetValue = when {
            isConnected -> OpenBoxColors.ConnectedTint
            isConnecting -> OpenBoxColors.ConnectingTint
            isError -> OpenBoxColors.ErrorTint
            else -> OpenBoxColors.DisconnectedTint
        },
        animationSpec = tween(260),
        label = "badgeTint"
    )
    val badgeIconColor by animateColorAsState(
        targetValue = when {
            isConnected -> OpenBoxColors.Connected
            isConnecting -> OpenBoxColors.Connecting
            isError -> OpenBoxColors.Error
            else -> OpenBoxColors.TextSecondary
        },
        animationSpec = tween(260),
        label = "badgeIcon"
    )

    val pulseTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isConnecting) 1.24f else 1f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "pulseScale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = if (isConnecting) 0.08f else 0f,
        animationSpec = infiniteRepeatable(tween(950), RepeatMode.Reverse),
        label = "pulseAlpha"
    )

    val headline = when (vpnState) {
        VpnConnectionState.Disconnected -> "Disconnected"
        is VpnConnectionState.Connecting -> "Connecting…"
        is VpnConnectionState.Connected -> if (isProxyMode) "Proxy active" else "Connected"
        is VpnConnectionState.Error -> "Connection failed"
    }
    val subtitle = when (vpnState) {
        VpnConnectionState.Disconnected -> if (isProxyMode) {
            "Proxy mode ready on $proxyAddr."
        } else {
            "OpenBox isn't routing traffic."
        }
        is VpnConnectionState.Connecting -> if (isProxyMode) {
            "Starting local proxy via ${vpnState.profileName}…"
        } else {
            val engLabel = activeProfile?.let { SidecarProfileCodec.detectEngine(it.ovpnUri).label } ?: "VPN"
            "Establishing $engLabel tunnel to ${vpnState.profileName}…"
        }
        is VpnConnectionState.Connected -> {
            val elapsed = ((nowMs - vpnState.sinceMs) / 1000L).coerceAtLeast(0L)
            val m = elapsed / 60
            val s = elapsed % 60
            "${vpnState.profileName} • %02d:%02d".format(m, s)
        }
        is VpnConnectionState.Error -> vpnState.message
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
            .verticalScroll(rememberScrollState())
    ) {
        // Minimal brand header (tight top spacing — Scaffold already handles status bar inset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(OpenBoxColors.PrimaryPill),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_openbox_mark),
                    contentDescription = "OpenBox",
                    tint = OpenBoxColors.Canvas,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "OpenBox",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = OpenBoxColors.TextPrimary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (BuildConfig.HAS_LIBBOX) "v${BuildConfig.VERSION_NAME}" else "preview",
                style = MaterialTheme.typography.labelSmall,
                color = OpenBoxColors.TextMuted
            )
        }

        Spacer(Modifier.height(20.dp))

        // Hero status block
        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                if (isConnecting) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .scale(pulseScale)
                            .alpha(pulseAlpha)
                            .clip(RoundedCornerShape(16.dp))
                            .background(OpenBoxColors.Connecting)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(badgeTint),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = badgeIconColor,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Text(
                text = headline,
                style = MaterialTheme.typography.displaySmall,
                color = if (isConnected) OpenBoxColors.Connected else OpenBoxColors.TextPrimary
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isError) OpenBoxColors.Error else OpenBoxColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = if (isError) Modifier.clickable { onOpenLogs() } else Modifier
            )

            // Compact live metadata pills when a profile is selected
            if (activeProfile != null && !isError) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaPill(activeProfile.proto.uppercase())
                    if (isProxyMode) {
                        MetaPill(if (settings.allowLanProxy) "LAN :${settings.proxyPort}" else "Proxy :${settings.proxyPort}")
                    } else {
                        MetaPill(settings.routingMode.label.replace("Bypass LAN & Iran", "Bypass Iran"))
                    }
                    val ms = activeProfile.lastLatencyMs
                    if (ms != null) {
                        val pingColor = OpenBoxColors.latencyColor(ms)
                        MetaPill(
                            text = if (ms < 0) "timeout" else "$ms ms",
                            color = pingColor,
                            dotColor = pingColor
                        )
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "↑ ${ByteFormat.speed(liveTraffic.upSpeedBps)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = OpenBoxColors.TextPrimary
                            )
                            Text(
                                "Out: ${ByteFormat.bytes(liveTraffic.sessionUpBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenBoxColors.TextSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "↓ ${ByteFormat.speed(liveTraffic.downSpeedBps)}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = OpenBoxColors.Connected
                            )
                            Text(
                                "In: ${ByteFormat.bytes(liveTraffic.sessionDownBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenBoxColors.TextSecondary
                            )
                        }
                    }

                    CalmHairline()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Exit IP", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                            Text(
                                text = liveTraffic.exitIp.ifBlank { "Checking…" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (liveTraffic.exitIp.isNotBlank()) OpenBoxColors.Connected else OpenBoxColors.TextSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Endpoint", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                            val fallbackEp = activeProfile?.let { "${it.server}:${it.port}" }.orEmpty()
                            Text(
                                text = liveTraffic.endpointAddr.ifBlank { fallbackEp },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = OpenBoxColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                                Text(
                                    text = proxyAddr,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = OpenBoxColors.Connected
                                )
                            }
                            Text(
                                text = "Tap to copy",
                                style = MaterialTheme.typography.labelSmall,
                                color = OpenBoxColors.TextSecondary
                            )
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
                containerColor = when {
                    isConnected -> OpenBoxColors.SurfaceElevated
                    isConnecting -> OpenBoxColors.SurfaceElevated
                    else -> OpenBoxColors.PrimaryPill
                },
                contentColor = when {
                    isConnected -> OpenBoxColors.TextPrimary
                    isConnecting -> OpenBoxColors.TextPrimary
                    else -> OpenBoxColors.PrimaryPillContent
                },
                border = if (isConnected || isConnecting) BorderStroke(1.dp, OpenBoxColors.Hairline) else null,
                onClick = onToggleConnect
            )
        }

        Spacer(Modifier.height(22.dp))

        // Clean hairline navigation rows (no nested cards, no bottom bar)
        CalmHairline()
        NavRow(
            title = "Profile",
            subtitle = activeProfile?.name ?: "Tap to add an OpenVPN profile",
            icon = Icons.Outlined.AccountCircle,
            onClick = onOpenProfiles
        )
        CalmHairline()
        val splitLabel = when (settings.splitTunnelMode) {
            SplitTunnelMode.OFF -> "All apps"
            SplitTunnelMode.INCLUDE -> "${settings.splitTunnelPackages.size} selected"
            SplitTunnelMode.EXCLUDE -> "${settings.splitTunnelPackages.size} bypassed"
        }
        NavRow(
            title = "Routing",
            subtitle = "${settings.routingMode.label} • ${if (isProxyMode) "Proxy :${settings.proxyPort}" else splitLabel}",
            icon = Icons.AutoMirrored.Outlined.AltRoute,
            onClick = onOpenRouting
        )
        CalmHairline()
        val totalToday = trafficSnapshot.today.totalBytes
        NavRow(
            title = "Data usage",
            subtitle = "Today: ${ByteFormat.bytes(totalToday)} • All time: ${ByteFormat.bytes(trafficSnapshot.allTime.totalBytes)}",
            icon = Icons.Outlined.DataUsage,
            onClick = onOpenDataUsage
        )
        CalmHairline()
        NavRow(
            title = "Settings",
            subtitle = listOfNotNull(
                if (settings.splitDns) "Split DNS" else "Single DNS",
                if (settings.blockAds) "Adblock" else null,
                if (settings.enableIpv6) "IPv6" else "IPv4 only"
            ).joinToString(" • "),
            icon = Icons.Outlined.Settings,
            onClick = onOpenSettings
        )
        CalmHairline()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MetaPill(
    text: String,
    color: androidx.compose.ui.graphics.Color = OpenBoxColors.TextSecondary,
    dotColor: androidx.compose.ui.graphics.Color? = null
) {
    Surface(
        color = OpenBoxColors.Surface,
        shape = RoundedCornerShape(99.dp),
        border = BorderStroke(1.dp, OpenBoxColors.Hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = color
            )
        }
    }
}
