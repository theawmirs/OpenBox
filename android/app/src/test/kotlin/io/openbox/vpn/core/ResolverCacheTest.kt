package io.openbox.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ResolverCacheTest {

    @Test
    fun savesLoadsMergesAndExportsResolversByNetwork() {
        val dir = Files.createTempDirectory("openbox-res-cache").toFile()
        try {
            val file = File(dir, "resolver_cache.json")
            val r1 = DnsScanResult("1.1.1.1", 53, 45, reachable = true, responseBytes = 128, score = 90, note = "TXT • 128B")
            val r2 = DnsScanResult("8.8.8.8", 853, 70, reachable = true, responseBytes = 160, score = 82, note = "DoT • 160B")

            assertEquals(1, ResolverCache.saveNetwork(file, "Irancell", listOf(r1), DnsScanTransport.UDP))
            assertEquals(2, ResolverCache.saveNetwork(file, "Irancell", listOf(r2), DnsScanTransport.DOT, merge = true))
            val loaded = ResolverCache.loadNetwork(file, "Irancell")
            assertEquals(2, loaded.size)
            assertEquals("1.1.1.1", loaded[0].ip)
            assertEquals(128, loaded[0].responseBytes)
            assertTrue("Irancell" in ResolverCache.labels(file))

            val txt = ResolverCache.exportTxt(loaded.map { it.ip }, 853, includePort = true, networkLabel = "Irancell")
            val parsed = ResolverCache.parseImportTxt(txt)
            assertEquals(listOf("1.1.1.1", "8.8.8.8"), parsed)

            ResolverCache.deleteNetwork(file, "Irancell")
            assertTrue(ResolverCache.loadNetwork(file, "Irancell").isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun buildsAutoRotatePoolForDnsttNoizAndVayDns() {
        val eng = EngineSettings(
            dnstt = DnsttSettings(transport = "udp", resolver = "1.1.1.1:53\n8.8.8.8:53\n9.9.9.9:53")
        )
        assertEquals(listOf("1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"), eng.dnstt.parsedResolvers())

        val cfgJson = """{"domain":"t.example.com","pubkey":"abcd","transport":"udp","resolver":"1.1.1.1:53"}"""
        val uri = SidecarProfileCodec.encodeEnvelope(EngineType.DNSTT, "Test", "DNS", cfgJson)
        val dir = Files.createTempDirectory("openbox-sidecar-pool").toFile()
        try {
            val spec = SidecarProfileCodec.prepareLaunchSpec(uri, dir, 10999, engineSettings = eng)
            assertEquals(1, spec.resolverArgIndex)
            assertEquals(listOf("1.1.1.1:53", "8.8.8.8:53", "9.9.9.9:53"), spec.resolverPool)
            assertEquals("1.1.1.1:53", spec.args[spec.resolverArgIndex])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun bundledResolverPoolIsLargeUniqueAndPublicOnly() {
        val raw = File("src/main/assets/resolvers/default_resolvers.txt").readText(Charsets.UTF_8)
        DnsScanner.registerBundledPoolFromText(raw)
        val pool = DnsScanner.defaultResolvers()
        assertTrue("Expected >3000 resolvers, got ${pool.size}", pool.size > 3000)
        assertEquals(pool.size, pool.toSet().size)
        assertTrue(pool.none { it.startsWith("10.") || it.startsWith("127.") || it.startsWith("192.168.") })
    }
}
