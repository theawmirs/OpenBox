package io.openbox.vpn.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import io.openbox.vpn.core.AppThemeMode
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.core.EngineSettings
import io.openbox.vpn.core.ProfileSortMode
import io.openbox.vpn.core.RoutingMode
import io.openbox.vpn.core.RoutingOptions
import io.openbox.vpn.core.SplitTunnelMode
import io.openbox.vpn.core.UpdateChecker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "openbox_settings")

class SettingsRepository(private val context: Context) {
    private val gson = Gson()

    private object Keys {
        val CONNECTION_MODE = stringPreferencesKey("connection_mode")
        val PROXY_PORT = intPreferencesKey("proxy_port")
        val ALLOW_LAN_PROXY = booleanPreferencesKey("allow_lan_proxy")
        val ROUTING_MODE = stringPreferencesKey("routing_mode")
        val BLOCK_ADS = booleanPreferencesKey("block_ads")
        val SPLIT_DNS = booleanPreferencesKey("split_dns")
        val ENABLE_IPV6 = booleanPreferencesKey("enable_ipv6")
        val REMOTE_DNS = stringPreferencesKey("remote_dns")
        val DIRECT_DNS = stringPreferencesKey("direct_dns")
        val DIRECT_DOMAINS = stringPreferencesKey("direct_domains")
        val PROXY_DOMAINS = stringPreferencesKey("proxy_domains")
        val DIRECT_CIDRS = stringPreferencesKey("direct_cidrs")
        val PROXY_CIDRS = stringPreferencesKey("proxy_cidrs")
        val SPLIT_TUNNEL_MODE = stringPreferencesKey("split_tunnel_mode")
        val SPLIT_TUNNEL_PKGS = stringSetPreferencesKey("split_tunnel_pkgs")
        val GEOSITE_IR_URL = stringPreferencesKey("geosite_ir_url")
        val GEOIP_IR_URL = stringPreferencesKey("geoip_ir_url")
        val GEOSITE_ADS_URL = stringPreferencesKey("geosite_ads_url")
        val GEOSITE_PRIVATE_URL = stringPreferencesKey("geosite_private_url")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val PROFILE_SORT_MODE = stringPreferencesKey("profile_sort_mode")
        val AUTO_UPDATE_ENABLED = booleanPreferencesKey("auto_update_enabled")
        val UPDATE_MANIFEST_URL = stringPreferencesKey("update_manifest_url")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ENGINE_SETTINGS_JSON = stringPreferencesKey("engine_settings_json")
        val AUTH_USERNAME = stringPreferencesKey("auth_username")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
    }

    private fun decodeEngineSettings(json: String?): EngineSettings =
        if (json.isNullOrBlank()) EngineSettings()
        else runCatching { gson.fromJson(json, EngineSettings::class.java) }.getOrNull() ?: EngineSettings()

    private fun migrateLegacyIrUrl(stored: String?): String = when {
        stored.isNullOrBlank() -> RoutingOptions.DEFAULT_GEOSITE_IR_URL
        stored == "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-ir.srs" ->
            RoutingOptions.DEFAULT_GEOSITE_IR_URL
        else -> stored
    }

