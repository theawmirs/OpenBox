package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.openbox.vpn.core.RoutingMode
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors

@Composable
fun RoutingModeScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onSelect: (RoutingMode) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Routing mode", onBack = onBack)
        SectionLabel("Traffic routing")

        val options = listOf(
            Triple(
                RoutingMode.BYPASS_IRAN,
                "Bypass LAN & Iran",
                "Local network and Iranian domains/IPs go direct. Everything else uses OpenVPN."
            ),
            Triple(
                RoutingMode.BYPASS_LAN,
                "Bypass LAN",
                "Only local/private IP ranges go direct. All internet traffic uses OpenVPN."
            ),
            Triple(
                RoutingMode.GLOBAL,
                "Global (Proxy All)",
                "Send all device traffic through the OpenVPN tunnel."
            ),
            Triple(
                RoutingMode.CUSTOM,
                "Custom Rules",
                "Only apply your custom domain/CIDR rules; everything else uses OpenVPN."
            )
        )

        options.forEach { (mode, title, desc) ->
            RadioOptionRow(
                title = title,
                subtitle = desc,
                selected = settings.routingMode == mode,
                onClick = { onSelect(mode) }
            )
        }
    }
}
