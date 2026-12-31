package io.openbox.vpn.core

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SingBoxConfigBuilderTest {

    @Test
    fun buildsValidSingBox114ConfigWithDomainAndAppRouting() {
        val cfg = OvpnParser.parse(
            """
            client
            dev tun
            proto udp
            remote vpn.example.org 1194
            data-ciphers CHACHA20-POLY1305:AES-256-GCM
            auth SHA256
            <ca>
            -----BEGIN CERTIFICATE-----
            TEST
            -----END CERTIFICATE-----
            </ca>
            """.trimIndent()
        ).apply {
            username = "alice"
            password = "secret"
        }

        val json = SingBoxConfigBuilder.build(
            cfg,
            RoutingOptions(
                mode = RoutingMode.BYPASS_IRAN,
                blockAds = true,
                splitDns = true,
                directDomains = listOf("full:bank.ir", "digikala.com"),
                proxyDomains = listOf("keyword:telegram"),
                directCidrs = listOf("10.0.0.0/8"),
                splitTunnelMode = SplitTunnelMode.EXCLUDE,
                splitTunnelPackages = listOf("com.example.bank"),
                localRuleSetPaths = mapOf(
                    "geosite-ir" to "/data/local/geosite-ir.srs",
                    "geoip-ir" to "/data/local/geoip-ir.srs"
                )
            )
        )

        val root = JsonParser.parseString(json).asJsonObject
        val endpoint = root.getAsJsonArray("endpoints")[0].asJsonObject
        assertEquals("openvpn-client", endpoint.get("type").asString)
        assertEquals("ovpn-out", endpoint.get("tag").asString)
        assertEquals("tls", endpoint.get("mode").asString)
        assertEquals("alice", endpoint.get("username").asString)

        val tun = root.getAsJsonArray("inbounds")[0].asJsonObject
        assertEquals("tun", tun.get("type").asString)
        assertEquals("gvisor", tun.get("stack").asString)
        assertEquals(1400, tun.get("mtu").asInt)
        assertEquals(1, tun.getAsJsonArray("address").size())
        assertEquals("com.example.bank", tun.getAsJsonArray("exclude_package")[0].asString)

        val dns = root.getAsJsonObject("dns")
        assertEquals("ipv4_only", dns.get("strategy").asString)
        val dnsServers = dns.getAsJsonArray("servers")
        assertEquals("udp", dnsServers[0].asJsonObject.get("type").asString)
        assertEquals("ovpn-out", dnsServers[0].asJsonObject.get("detour").asString)
        assertEquals("8.8.8.8", dnsServers[1].asJsonObject.get("server").asString)

        val route = root.getAsJsonObject("route")
        assertEquals("dns-local", route.get("default_domain_resolver").asString)
        assertEquals("ovpn-out", route.get("final").asString)
        val ruleSets = route.getAsJsonArray("rule_set")
        assertNotNull(ruleSets)
        assertTrue(ruleSets.size() >= 4)
        val irRule = ruleSets.first { it.asJsonObject.get("tag").asString == "geoip-ir" }.asJsonObject
        assertEquals("local", irRule.get("type").asString)
        assertEquals("/data/local/geoip-ir.srs", irRule.get("path").asString)

        val rules = route.getAsJsonArray("rules")
        assertEquals("sniff", rules[0].asJsonObject.get("action").asString)
        assertEquals("hijack-dns", rules[1].asJsonObject.get("action").asString)
        assertEquals("reject", rules[2].asJsonObject.get("action").asString)
    }

    @Test
    fun buildsProxyOnlySocksHttpConfigWithoutTun() {
        val cfg = OvpnParser.parse(
            """
            client
            dev tun
            proto tcp
            remote proxy.example.org 443
            <ca>
            -----BEGIN CERTIFICATE-----
            TEST
            -----END CERTIFICATE-----
            </ca>
            """.trimIndent()
        )

        val json = SingBoxConfigBuilder.build(
            cfg,
            RoutingOptions(
                mode = RoutingMode.BYPASS_IRAN,
                proxyOnly = true,
                proxyListenHost = "0.0.0.0",
                proxyPort = 10809,
                probeHttpPort = 19001
            )
        )

        val root = JsonParser.parseString(json).asJsonObject
        val inbounds = root.getAsJsonArray("inbounds").map { it.asJsonObject }
        assertTrue(inbounds.none { it.get("type").asString == "tun" })

        val mixed = inbounds.first { it.get("type").asString == "mixed" }
        assertEquals("mixed-in", mixed.get("tag").asString)
        assertEquals("0.0.0.0", mixed.get("listen").asString)
        assertEquals(10809, mixed.get("listen_port").asInt)

        val probe = inbounds.first { it.get("tag").asString == "probe-in" }
        assertEquals("http", probe.get("type").asString)
        assertEquals(19001, probe.get("listen_port").asInt)

        val endpoint = root.getAsJsonArray("endpoints")[0].asJsonObject
        assertEquals("openvpn-client", endpoint.get("type").asString)
    }
}
