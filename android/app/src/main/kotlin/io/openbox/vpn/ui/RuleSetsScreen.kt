package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun RuleSetsScreen(
    settings: AppSettings,
    isBusy: Boolean,
    onBack: () -> Unit,
    onUpdateRuleSets: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = OpenBoxColors.Connected,
        unfocusedBorderColor = OpenBoxColors.Hairline,
        focusedTextColor = OpenBoxColors.TextPrimary,
        unfocusedTextColor = OpenBoxColors.TextPrimary
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Rule sets", onBack = onBack)
        if (isBusy) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = OpenBoxColors.Connected,
                trackColor = OpenBoxColors.SurfaceElevated
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Binary .srs rule sets are bundled inside OpenBox so VPN starts instantly even offline.",
                style = MaterialTheme.typography.bodyMedium,
                color = OpenBoxColors.TextSecondary
            )

            PrimaryPillButton(
                text = if (isBusy) "Updating…" else "Update rule sets online",
                enabled = !isBusy,
                onClick = onUpdateRuleSets
            )

            OutlinedTextField(
                value = settings.geoSiteIrUrl,
                onValueChange = { v -> onUpdate { it.copy(geoSiteIrUrl = v) } },
                label = { Text("geosite-ir.srs URL") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.geoIpIrUrl,
                onValueChange = { v -> onUpdate { it.copy(geoIpIrUrl = v) } },
                label = { Text("geoip-ir.srs URL") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.geoSiteAdsUrl,
                onValueChange = { v -> onUpdate { it.copy(geoSiteAdsUrl = v) } },
                label = { Text("geosite-ads.srs URL") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.geoSitePrivateUrl,
                onValueChange = { v -> onUpdate { it.copy(geoSitePrivateUrl = v) } },
                label = { Text("geosite-private.srs URL") },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
