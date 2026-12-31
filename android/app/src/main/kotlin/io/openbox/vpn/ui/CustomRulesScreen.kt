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
fun CustomRulesScreen(
    settings: AppSettings,
    onBack: () -> Unit,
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
        SubScreenHeader(title = "Custom rules", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "One entry per line. Domain prefixes: full:example.com, keyword:bank, domain:ir (or bare suffix).",
                style = MaterialTheme.typography.bodySmall,
                color = OpenBoxColors.TextSecondary
            )

            OutlinedTextField(
                value = settings.proxyDomainsText,
                onValueChange = { v -> onUpdate { it.copy(proxyDomainsText = v) } },
                label = { Text("Force proxy domains") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.directDomainsText,
                onValueChange = { v -> onUpdate { it.copy(directDomainsText = v) } },
                label = { Text("Force direct domains") },
                minLines = 3,
                maxLines = 6,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.proxyCidrsText,
                onValueChange = { v -> onUpdate { it.copy(proxyCidrsText = v) } },
                label = { Text("Force proxy CIDRs") },
                minLines = 2,
                maxLines = 5,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = settings.directCidrsText,
                onValueChange = { v -> onUpdate { it.copy(directCidrsText = v) } },
                label = { Text("Force direct CIDRs") },
                minLines = 2,
                maxLines = 5,
                shape = RoundedCornerShape(10.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(16.dp))
        }
    }
}
