package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun DnsPrivacyScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "DNS & Privacy", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            CalmSwitchRow(
                title = "Split DNS",
                subtitle = "Resolve bypassed/Iran domains via direct DNS, others through OpenVPN.",
                checked = settings.splitDns,
                onCheckedChange = { v -> onUpdate { it.copy(splitDns = v) } }
            )
            CalmHairline()
            CalmSwitchRow(
                title = "Block ads",
                subtitle = "Drop known ad domains using geosite-category-ads-all.",
                checked = settings.blockAds,
                onCheckedChange = { v -> onUpdate { it.copy(blockAds = v) } }
            )
            CalmHairline()
            CalmSwitchRow(
                title = "Enable IPv6",
                subtitle = "Keep off for IPv4-only OpenVPN servers for faster, cleaner connects.",
                checked = settings.enableIpv6,
                onCheckedChange = { v -> onUpdate { it.copy(enableIpv6 = v) } }
            )
            CalmHairline()

            Spacer(Modifier.height(10.dp))
            SectionLabel("DNS Servers")
            Column(
                modifier = Modifier.padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = settings.remoteDns,
                    onValueChange = { v -> onUpdate { it.copy(remoteDns = v) } },
                    label = { Text("Remote DNS (inside tunnel)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OpenBoxColors.Connected,
                        unfocusedBorderColor = OpenBoxColors.Hairline,
                        focusedTextColor = OpenBoxColors.TextPrimary,
                        unfocusedTextColor = OpenBoxColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = settings.directDns,
                    onValueChange = { v -> onUpdate { it.copy(directDns = v) } },
                    label = { Text("Direct DNS (bypassed traffic)") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = OpenBoxColors.Connected,
                        unfocusedBorderColor = OpenBoxColors.Hairline,
                        focusedTextColor = OpenBoxColors.TextPrimary,
                        unfocusedTextColor = OpenBoxColors.TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
