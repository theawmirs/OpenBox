package io.openbox.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OvpnParserTest {

    @Test
    fun parsesInlineBlocksAndMultipleRemotes() {
        val raw = """
            # Sample config
            client
            dev tun
            proto udp
            remote de1.example.com 1194
            remote de2.example.com 443 tcp-client
            remote-random
            data-ciphers CHACHA20-POLY1305:AES-256-GCM
            auth SHA256
            auth-user-pass
            mssfix 1400
            tls-version-min 1.2
            remote-cert-tls server
            key-direction 1
            <ca>
            -----BEGIN CERTIFICATE-----
            AAAA
            -----END CERTIFICATE-----
            </ca>
            <tls-auth>
            -----BEGIN OpenVPN Static key V1-----
            0011
            -----END OpenVPN Static key V1-----
            </tls-auth>
        """.trimIndent()

        val cfg = OvpnParser.parse(raw)
        assertEquals(2, cfg.remotes.size)
        assertEquals("de1.example.com", cfg.remotes[0].host)
        assertEquals(1194, cfg.remotes[0].port)
        assertEquals("udp", cfg.remotes[0].proto)
        assertEquals("de2.example.com", cfg.remotes[1].host)
        assertEquals(443, cfg.remotes[1].port)
        assertEquals("tcp", cfg.remotes[1].proto)
        assertTrue(cfg.remoteRandom)
        assertEquals(listOf("CHACHA20-POLY1305", "AES-256-GCM"), cfg.dataCiphers)
        assertEquals("SHA256", cfg.auth)
        assertTrue(cfg.authUserPass)
        assertEquals(1400, cfg.mssFix)
        assertEquals("1.2", cfg.tlsVersionMin)
        assertEquals("server", cfg.remoteCertTls)
        assertEquals("1", cfg.keyDirection)
        assertTrue(cfg.ca.contains("BEGIN CERTIFICATE"))
        assertTrue(cfg.tlsAuth.contains("OpenVPN Static key V1"))

        val rendered = OvpnParser.render(cfg)
        val reparsed = OvpnParser.parse(rendered)
        assertEquals(cfg.ca, reparsed.ca)
        assertEquals(cfg.tlsAuth, reparsed.tlsAuth)
        assertEquals("1", reparsed.keyDirection)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnclosedInlineBlock() {
        OvpnParser.parse("client\n<ca>\nabc\n")
    }
}
