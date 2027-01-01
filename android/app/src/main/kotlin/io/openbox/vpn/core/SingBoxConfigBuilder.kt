package io.openbox.vpn.core

import com.google.gson.GsonBuilder

enum class ConnectionMode(val id: String, val label: String) {
    VPN("vpn", "VPN"),
    PROXY("proxy", "Proxy (SOCKS5 / HTTP)");

    companion object {
        fun fromId(id: String): ConnectionMode =
            entries.firstOrNull { it.id == id } ?: VPN
    }
}

enum class RoutingMode(val id: String, val label: String) {
    GLOBAL("global", "Global (Proxy All)"),
    BYPASS_LAN("bypass-lan", "Bypass LAN"),
    BYPASS_IRAN("bypass-iran", "Bypass LAN & Iran"),
    CUSTOM("custom", "Custom Rules");

    companion object {
        fun fromId(id: String): RoutingMode =
            entries.firstOrNull { it.id == id } ?: BYPASS_IRAN
    }
}

enum class SplitTunnelMode(val id: String, val label: String) {
    OFF("off", "All Apps"),
    INCLUDE("include", "Only Selected Apps"),
    EXCLUDE("exclude", "Bypass Selected Apps");

    companion object {
        fun fromId(id: String): SplitTunnelMode =
            entries.firstOrNull { it.id == id } ?: OFF
    }
}

data class RoutingOptions(
    val mode: RoutingMode = RoutingMode.BYPASS_IRAN,
    val blockAds: Boolean = false,
    val splitDns: Boolean = true,
    val enableIpv6: Boolean = false,
    val tunMtu: Int = 1400,
    val remoteDns: String = "1.1.1.1",
    val directDns: String = "8.8.8.8",
    val directDomains: List<String> = emptyList(),
    val proxyDomains: List<String> = emptyList(),
    val directCidrs: List<String> = emptyList(),
    val proxyCidrs: List<String> = emptyList(),
    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.OFF,
    val splitTunnelPackages: List<String> = emptyList(),
    val localRuleSetPaths: Map<String, String> = emptyMap(),
    val logOutputPath: String? = null,
    val logLevel: String = "info",
    val probeHttpPort: Int = 0,
    val proxyOnly: Boolean = false,
    val proxyListenHost: String = "127.0.0.1",
    val proxyPort: Int = 10808,
    val geoSiteIrUrl: String = DEFAULT_GEOSITE_IR_URL,
    val geoIpIrUrl: String = DEFAULT_GEOIP_IR_URL,
    val geoSiteAdsUrl: String = DEFAULT_GEOSITE_ADS_URL,
    val geoSitePrivateUrl: String = DEFAULT_GEOSITE_PRIVATE_URL
) {
    companion object {
        const val DEFAULT_GEOSITE_IR_URL =
            "https://raw.githubusercontent.com/Chocolate4U/Iran-sing-box-rules/rule-set/geosite-ir.srs"
        const val DEFAULT_GEOIP_IR_URL =
            "https://raw.githubusercontent.com/Chocolate4U/Iran-sing-box-rules/rule-set/geoip-ir.srs"
        const val DEFAULT_GEOSITE_ADS_URL =
            "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-category-ads-all.srs"
        const val DEFAULT_GEOSITE_PRIVATE_URL =
            "https://raw.githubusercontent.com/SagerNet/sing-geosite/rule-set/geosite-private.srs"
    }
}

/**
 * Generates sing-box 1.14+ JSON configs using the native openvpn-client endpoint,
 * gvisor TUN stack, typed DNS servers, binary .srs rule sets, and modern route actions.
 */
object SingBoxConfigBuilder {
    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    fun build(cfg: OvpnConfig, opts: RoutingOptions = RoutingOptions()): String {
        require(cfg.remotes.isNotEmpty()) { "OpenVPN config has no remote endpoint" }
        return buildInternal(
            opts = opts,
            supportsUdp = true,
            endpoints = listOf(buildOpenVpnEndpoint(cfg)),
            outbounds = listOf(mapOf("type" to "direct", "tag" to "direct"))
        )
    }

    fun buildForSocksUpstream(
        socksPort: Int,
        supportsUdp: Boolean,
        opts: RoutingOptions = RoutingOptions()
    ): String {
        require(socksPort in 1..65535) { "Invalid local SOCKS5 port: $socksPort" }
        val socksOut = linkedMapOf<String, Any>(
            "type" to "socks",
            "tag" to "ovpn-out",
            "server" to "127.0.0.1",
            "server_port" to socksPort,
            "version" to "5"
        )
        if (!supportsUdp) {
            socksOut["network"] = "tcp"
        }
        return buildInternal(
            opts = opts,
            supportsUdp = supportsUdp,
            endpoints = emptyList(),
            outbounds = listOf(socksOut, mapOf("type" to "direct", "tag" to "direct"))
        )
    }

