package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.ui.theme.OpenBoxColors
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections

@Composable
fun ConnectionModeScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onUpdate: ((AppSettings) -> AppSettings) -> Unit
) {
    var portText by remember(settings.proxyPort) { mutableStateOf(settings.proxyPort.toString()) }
    val parsedPort = portText.toIntOrNull()
    val portError = portText.isNotEmpty() && (parsedPort == null || parsedPort !in 1024..65535)
    val lanIp = remember(settings.allowLanProxy) { if (settings.allowLanProxy) localLanIpv4() else null }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(OpenBoxColors.Canvas)
    ) {
        SubScreenHeader(title = "Connection mode", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            SectionLabel("How OpenBox routes traffic")
            RadioOptionRow(
                title = "VPN",
                subtitle = "Route all apps or only selected apps through the Android VPN tunnel.",
                selected = settings.connectionMode == ConnectionMode.VPN,
                onClick = { onUpdate { it.copy(connectionMode = ConnectionMode.VPN) } }
            )
            RadioOptionRow(
                title = "Proxy (SOCKS5 / HTTP)",
                subtitle = "No VPN tunnel. Exposes a local SOCKS5 & HTTP proxy on this device.",
                selected = settings.connectionMode == ConnectionMode.PROXY,
                onClick = { onUpdate { it.copy(connectionMode = ConnectionMode.PROXY) } }
            )

            Spacer(Modifier.height(8.dp))
            CalmHairline()
            Spacer(Modifier.height(8.dp))

            SectionLabel("Local proxy settings")
            Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = portText,
                    onValueChange = { raw ->
                        if (raw.all { it.isDigit() } && raw.length <= 5) {
                            portText = raw
                        }
                    },
                    label = { Text("SOCKS5 / HTTP port") },
                    supportingText = {
                        Text(
                            if (portError) {
                                "Enter a valid port between 1024 and 65535"
                            } else {
                                "Default: 10808 (supports both SOCKS5 and HTTP)"
                            },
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
                    "Listening on $host:${settings.proxyPort} for Wi-Fi / hotspot devices."
                } else {
                    "Bind to 127.0.0.1 only (apps on this phone)."
                },
                checked = settings.allowLanProxy,
                onCheckedChange = { checked -> onUpdate { it.copy(allowLanProxy = checked) } }
            )

            Spacer(Modifier.height(8.dp))
            CalmHairline()
            Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
                Text(
                    text = "Reconnect after changing connection mode or proxy port.",
                    style = MaterialTheme.typography.bodySmall,
                    color = OpenBoxColors.TextMuted
                )
                if (settings.connectionMode == ConnectionMode.PROXY) {
                    Spacer(Modifier.height(8.dp))
                    val previewAddr = if (settings.allowLanProxy && !lanIp.isNullOrBlank()) {
                        "$lanIp:${settings.proxyPort}"
                    } else {
                        "127.0.0.1:${settings.proxyPort}"
                    }
                    Text(
                        text = "Endpoint: socks5://$previewAddr  •  http://$previewAddr",
                        style = MaterialTheme.typography.bodySmall,
                        color = OpenBoxColors.Connected
                    )
                }
            }
        }
    }
}

internal fun localLanIpv4(): String? = runCatching {
    val ifaces = Collections.list(NetworkInterface.getNetworkInterfaces())
    for (ni in ifaces) {
        if (!ni.isUp || ni.isLoopback) continue
        if (ni.name.startsWith("tun") || ni.name.startsWith("dummy")) continue
        for (addr in Collections.list(ni.inetAddresses)) {
            if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                return@runCatching addr.hostAddress
            }
        }
    }
    null
}.getOrNull()
