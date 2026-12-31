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
                splitTunnelPackages = listOf("com.example.bank")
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
        assertEquals("com.example.bank", tun.getAsJsonArray("exclude_package")[0].asString)

        val dnsServers = root.getAsJsonObject("dns").getAsJsonArray("servers")
        assertEquals("udp", dnsServers[0].asJsonObject.get("type").asString)
        assertEquals("ovpn-out", dnsServers[0].asJsonObject.get("detour").asString)

        val route = root.getAsJsonObject("route")
        assertEquals("dns-direct", route.get("default_domain_resolver").asString)
        assertEquals("ovpn-out", route.get("final").asString)
        val ruleSets = route.getAsJsonArray("rule_set")
        assertNotNull(ruleSets)
        assertTrue(ruleSets.size() >= 4)

        val rules = route.getAsJsonArray("rules")
        assertEquals("sniff", rules[0].asJsonObject.get("action").asString)
        assertEquals("hijack-dns", rules[1].asJsonObject.get("action").asString)
        assertEquals("reject", rules[2].asJsonObject.get("action").asString)
    }
}
