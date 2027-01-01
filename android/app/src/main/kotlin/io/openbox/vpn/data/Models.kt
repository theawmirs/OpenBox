package io.openbox.vpn.data

import io.openbox.vpn.core.AppThemeMode
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.core.EngineSettings
import io.openbox.vpn.core.OpenBoxAuthClient
import io.openbox.vpn.core.ProfileSortMode
import io.openbox.vpn.core.RoutingMode
import io.openbox.vpn.core.RoutingOptions
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.core.UpdateChecker

data class OpenBoxProfile(
    val id: String,
    val name: String,
    val group: String,
    val server: String,
    val port: Int,
    val proto: String,
    val ovpnUri: String,
    val subscriptionId: String? = null,
    val lastLatencyMs: Int? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val isSystem: Boolean
        get() = subscriptionId == OpenBoxAuthClient.SYSTEM_SUBSCRIPTION_ID
}

data class SubscriptionItem(
    val id: String,
    val name: String,
    val url: String,
    val lastUpdatedAt: Long = 0L,
    val profileCount: Int = 0
)

sealed class VpnConnectionState {
    data object Disconnected : VpnConnectionState()
    data class Connecting(val profileName: String) : VpnConnectionState()
    data class Connected(val profileId: String, val profileName: String, val sinceMs: Long) : VpnConnectionState()
    data class Error(val message: String) : VpnConnectionState()
}

data class AppSettings(
    val connectionMode: ConnectionMode = ConnectionMode.VPN,
    val proxyPort: Int = 10808,
    val allowLanProxy: Boolean = false,
    val routingMode: RoutingMode = RoutingMode.BYPASS_IRAN,
    val blockAds: Boolean = false,
    val splitDns: Boolean = true,
    val enableIpv6: Boolean = false,
    val remoteDns: String = "1.1.1.1",
    val directDns: String = "8.8.8.8",
    val directDomainsText: String = "",
    val proxyDomainsText: String = "",
    val directCidrsText: String = "",
    val proxyCidrsText: String = "",
    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.OFF,
    val splitTunnelPackages: Set<String> = emptySet(),
    val geoSiteIrUrl: String = RoutingOptions.DEFAULT_GEOSITE_IR_URL,
    val geoIpIrUrl: String = RoutingOptions.DEFAULT_GEOIP_IR_URL,
    val geoSiteAdsUrl: String = RoutingOptions.DEFAULT_GEOSITE_ADS_URL,
    val geoSitePrivateUrl: String = RoutingOptions.DEFAULT_GEOSITE_PRIVATE_URL,
    val activeProfileId: String? = null,
    val profileSortMode: ProfileSortMode = ProfileSortMode.DEFAULT,
    val autoUpdateEnabled: Boolean = true,
    val updateManifestUrl: String = UpdateChecker.DEFAULT_MANIFEST_URL,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val engineSettings: EngineSettings = EngineSettings(),
    val authUsername: String = "",
    val authToken: String = ""
) {
    val isLoggedIn: Boolean get() = authToken.isNotBlank() && authUsername.isNotBlank()
    fun toRoutingOptions(localRuleSetPaths: Map<String, String> = emptyMap()): RoutingOptions = RoutingOptions(
        mode = routingMode,
        blockAds = blockAds,
        splitDns = splitDns,
        enableIpv6 = enableIpv6,
        remoteDns = remoteDns.trim().ifBlank { "1.1.1.1" },
        directDns = directDns.trim().ifBlank { "8.8.8.8" },
        directDomains = directDomainsText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") },
        proxyDomains = proxyDomainsText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") },
        directCidrs = directCidrsText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") },
        proxyCidrs = proxyCidrsText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") },
        splitTunnelMode = splitTunnelMode,
        splitTunnelPackages = splitTunnelPackages.toList(),
        localRuleSetPaths = localRuleSetPaths,
        proxyOnly = connectionMode == ConnectionMode.PROXY,
        proxyListenHost = if (allowLanProxy) "0.0.0.0" else "127.0.0.1",
        proxyPort = proxyPort.coerceIn(1024, 65535),
        geoSiteIrUrl = geoSiteIrUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOSITE_IR_URL },
        geoIpIrUrl = geoIpIrUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOIP_IR_URL },
        geoSiteAdsUrl = geoSiteAdsUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOSITE_ADS_URL },
        geoSitePrivateUrl = geoSitePrivateUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOSITE_PRIVATE_URL }
    )
}
