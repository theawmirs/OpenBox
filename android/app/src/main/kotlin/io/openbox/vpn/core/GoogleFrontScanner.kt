package io.openbox.vpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Random
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

data class FrontScanResult(
    val ip: String,
    val rttMs: Int,
    val httpStatus: Int,
    val ok: Boolean
)

/**
 * Google GFE Domain-Fronting clean IP scanner.
 * Performs a real 3-stage probe: TCP :443 -> TLS handshake with SNI -> HTTP GET /generate_204.
 * Runs in small batches (3 at a time) so latency measurements stay accurate.
 */
object GoogleFrontScanner {
    val WELL_KNOWN_IPS = listOf(
        "142.250.185.78",
        "142.250.180.14",
        "142.250.186.4",
        "142.250.187.36",
        "172.217.16.46",
        "172.217.16.14",
        "172.217.18.110",
        "172.217.22.14",
        "216.239.36.21",
        "216.239.38.120",
        "216.58.200.14",
        "74.125.200.113"
    )

    private val DEFAULT_SUBNETS = listOf(
        "142.250.0.0/15",
        "172.217.0.0/16",
        "216.58.0.0/16",
        "216.239.32.0/19",
        "64.233.160.0/19",
        "66.102.0.0/20",
        "74.125.0.0/16",
        "209.85.128.0/17"
    )

    val DEFAULT_FRONT_DOMAINS = listOf(
        "www.google.com",
        "gstatic.com",
        "clients1.google.com",
        "www.googleapis.com"
    )

    fun buildCandidates(samplePerSubnet: Int = 2, extraIpsText: String = ""): List<String> {
        val out = LinkedHashSet<String>()
        extraIpsText.split(',', '\n', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            out.add(it.substringBefore(':'))
        }
        out.addAll(WELL_KNOWN_IPS)
        if (samplePerSubnet > 0) {
            val rng = Random()
            for (cidr in DEFAULT_SUBNETS) {
                val ipStr = cidr.substringBefore('/')
                val prefix = cidr.substringAfter('/').toIntOrNull() ?: continue
                val baseInt = ipv4ToInt(ipStr) ?: continue
                val hostBits = (32 - prefix).coerceIn(1, 24)
                val mask = if (hostBits == 32) 0 else -1 shl hostBits
                val netInt = baseInt and mask
                val maxHosts = (1 shl hostBits) - 2
                if (maxHosts <= 0) continue
                repeat(samplePerSubnet) {
                    val host = 1 + rng.nextInt(maxHosts)
                    out.add(intToIpv4(netInt or host))
                }
            }
        }
        return out.toList()
    }

    suspend fun probeSingleIp(
        ip: String,
        port: Int = 443,
        sni: String = "www.google.com",
        hostHeader: String = sni,
        checkHttp204: Boolean = true,
        timeoutMs: Int = 2800
    ): FrontScanResult = withContext(Dispatchers.IO) {
        val cleanIp = ip.trim().substringBefore(':')
        val start = System.nanoTime()
        try {
            Socket().use { raw ->
                raw.soTimeout = timeoutMs
                raw.connect(InetSocketAddress(cleanIp, port), timeoutMs)
                val factory = SSLContext.getDefault().socketFactory
                val ssl = factory.createSocket(raw, sni, port, true) as SSLSocket
                ssl.soTimeout = timeoutMs
                val params = ssl.sslParameters
                if (sni.isNotBlank() && sni.none { it.isWhitespace() }) {
                    params.serverNames = listOf(SNIHostName(sni.trim()))
                }
                ssl.sslParameters = params
                ssl.startHandshake()

                var httpCode = 0
                if (checkHttp204) {
                    val req = "GET /generate_204 HTTP/1.1\r\nHost: ${hostHeader.trim().ifBlank { sni }}\r\nConnection: close\r\n\r\n"
                    val out = ssl.outputStream
                    out.write(req.toByteArray(StandardCharsets.US_ASCII))
                    out.flush()
                    val statusLine = BufferedReader(InputStreamReader(ssl.inputStream, StandardCharsets.US_ASCII)).readLine().orEmpty()
                    httpCode = Regex("""HTTP/\d\.\d\s+(\d{3})""").find(statusLine)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                }
                val rtt = ((System.nanoTime() - start) / 1_000_000L).toInt().coerceAtLeast(1)
                val ok = if (checkHttp204) httpCode in listOf(200, 204, 301, 302, 404) else true
                FrontScanResult(cleanIp, rtt, httpCode, ok)
            }
        } catch (_: Throwable) {
            FrontScanResult(cleanIp, -1, 0, false)
        }
    }

    suspend fun scan(
        candidates: List<String>,
        sni: String = "www.google.com",
        batchSize: Int = 3,
        timeoutMs: Int = 2600,
        onProgress: (checked: Int, total: Int, foundSoFar: List<FrontScanResult>) -> Unit
    ): List<FrontScanResult> = withContext(Dispatchers.IO) {
        val clean = mutableListOf<FrontScanResult>()
        var checked = 0
        val total = candidates.size
        for (batch in candidates.chunked(batchSize.coerceIn(1, 5))) {
            currentCoroutineContext().ensureActive()
            val results = batch.map { ip ->
                async { probeSingleIp(ip, 443, sni = sni, hostHeader = sni, checkHttp204 = true, timeoutMs = timeoutMs) }
            }.awaitAll()
            checked += results.size
            clean.addAll(results.filter { it.ok })
            clean.sortBy { it.rttMs }
            onProgress(checked, total, clean.toList())
        }
        clean.toList()
    }

    private fun ipv4ToInt(ip: String): Int? {
        val parts = ip.split('.')
        if (parts.size != 4) return null
        var res = 0
        for (p in parts) {
            val v = p.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            res = (res shl 8) or v
        }
        return res
    }

    private fun intToIpv4(v: Int): String =
        "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"
}
