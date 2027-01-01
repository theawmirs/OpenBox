package io.openbox.desktop

import io.openbox.vpn.core.AppThemeMode
import io.openbox.vpn.core.EngineSettings
import io.openbox.vpn.core.OpenBoxAuthClient
import io.openbox.vpn.core.ProfileSortMode
import io.openbox.vpn.core.RoutingMode
import io.openbox.vpn.core.RoutingOptions
import io.openbox.vpn.core.UpdateChecker
import java.time.LocalDate

enum class DesktopConnectionMode(val id: String, val label: String, val description: String) {
    SYSTEM_PROXY(
        "proxy",
        "System Proxy (No Admin)",
        "Starts local SOCKS5/HTTP proxy on 127.0.0.1 and configures Windows system proxy."
    ),
    TUN(
        "tun",
        "TUN Full VPN (Admin)",
        "Routes all desktop traffic through a virtual interface. Requires Administrator privileges."
    )
}

// Default values ensure Kotlin generates no-arg constructors for Gson inside stripped jlink runtimes (no Unsafe).
data class DesktopProfile(
    val id: String = "",
    val name: String = "",
    val group: String = "Default",
    val server: String = "",
    val port: Int = 1194,
    val proto: String = "udp",
    val ovpnUri: String = "",
    val subscriptionId: String? = null,
    val lastLatencyMs: Int? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val isSystem: Boolean
        get() = subscriptionId == OpenBoxAuthClient.SYSTEM_SUBSCRIPTION_ID
}

data class DesktopSubscription(
    val id: String = "",
    val name: String = "",
    val url: String = "",
    val lastUpdatedAt: Long = 0L,
    val profileCount: Int = 0
)

data class DesktopSettings(
    val connectionMode: DesktopConnectionMode = DesktopConnectionMode.TUN,
    val proxyPort: Int = 10808,
    val allowLanProxy: Boolean = false,
    val clashApiPort: Int = 19090,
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
    fun toRoutingOptions(localRuleSetPaths: Map<String, String>): RoutingOptions = RoutingOptions(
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
        localRuleSetPaths = localRuleSetPaths,
        geoSiteIrUrl = geoSiteIrUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOSITE_IR_URL },
        geoIpIrUrl = geoIpIrUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOIP_IR_URL },
        geoSiteAdsUrl = geoSiteAdsUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOSITE_ADS_URL },
        geoSitePrivateUrl = geoSitePrivateUrl.trim().ifBlank { RoutingOptions.DEFAULT_GEOSITE_PRIVATE_URL }
    )
}

data class TrafficCounters(val upBytes: Long = 0L, val downBytes: Long = 0L) {
    val totalBytes: Long get() = upBytes + downBytes
}

data class TrafficSnapshot(
    val todayDate: String = LocalDate.now().toString(),
    val today: TrafficCounters = TrafficCounters(),
    val allTime: TrafficCounters = TrafficCounters(),
    val byProfile: Map<String, TrafficCounters> = emptyMap()
)

data class LiveTrafficState(
    val upSpeedBps: Long = 0L,
    val downSpeedBps: Long = 0L,
    val sessionUpBytes: Long = 0L,
    val sessionDownBytes: Long = 0L,
    val exitIp: String = "",
    val endpointAddr: String = ""
)

sealed class DesktopVpnState {
    data object Disconnected : DesktopVpnState()
    data class Connecting(val profileName: String) : DesktopVpnState()
    data class Connected(val profileId: String, val profileName: String, val sinceMs: Long) : DesktopVpnState()
    data class Error(val message: String) : DesktopVpnState()
}
