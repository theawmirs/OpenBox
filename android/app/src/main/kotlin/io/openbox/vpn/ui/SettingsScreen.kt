package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.AltRoute
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.openbox.vpn.BuildConfig
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    subscriptionCount: Int,
    onBack: () -> Unit,
    onOpenConnectionMode: () -> Unit,
    onOpenRoutingMode: () -> Unit,
    onOpenVpnApps: () -> Unit,
    onOpenDnsPrivacy: () -> Unit,
    onOpenCustomRules: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenDataUsage: () -> Unit,
    onOpenRuleSets: () -> Unit,
    onOpenLogs: () -> Unit
) {
    val connModeSummary = if (settings.connectionMode == ConnectionMode.PROXY) {
        val lan = if (settings.allowLanProxy) " • LAN" else ""
        "Proxy (SOCKS5 / HTTP) :${settings.proxyPort}$lan"
    } else {
        "VPN"
    }
    val splitSummary = if (settings.connectionMode == ConnectionMode.PROXY) {
        "VPN mode only"
    } else {
        when (settings.splitTunnelMode) {
            SplitTunnelMode.OFF -> "All apps"
            SplitTunnelMode.INCLUDE -> "Only ${settings.splitTunnelPackages.size} selected apps"
            SplitTunnelMode.EXCLUDE -> "Bypassing ${settings.splitTunnelPackages.size} apps"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Settings", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            SectionLabel("Connection")
            NavRow(
                title = "Connection mode",
                subtitle = connModeSummary,
                icon = Icons.Outlined.Tune,
                onClick = onOpenConnectionMode
            )
            NavRow(
                title = "Routing mode",
                subtitle = settings.routingMode.label,
                icon = Icons.AutoMirrored.Outlined.AltRoute,
                onClick = onOpenRoutingMode
            )
            NavRow(
                title = "VPN apps",
                subtitle = splitSummary,
                icon = Icons.Outlined.Apps,
                onClick = onOpenVpnApps
            )
            NavRow(
                title = "DNS & Privacy",
                subtitle = listOfNotNull(
                    if (settings.splitDns) "Split DNS" else "Single DNS",
                    if (settings.blockAds) "Adblock on" else null,
                    if (settings.enableIpv6) "IPv6" else "IPv4 only"
                ).joinToString(" • "),
                icon = Icons.Outlined.Dns,
                onClick = onOpenDnsPrivacy
            )
            NavRow(
                title = "Custom rules",
                subtitle = "Domains & CIDR overrides",
                icon = Icons.AutoMirrored.Outlined.Rule,
                onClick = onOpenCustomRules
            )

            Spacer(Modifier.height(6.dp))
            CalmHairline()
            Spacer(Modifier.height(6.dp))

            SectionLabel("Tools")
            NavRow(
                title = "Data usage",
                subtitle = "Session, daily & per-profile traffic",
                icon = Icons.Outlined.DataUsage,
                onClick = onOpenDataUsage
            )
            NavRow(
                title = "Subscriptions",
                subtitle = if (subscriptionCount == 0) "Manage https:// profile links" else "$subscriptionCount active",
                icon = Icons.Outlined.CloudSync,
                onClick = onOpenSubscriptions
            )
            NavRow(
                title = "Rule sets",
                subtitle = "Offline bundled .srs files",
                icon = Icons.Outlined.Layers,
                onClick = onOpenRuleSets
            )
            NavRow(
                title = "Connection logs",
                subtitle = "Troubleshoot connection issues",
                icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                onClick = onOpenLogs
            )

            Spacer(Modifier.height(28.dp))
            Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text(
                    "OpenBox ${BuildConfig.VERSION_NAME} • sing-box 1.14.12",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpenBoxColors.TextMuted
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "GNU GPLv3 open-source client",
                    style = MaterialTheme.typography.bodyMedium,
                    color = OpenBoxColors.TextSecondary
                )
            }
        }
    }
}