    private fun buildInternal(
        opts: RoutingOptions,
        supportsUdp: Boolean,
        endpoints: List<Map<String, Any>>,
        outbounds: List<Map<String, Any>>
    ): String {

        val tunAddresses = if (opts.enableIpv6) {
            listOf("172.18.0.1/30", "fdfe:dcba:9876::1/126")
        } else {
            listOf("172.18.0.1/30")
        }

        val tunInbound = linkedMapOf<String, Any>(
            "type" to "tun",
            "tag" to "tun-in",
            "address" to tunAddresses,
            "mtu" to opts.tunMtu.coerceIn(1280, 1500),
            "auto_route" to true,
            "strict_route" to true,
            "stack" to "gvisor"
        )
        when (opts.splitTunnelMode) {
            SplitTunnelMode.INCLUDE -> if (opts.splitTunnelPackages.isNotEmpty()) {
                tunInbound["include_package"] = opts.splitTunnelPackages.sorted()
            }
            SplitTunnelMode.EXCLUDE -> if (opts.splitTunnelPackages.isNotEmpty()) {
                tunInbound["exclude_package"] = opts.splitTunnelPackages.sorted()
            }
            SplitTunnelMode.OFF -> Unit
        }

        val ruleSets = mutableListOf<Map<String, Any>>()
        val routeRules = mutableListOf<Map<String, Any>>(
            mapOf("action" to "sniff", "sniffer" to listOf("http", "tls", "quic", "dns")),
            mapOf("protocol" to "dns", "action" to "hijack-dns")
        )
        val dnsRules = mutableListOf<Map<String, Any>>()

        if (!supportsUdp) {
            routeRules.add(mapOf("network" to listOf("udp"), "port" to listOf(443), "action" to "reject"))
        }

        if (opts.blockAds) {
            ruleSets.add(buildRuleSet("geosite-ads", opts.geoSiteAdsUrl, opts.localRuleSetPaths))
            routeRules.add(mapOf("rule_set" to listOf("geosite-ads"), "action" to "reject"))
            dnsRules.add(mapOf("rule_set" to listOf("geosite-ads"), "action" to "reject"))
        }

        // Custom proxy rules take priority over bypass rules.
        addDomainRule(opts.proxyDomains, "ovpn-out", "dns-remote", opts.splitDns, routeRules, dnsRules)
        val cleanProxyCidrs = opts.proxyCidrs.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanProxyCidrs.isNotEmpty()) {
            routeRules.add(mapOf("ip_cidr" to cleanProxyCidrs, "outbound" to "ovpn-out"))
        }