    private fun migrateLegacyDirectDns(stored: String?): String = when {
        stored.isNullOrBlank() || stored == "223.5.5.5" -> "8.8.8.8"
        else -> stored
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { p ->
        AppSettings(
            connectionMode = ConnectionMode.fromId(p[Keys.CONNECTION_MODE] ?: ConnectionMode.VPN.id),
            proxyPort = (p[Keys.PROXY_PORT] ?: 10808).coerceIn(1024, 65535),
            allowLanProxy = p[Keys.ALLOW_LAN_PROXY] ?: false,
            routingMode = RoutingMode.fromId(p[Keys.ROUTING_MODE] ?: RoutingMode.BYPASS_IRAN.id),
            blockAds = p[Keys.BLOCK_ADS] ?: false,
            splitDns = p[Keys.SPLIT_DNS] ?: true,
            enableIpv6 = p[Keys.ENABLE_IPV6] ?: false,
            remoteDns = p[Keys.REMOTE_DNS] ?: "1.1.1.1",
            directDns = migrateLegacyDirectDns(p[Keys.DIRECT_DNS]),
            directDomainsText = p[Keys.DIRECT_DOMAINS] ?: "",
            proxyDomainsText = p[Keys.PROXY_DOMAINS] ?: "",
            directCidrsText = p[Keys.DIRECT_CIDRS] ?: "",
            proxyCidrsText = p[Keys.PROXY_CIDRS] ?: "",
            splitTunnelMode = SplitTunnelMode.fromId(p[Keys.SPLIT_TUNNEL_MODE] ?: SplitTunnelMode.OFF.id),
            splitTunnelPackages = p[Keys.SPLIT_TUNNEL_PKGS] ?: emptySet(),
            geoSiteIrUrl = migrateLegacyIrUrl(p[Keys.GEOSITE_IR_URL]),
            geoIpIrUrl = p[Keys.GEOIP_IR_URL] ?: RoutingOptions.DEFAULT_GEOIP_IR_URL,
            geoSiteAdsUrl = p[Keys.GEOSITE_ADS_URL] ?: RoutingOptions.DEFAULT_GEOSITE_ADS_URL,
            geoSitePrivateUrl = p[Keys.GEOSITE_PRIVATE_URL] ?: RoutingOptions.DEFAULT_GEOSITE_PRIVATE_URL,
            activeProfileId = p[Keys.ACTIVE_PROFILE_ID],
            profileSortMode = ProfileSortMode.fromId(p[Keys.PROFILE_SORT_MODE]),
            autoUpdateEnabled = p[Keys.AUTO_UPDATE_ENABLED] ?: true,
            updateManifestUrl = p[Keys.UPDATE_MANIFEST_URL]?.takeIf { it.isNotBlank() } ?: UpdateChecker.DEFAULT_MANIFEST_URL,
            themeMode = AppThemeMode.fromId(p[Keys.THEME_MODE]),
            engineSettings = decodeEngineSettings(p[Keys.ENGINE_SETTINGS_JSON]),
            authUsername = p[Keys.AUTH_USERNAME].orEmpty(),
            authToken = p[Keys.AUTH_TOKEN].orEmpty()
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val current = AppSettings(
                connectionMode = ConnectionMode.fromId(p[Keys.CONNECTION_MODE] ?: ConnectionMode.VPN.id),
                proxyPort = (p[Keys.PROXY_PORT] ?: 10808).coerceIn(1024, 65535),
                allowLanProxy = p[Keys.ALLOW_LAN_PROXY] ?: false,
                routingMode = RoutingMode.fromId(p[Keys.ROUTING_MODE] ?: RoutingMode.BYPASS_IRAN.id),
                blockAds = p[Keys.BLOCK_ADS] ?: false,
                splitDns = p[Keys.SPLIT_DNS] ?: true,
                enableIpv6 = p[Keys.ENABLE_IPV6] ?: false,
                remoteDns = p[Keys.REMOTE_DNS] ?: "1.1.1.1",
                directDns = migrateLegacyDirectDns(p[Keys.DIRECT_DNS]),
                directDomainsText = p[Keys.DIRECT_DOMAINS] ?: "",
                proxyDomainsText = p[Keys.PROXY_DOMAINS] ?: "",
                directCidrsText = p[Keys.DIRECT_CIDRS] ?: "",
                proxyCidrsText = p[Keys.PROXY_CIDRS] ?: "",
                splitTunnelMode = SplitTunnelMode.fromId(p[Keys.SPLIT_TUNNEL_MODE] ?: SplitTunnelMode.OFF.id),
                splitTunnelPackages = p[Keys.SPLIT_TUNNEL_PKGS] ?: emptySet(),
                geoSiteIrUrl = migrateLegacyIrUrl(p[Keys.GEOSITE_IR_URL]),
                geoIpIrUrl = p[Keys.GEOIP_IR_URL] ?: RoutingOptions.DEFAULT_GEOIP_IR_URL,
                geoSiteAdsUrl = p[Keys.GEOSITE_ADS_URL] ?: RoutingOptions.DEFAULT_GEOSITE_ADS_URL,
                geoSitePrivateUrl = p[Keys.GEOSITE_PRIVATE_URL] ?: RoutingOptions.DEFAULT_GEOSITE_PRIVATE_URL,
                activeProfileId = p[Keys.ACTIVE_PROFILE_ID],
                profileSortMode = ProfileSortMode.fromId(p[Keys.PROFILE_SORT_MODE]),
                autoUpdateEnabled = p[Keys.AUTO_UPDATE_ENABLED] ?: true,
                updateManifestUrl = p[Keys.UPDATE_MANIFEST_URL]?.takeIf { it.isNotBlank() } ?: UpdateChecker.DEFAULT_MANIFEST_URL,
                themeMode = AppThemeMode.fromId(p[Keys.THEME_MODE]),
                engineSettings = decodeEngineSettings(p[Keys.ENGINE_SETTINGS_JSON]),
                authUsername = p[Keys.AUTH_USERNAME].orEmpty(),
                authToken = p[Keys.AUTH_TOKEN].orEmpty()
            )
            val next = transform(current)
            p[Keys.CONNECTION_MODE] = next.connectionMode.id
            p[Keys.PROXY_PORT] = next.proxyPort.coerceIn(1024, 65535)
            p[Keys.ALLOW_LAN_PROXY] = next.allowLanProxy
            p[Keys.ROUTING_MODE] = next.routingMode.id
            p[Keys.BLOCK_ADS] = next.blockAds
            p[Keys.SPLIT_DNS] = next.splitDns
            p[Keys.ENABLE_IPV6] = next.enableIpv6
            p[Keys.REMOTE_DNS] = next.remoteDns
            p[Keys.DIRECT_DNS] = next.directDns
            p[Keys.DIRECT_DOMAINS] = next.directDomainsText
            p[Keys.PROXY_DOMAINS] = next.proxyDomainsText
            p[Keys.DIRECT_CIDRS] = next.directCidrsText
            p[Keys.PROXY_CIDRS] = next.proxyCidrsText
            p[Keys.SPLIT_TUNNEL_MODE] = next.splitTunnelMode.id
            p[Keys.SPLIT_TUNNEL_PKGS] = next.splitTunnelPackages
            p[Keys.GEOSITE_IR_URL] = next.geoSiteIrUrl
            p[Keys.GEOIP_IR_URL] = next.geoIpIrUrl
            p[Keys.GEOSITE_ADS_URL] = next.geoSiteAdsUrl
            p[Keys.GEOSITE_PRIVATE_URL] = next.geoSitePrivateUrl
            if (next.activeProfileId != null) {
                p[Keys.ACTIVE_PROFILE_ID] = next.activeProfileId
            } else {
                p.remove(Keys.ACTIVE_PROFILE_ID)
            }
            p[Keys.PROFILE_SORT_MODE] = next.profileSortMode.id
            p[Keys.AUTO_UPDATE_ENABLED] = next.autoUpdateEnabled
            p[Keys.UPDATE_MANIFEST_URL] = next.updateManifestUrl.trim().ifBlank { UpdateChecker.DEFAULT_MANIFEST_URL }
            p[Keys.THEME_MODE] = next.themeMode.id
            p[Keys.ENGINE_SETTINGS_JSON] = gson.toJson(next.engineSettings)
            p[Keys.AUTH_USERNAME] = next.authUsername
            p[Keys.AUTH_TOKEN] = next.authToken
        }
    }
}
