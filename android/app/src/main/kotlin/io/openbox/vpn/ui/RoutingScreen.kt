package io.openbox.vpn.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.openbox.vpn.core.RoutingMode
import io.openbox.vpn.data.AppSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoutingScreen(
    settings: AppSettings,
    isBusy: Boolean,
    onUpdateRuleSets: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(title = { Text("Routing & DNS") })
        if (isBusy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Routing Mode", style = MaterialTheme.typography.titleSmall)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RoutingMode.entries.chunked(2).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row.forEach { mode ->
                            FilterChip(
                                selected = settings.routingMode == mode,
                                onClick = { onUpdate { it.copy(routingMode = mode) } },
                                label = { Text(mode.label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            ToggleRow(
                title = "Block Ads (geosite-category-ads-all)",
                subtitle = "Drops ad domains with reject action before routing.",
                checked = settings.blockAds,
                onChecked = { v -> onUpdate { it.copy(blockAds = v) } }
            )
            ToggleRow(
                title = "Split DNS",
                subtitle = "Resolve bypassed/Iran domains via direct DNS, others through OpenVPN.",
                checked = settings.splitDns,
                onChecked = { v -> onUpdate { it.copy(splitDns = v) } }
            )
            ToggleRow(
                title = "Enable IPv6",
                subtitle = "Keep off for IPv4-only OpenVPN servers to prevent reconnect loops.",
                checked = settings.enableIpv6,
                onChecked = { v -> onUpdate { it.copy(enableIpv6 = v) } }
            )

            HorizontalDivider()
            Text("DNS Servers", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = settings.remoteDns,
                    onValueChange = { v -> onUpdate { it.copy(remoteDns = v) } },
                    label = { Text("Remote DNS (tunnel)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = settings.directDns,
                    onValueChange = { v -> onUpdate { it.copy(directDns = v) } },
                    label = { Text("Direct DNS") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            HorizontalDivider()
            Text("Custom Domain Rules", style = MaterialTheme.typography.titleSmall)
            Text(
                "One per line. Prefixes: full:example.com, keyword:bank, domain:ir (or bare suffix).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedTextField(
                value = settings.proxyDomainsText,
                onValueChange = { v -> onUpdate { it.copy(proxyDomainsText = v) } },
                label = { Text("Force Proxy Domains (highest priority)") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6
            )
            OutlinedTextField(
                value = settings.directDomainsText,
                onValueChange = { v -> onUpdate { it.copy(directDomainsText = v) } },
                label = { Text("Force Direct Domains") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6
            )

            HorizontalDivider()
            Text("Custom IP / CIDR Rules", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = settings.proxyCidrsText,
                onValueChange = { v -> onUpdate { it.copy(proxyCidrsText = v) } },
                label = { Text("Force Proxy CIDRs") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 5
            )
            OutlinedTextField(
                value = settings.directCidrsText,
                onValueChange = { v -> onUpdate { it.copy(directCidrsText = v) } },
                label = { Text("Force Direct CIDRs") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 5
            )

            HorizontalDivider()
            Text("Rule-Set (.srs) Files (Bundled Offline)", style = MaterialTheme.typography.titleSmall)
            Text(
                "Bundled inside the app so VPN starts offline without downloading from GitHub.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onUpdateRuleSets,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Update Rule Sets Online")
            }
            OutlinedTextField(
                value = settings.geoSiteIrUrl,
                onValueChange = { v -> onUpdate { it.copy(geoSiteIrUrl = v) } },
                label = { Text("geosite-ir.srs URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.geoIpIrUrl,
                onValueChange = { v -> onUpdate { it.copy(geoIpIrUrl = v) } },
                label = { Text("geoip-ir.srs URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.geoSiteAdsUrl,
                onValueChange = { v -> onUpdate { it.copy(geoSiteAdsUrl = v) } },
                label = { Text("geosite-ads.srs URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.geoSitePrivateUrl,
                onValueChange = { v -> onUpdate { it.copy(geoSitePrivateUrl = v) } },
                label = { Text("geosite-private.srs URL") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