        addDomainRule(opts.directDomains, "direct", "dns-direct", opts.splitDns, routeRules, dnsRules)
        val cleanDirectCidrs = opts.directCidrs.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanDirectCidrs.isNotEmpty()) {
            routeRules.add(mapOf("ip_cidr" to cleanDirectCidrs, "outbound" to "direct"))
        }

        if (opts.mode == RoutingMode.BYPASS_LAN || opts.mode == RoutingMode.BYPASS_IRAN) {
            ruleSets.add(buildRuleSet("geosite-private", opts.geoSitePrivateUrl, opts.localRuleSetPaths))
            routeRules.add(mapOf("ip_is_private" to true, "outbound" to "direct"))
            routeRules.add(mapOf("rule_set" to listOf("geosite-private"), "outbound" to "direct"))
            if (opts.splitDns) {
                dnsRules.add(mapOf("rule_set" to listOf("geosite-private"), "server" to "dns-direct"))
            }
        }

        if (opts.mode == RoutingMode.BYPASS_IRAN) {
            ruleSets.add(buildRuleSet("geosite-ir", opts.geoSiteIrUrl, opts.localRuleSetPaths))
            ruleSets.add(buildRuleSet("geoip-ir", opts.geoIpIrUrl, opts.localRuleSetPaths))
            routeRules.add(mapOf("rule_set" to listOf("geosite-ir", "geoip-ir"), "outbound" to "direct"))
            if (opts.splitDns) {
                dnsRules.add(mapOf("rule_set" to listOf("geosite-ir"), "server" to "dns-direct"))
            }
        }

        val dnsServers = listOf(
            linkedMapOf<String, Any>(
                // Use TCP DNS over TCP-only sidecar tunnels (GooseRelayVPN / FlowDriver).
                "type" to if (supportsUdp) "udp" else "tcp",
                "tag" to "dns-remote",
                "server" to opts.remoteDns.ifBlank { "1.1.1.1" },
                "detour" to "ovpn-out"
            ),
            linkedMapOf<String, Any>(
                "type" to "udp",
                "tag" to "dns-direct",
                "server" to opts.directDns.ifBlank { "8.8.8.8" }
            ),
            linkedMapOf<String, Any>(
                "type" to "local",
                "tag" to "dns-local"
            )
        )

        val dnsConfig = linkedMapOf<String, Any>(
            "servers" to dnsServers,
            "rules" to dnsRules,
            "final" to "dns-remote"
        )
        if (!opts.enableIpv6) {
            dnsConfig["strategy"] = "ipv4_only"
        }

        val routeSection = linkedMapOf<String, Any>(
            "rules" to routeRules,
            "auto_detect_interface" to true,
            "default_domain_resolver" to "dns-local",
            "final" to "ovpn-out"
        )
        if (ruleSets.isNotEmpty()) {
            routeSection["rule_set"] = ruleSets
        }

        val logConfig = linkedMapOf<String, Any>(
            "level" to opts.logLevel.ifBlank { "info" },
            "timestamp" to true
        )
        if (!opts.logOutputPath.isNullOrBlank()) {
            logConfig["output"] = opts.logOutputPath
        }

        val inbounds = mutableListOf<Map<String, Any>>()
        if (opts.proxyOnly) {
            val listenHost = opts.proxyListenHost.trim().ifBlank { "127.0.0.1" }
            val mixedPort = opts.proxyPort.coerceIn(1024, 65535)
            inbounds.add(
                linkedMapOf(
                    "type" to "mixed",
                    "tag" to "mixed-in",
                    "listen" to listenHost,
                    "listen_port" to mixedPort
                )
            )
        } else {
            inbounds.add(tunInbound)
        }
        if (opts.probeHttpPort in 1..65535) {
            inbounds.add(
                linkedMapOf(
                    "type" to "http",
                    "tag" to "probe-in",
                    "listen" to "127.0.0.1",
                    "listen_port" to opts.probeHttpPort
                )
            )
            // Always route exit-IP probe through OpenVPN even in Bypass Iran mode.
            routeRules.add(mapOf("inbound" to listOf("probe-in"), "outbound" to "ovpn-out"))
        }

        val root = linkedMapOf<String, Any>(
            "log" to logConfig,
            "dns" to dnsConfig,
            "inbounds" to inbounds
        )
        if (endpoints.isNotEmpty()) {
            root["endpoints"] = endpoints
        }
        root["outbounds"] = outbounds
        root["route"] = routeSection
        return gson.toJson(root)
    }

    private fun buildOpenVpnEndpoint(cfg: OvpnConfig): Map<String, Any> {
        val mode = if (cfg.secret.isNotBlank() && cfg.ca.isBlank() && cfg.cert.isBlank()) {
            "static-key"
        } else {
            "tls"
        }
        val ep = linkedMapOf<String, Any>(
            "type" to "openvpn-client",
            "tag" to "ovpn-out",
            "mode" to mode
        )

        if (cfg.remotes.size == 1) {
            val r = cfg.remotes[0]
            ep["server"] = r.host
            ep["server_port"] = r.port
            ep["network"] = r.proto
        } else {
            ep["servers"] = cfg.remotes.map { r ->
                linkedMapOf("server" to r.host, "server_port" to r.port, "network" to r.proto)
            }
            if (cfg.remoteRandom) ep["remote_random"] = true
        }

        if (cfg.username.isNotEmpty()) ep["username"] = cfg.username
        if (cfg.password.isNotEmpty()) ep["password"] = cfg.password
        if (cfg.cipher.isNotEmpty()) ep["cipher"] = cfg.cipher
        if (cfg.dataCiphers.isNotEmpty()) ep["data_ciphers"] = cfg.dataCiphers
        if (cfg.dataCiphersFallback.isNotEmpty()) ep["data_ciphers_fallback"] = cfg.dataCiphersFallback
        if (cfg.auth.isNotEmpty()) ep["auth"] = cfg.auth
        if (cfg.mssFixDisabled) {
            ep["mss_fix_disabled"] = true
        } else if (cfg.mssFix > 0) {
            ep["mss_fix"] = cfg.mssFix
        }
        if (cfg.fragment > 0) ep["fragment"] = cfg.fragment
        if (cfg.compLzo.isNotEmpty()) ep["compression_lzo"] = cfg.compLzo
        if (cfg.compress.isNotEmpty()) ep["compression"] = cfg.compress
        if (cfg.allowCompression.isNotEmpty()) ep["allow_compression"] = cfg.allowCompression

        if (mode == "static-key") {
            ep["static_key"] = splitLines(cfg.secret)
            if (cfg.keyDirection.isNotEmpty()) ep["key_direction"] = cfg.keyDirection
            return ep
        }

        val tlsCfg = linkedMapOf<String, Any>()
        if (cfg.ca.isNotBlank()) tlsCfg["certificate"] = splitLines(cfg.ca)
        if (cfg.cert.isNotBlank()) tlsCfg["client_certificate"] = splitLines(cfg.cert)
        if (cfg.key.isNotBlank()) tlsCfg["client_key"] = splitLines(cfg.key)
        if (cfg.tlsVersionMin.isNotEmpty()) tlsCfg["version_min"] = cfg.tlsVersionMin
        if (cfg.tlsVersionMax.isNotEmpty()) tlsCfg["version_max"] = cfg.tlsVersionMax
        if (cfg.remoteCertTls.isNotEmpty()) tlsCfg["remote_certificate_tls"] = cfg.remoteCertTls

        when {
            cfg.tlsCryptV2.isNotBlank() -> tlsCfg["control_wrap"] = linkedMapOf(
                "type" to "tls-crypt-v2",
                "key" to splitLines(cfg.tlsCryptV2)
            )
            cfg.tlsCrypt.isNotBlank() -> tlsCfg["control_wrap"] = linkedMapOf(
                "type" to "tls-crypt",
                "key" to splitLines(cfg.tlsCrypt)
            )
            cfg.tlsAuth.isNotBlank() -> {
                val cw = linkedMapOf<String, Any>(
                    "type" to "tls-auth",
                    "key" to splitLines(cfg.tlsAuth)
                )
                if (cfg.keyDirection.isNotEmpty()) cw["direction"] = cfg.keyDirection
                tlsCfg["control_wrap"] = cw
            }
        }
        if (tlsCfg.isNotEmpty()) {
            ep["tls"] = tlsCfg
        }
        return ep
    }

    /**
     * Supports v2rayNG-style domain matcher prefixes:
     * - `full:example.com` -> exact `domain`
     * - `keyword:google`   -> `domain_keyword`
     * - `domain:ir` or bare `ir` -> `domain_suffix`
     */
    private fun addDomainRule(
        rawEntries: List<String>,
        outbound: String,
        dnsServer: String,
        splitDns: Boolean,
        routeRules: MutableList<Map<String, Any>>,
        dnsRules: MutableList<Map<String, Any>>
    ) {
        val exact = mutableListOf<String>()
        val suffix = mutableListOf<String>()
        val keyword = mutableListOf<String>()
        for (raw in rawEntries) {
            val e = raw.trim().lowercase()
            if (e.isEmpty() || e.startsWith("#")) continue
            when {
                e.startsWith("full:") -> exact.add(e.removePrefix("full:").trim())
                e.startsWith("keyword:") -> keyword.add(e.removePrefix("keyword:").trim())
                e.startsWith("domain:") -> suffix.add(e.removePrefix("domain:").trim())
                else -> suffix.add(e)
            }
        }
        val match = linkedMapOf<String, Any>()
        if (exact.isNotEmpty()) match["domain"] = exact
        if (suffix.isNotEmpty()) match["domain_suffix"] = suffix
        if (keyword.isNotEmpty()) match["domain_keyword"] = keyword
        if (match.isEmpty()) return

        routeRules.add(LinkedHashMap(match).apply { put("outbound", outbound) })
        if (splitDns) {
            dnsRules.add(LinkedHashMap(match).apply { put("server", dnsServer) })
        }
    }

    private fun buildRuleSet(
        tag: String,
        url: String,
        localPaths: Map<String, String>
    ): Map<String, Any> {
        val localPath = localPaths[tag]
        if (!localPath.isNullOrBlank()) {
            return linkedMapOf(
                "tag" to tag,
                "type" to "local",
                "format" to "binary",
                "path" to localPath
            )
        }
        return linkedMapOf(
            "tag" to tag,
            "type" to "remote",
            "format" to "binary",
            "url" to url,
            "download_detour" to "direct"
        )
    }

    private fun splitLines(s: String): List<String> =
        OvpnParser.normalizeNewlines(s).trim().split('\n').map { it.trim() }
}
