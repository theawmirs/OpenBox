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
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.openbox.vpn.BuildConfig
import io.openbox.vpn.core.AppThemeMode
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.core.UpdateState
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    subscriptionCount: Int,
    updateState: UpdateState,
    onBack: () -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onOpenConnectionMode: () -> Unit,
    onOpenEngineSettings: () -> Unit,
    onOpenRoutingMode: () -> Unit,
    onOpenVpnApps: () -> Unit,
    onOpenDnsPrivacy: () -> Unit,
    onOpenCustomRules: () -> Unit,
    onOpenSubscriptions: () -> Unit,
    onOpenDataUsage: () -> Unit,
    onOpenRuleSets: () -> Unit,
    onOpenLogs: () -> Unit,
    onOpenUpdates: () -> Unit,
    onOpenAccount: () -> Unit,
    systemProfileCount: Int = 0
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

    var showThemeDialog by remember { mutableStateOf(false) }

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
            SectionLabel("Account")
            NavRow(
                title = "OpenBox Account",
                subtitle = if (settings.isLoggedIn) "Signed in as ${settings.authUsername} • $systemProfileCount OpenBox profile(s)" else "Optional sign in to unlock OpenBox profiles",
                icon = Icons.Outlined.Person,
                onClick = onOpenAccount
            )
            Spacer(Modifier.height(6.dp))
            CalmHairline()
            Spacer(Modifier.height(6.dp))

            SectionLabel("Connection")
            NavRow(
                title = "Connection mode",
                subtitle = connModeSummary,
                icon = Icons.Outlined.Tune,
                onClick = onOpenConnectionMode
            )
            NavRow(
                title = "Engine settings & scanners",
                subtitle = "Google, 7 DNS engines, presets, DNS & GFE scanners",
                icon = Icons.Outlined.Dns,
                onClick = onOpenEngineSettings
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
                title = "Appearance",
                subtitle = when (settings.themeMode) {
                    AppThemeMode.SYSTEM -> "System default"
                    AppThemeMode.DARK -> "Dark"
                    AppThemeMode.LIGHT -> "Light"
                },
                icon = Icons.Outlined.Palette,
                onClick = { showThemeDialog = true }
            )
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
            val updateSubtitle = when (updateState) {
                is UpdateState.Available -> "Update available: v${updateState.info.version}"
                is UpdateState.Downloading -> "Downloading v${updateState.info.version}…"
                is UpdateState.ReadyToInstall -> "Ready to install v${updateState.info.version}"
                else -> "v${BuildConfig.VERSION_NAME} • Auto-check ${if (settings.autoUpdateEnabled) "on" else "off"}"
            }
            NavRow(
                title = "Updates",
                subtitle = updateSubtitle,
                icon = Icons.Outlined.SystemUpdate,
                onClick = onOpenUpdates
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

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = OpenBoxColors.SurfaceElevated,
            title = { Text("Appearance", color = OpenBoxColors.TextPrimary) },
            text = {
                Column {
                    AppThemeMode.entries.forEach { mode ->
                        RadioOptionRow(
                            title = mode.label,
                            subtitle = when (mode) {
                                AppThemeMode.SYSTEM -> "Match device theme"
                                AppThemeMode.DARK -> "Midnight Obsidian"
                                AppThemeMode.LIGHT -> "Clean light theme"
                            },
                            selected = settings.themeMode == mode,
                            onClick = {
                                onThemeModeChange(mode)
                                showThemeDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Close", color = OpenBoxColors.TextSecondary)
                }
            }
        )
    }
}
