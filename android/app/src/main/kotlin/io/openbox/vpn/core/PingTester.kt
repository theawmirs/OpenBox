package io.openbox.vpn.core

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom

/**
 * Real handshake latency tester:
 * - OpenVPN (without tls-auth/tls-crypt): sends P_CONTROL_HARD_RESET_CLIENT_V2 and validates server reset reply.
 * - OpenVPN (with tls-auth/tls-crypt): falls back to TCP connect RTT (server drops unauthenticated resets).
 * - Google-based (Skirk / GooseRelay / FlowDriver): real TLS + HTTP /generate_204 domain-fronting handshake.
 * - DNS-based (MasterDNS / CottonDNS / Soar / DNSTT / NoizDNS / VayDNS / Slipstream): real DNS query RTT against configured resolver.
 */
object PingTester {
    private val rng = SecureRandom()

    suspend fun measureTcpMs(host: String, port: Int, timeoutMs: Int = 2500): Int =
        withContext(Dispatchers.IO) {
            val start = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host, port), timeoutMs)
                }
                ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
            } catch (_: Exception) {
                -1
            }
        }

    suspend fun measureProfileHandshakeMs(
        storedUri: String,
        host: String,
        port: Int,
        proto: String,
        engineSettings: EngineSettings = EngineSettings(),
        timeoutMs: Int = 3000
    ): Int = withContext(Dispatchers.IO) {
        val engine = SidecarProfileCodec.detectEngine(storedUri)
        when (engine) {
            EngineType.OPENVPN -> measureOpenVpnHandshake(storedUri, host, port, proto, timeoutMs)
            EngineType.SKIRK -> {
                val ip = engineSettings.skirk.googleIp.trim().ifBlank { host.ifBlank { "216.239.38.120" } }
                val sni = "www.google.com"
                val checkHttp = engineSettings.skirk.routeMode != "direct"
                GoogleFrontScanner.probeSingleIp(ip, 443, sni, sni, checkHttp204 = checkHttp, timeoutMs = timeoutMs).rttMs
            }
            EngineType.GOOSE_RELAY -> {
                val parsed = runCatching { SidecarProfileCodec.parseEnvelope(storedUri) }.getOrNull()
                val cfgObj = parsed?.let { runCatching { JsonParser.parseString(it.configJson).asJsonObject }.getOrNull() }
                val cfgHost = cfgObj?.get("google_host")?.takeIf { it.isJsonPrimitive }?.asString
                val ip = engineSettings.goose.googleHost.trim().ifBlank { cfgHost.orEmpty().ifBlank { host } }
                val sni = engineSettings.goose.parsedSniList().firstOrNull() ?: "www.google.com"
                GoogleFrontScanner.probeSingleIp(ip, 443, sni, sni, checkHttp204 = true, timeoutMs = timeoutMs).rttMs
            }
            EngineType.FLOW_DRIVER -> {
                val parsed = runCatching { SidecarProfileCodec.parseEnvelope(storedUri) }.getOrNull()
                val cfgObj = parsed?.let { runCatching { JsonParser.parseString(it.configJson).asJsonObject }.getOrNull() }
                val tr = cfgObj?.getAsJsonObject("transport")
                val cfgTarget = tr?.get("TargetIP")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                val target = engineSettings.flow.targetIp.trim().ifBlank { cfgTarget }
                val ip = target.substringBefore(':').ifBlank { host }
                val tPort = target.substringAfter(':', "443").toIntOrNull() ?: 443
                val sni = engineSettings.flow.sni.trim().ifBlank {
                    tr?.get("SNI")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().ifBlank { "google.com" }
                }
                val hostHdr = engineSettings.flow.hostHeader.trim().ifBlank {
                    tr?.get("HostHeader")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty().ifBlank { "www.googleapis.com" }
                }
                GoogleFrontScanner.probeSingleIp(ip, tPort, sni, hostHdr, checkHttp204 = true, timeoutMs = timeoutMs).rttMs
            }
            EngineType.MASTER_DNS,
            EngineType.COTTEN_DNS,
            EngineType.SOAR,
            EngineType.DNSTT,
            EngineType.NOIZ_DNS,
            EngineType.VAY_DNS,
            EngineType.SLIPSTREAM -> {
                val resolver = when (engine) {
                    EngineType.MASTER_DNS -> engineSettings.masterDns.parsedResolvers().firstOrNull()
                    EngineType.COTTEN_DNS -> engineSettings.cottenDns.parsedResolvers().firstOrNull()
                    EngineType.SOAR -> engineSettings.soar.parsedResolvers().firstOrNull()
                    EngineType.DNSTT -> engineSettings.dnstt.resolver
                    EngineType.NOIZ_DNS -> engineSettings.noizDns.resolver
                    EngineType.VAY_DNS -> engineSettings.vayDns.resolver
                    EngineType.SLIPSTREAM -> engineSettings.slipstream.parsedResolvers().firstOrNull()
                    else -> null
                }.orEmpty().ifBlank { "1.1.1.1:53" }
                val ip = resolver.substringBefore("://").substringBefore(':').ifBlank { "1.1.1.1" }
                val rPort = resolver.substringAfterLast(':', "53").substringBefore('/').toIntOrNull() ?: 53
                val testDom = host.ifBlank { "v.whiteit.me" }
                val res = DnsScanner.scanOne(
                    ip,
                    DnsScanConfig(
                        mode = DnsScanMode.FAST,
                        transport = DnsScanTransport.UDP,
                        port = rPort,
                        testDomain = testDom,
                        timeoutMs = timeoutMs
                    )
                )
                res.rttMs
            }
        }
    }

    private fun measureOpenVpnHandshake(
        storedUri: String,
        host: String,
        port: Int,
        proto: String,
        timeoutMs: Int
    ): Int {
        val cfg = runCatching { OvpnUriCodec.decode(storedUri) }.getOrNull()
        val hasControlWrap = cfg != null && (
            cfg.tlsAuth.isNotBlank() || cfg.tlsCrypt.isNotBlank() || cfg.tlsCryptV2.isNotBlank()
            )
        val isUdp = proto.equals("udp", ignoreCase = true)

        if (hasControlWrap) {
            return if (isUdp) -1 else tcpConnectSync(host, port, timeoutMs)
        }
        val packet = buildHardResetClientV2()
        return if (isUdp) {
            probeOpenVpnUdp(host, port, packet, timeoutMs)
        } else {
            probeOpenVpnTcp(host, port, packet, timeoutMs)
        }
    }

    private fun buildHardResetClientV2(): ByteArray {
        val sessionId = ByteArray(8)
        rng.nextBytes(sessionId)
        val out = ByteArrayOutputStream(14)
        out.write(0x38)
        out.write(sessionId)
        out.write(0x00)
        out.write(byteArrayOf(0x00, 0x00, 0x00, 0x00))
        return out.toByteArray()
    }

    private fun probeOpenVpnTcp(host: String, port: Int, resetPkt: ByteArray, timeoutMs: Int): Int {
        val start = System.nanoTime()
        return try {
            Socket().use { socket ->
                socket.soTimeout = timeoutMs
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                val out = socket.outputStream
                out.write((resetPkt.size ushr 8) and 0xFF)
                out.write(resetPkt.size and 0xFF)
                out.write(resetPkt)
                out.flush()

                val inp = socket.inputStream
                val hi = inp.read()
                val lo = inp.read()
                if (hi < 0 || lo < 0) return -1
                val respLen = (hi shl 8) or lo
                if (respLen < 1 || respLen > 2048) return -1
                val firstByte = inp.read()
                if (firstByte < 0) return -1
                val opcode = (firstByte ushr 3) and 0x1F
                if (opcode != 8 && opcode != 2 && opcode != 5) return -1
                ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
            }
        } catch (_: Throwable) {
            -1
        }
    }

    private fun probeOpenVpnUdp(host: String, port: Int, resetPkt: ByteArray, timeoutMs: Int): Int {
        val start = System.nanoTime()
        return try {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val addr = InetSocketAddress(host, port)
                socket.send(DatagramPacket(resetPkt, resetPkt.size, addr))
                val buf = ByteArray(256)
                val resp = DatagramPacket(buf, buf.size)
                socket.receive(resp)
                if (resp.length < 1) return -1
                val opcode = (buf[0].toInt() ushr 3) and 0x1F
                if (opcode != 8 && opcode != 2 && opcode != 5) return -1
                ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
            }
        } catch (_: Throwable) {
            -1
        }
    }

    private fun tcpConnectSync(host: String, port: Int, timeoutMs: Int): Int {
        val start = System.nanoTime()
        return try {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
            ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
        } catch (_: Throwable) {
            -1
        }
    }
}
