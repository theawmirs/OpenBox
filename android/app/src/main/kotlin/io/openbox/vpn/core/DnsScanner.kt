package io.openbox.vpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

enum class DnsScanMode(val id: String, val label: String) {
    FAST("fast", "Fast"),
    BLACKOUT("blackout", "Blackout (Tunnel-Only)"),
    FULL("full", "Full Tunnel"),
    PRISM("prism", "Prism Verify")
}

enum class DnsScanTransport(val id: String, val label: String, val defaultPort: Int) {
    UDP("udp", "UDP:53", 53),
    TCP("tcp", "TCP:53", 53),
    DOT("dot", "DoT:853", 853),
    DOH("doh", "DoH:443", 443)
}

enum class DnsListSource(val id: String, val label: String) {
    DEFAULT("default", "Built-in Pool"),
    COUNTRY("country", "Country CIDR"),
    CUSTOM("custom", "Custom List / CIDR")
}

data class DnsScanConfig(
    val mode: DnsScanMode = DnsScanMode.FULL,
    val transport: DnsScanTransport = DnsScanTransport.UDP,
    val port: Int = 53,
    val testDomain: String = "v.whiteit.me",
    val timeoutMs: Int = 1500,
    val retries: Int = 1,
    val concurrency: Int = 8,
    val shuffle: Boolean = true,
    val expandNeighbors: Boolean = false,
    val neighborRadius: Int = 2,
    val minResponseBytes: Int = 0,
    val prismPrefilter: Boolean = false,
    val prismPrefilterTimeoutMs: Int = 800,
    val prismTimeoutMs: Int = 2000,
    val prismProbeCount: Int = 5,
    val prismPassThreshold: Int = 3,
    val prismMinResponseBytes: Int = 48
)

data class DnsScanResult(
    val ip: String,
    val port: Int,
    val rttMs: Int,
    val reachable: Boolean,
    val nxdomainOk: Boolean = false,
    val ednsMaxPayload: Int = 0,
    val supportedTypes: List<String> = emptyList(),
    val randomSubdomainOk: Boolean = false,
    val tunnelRealismOk: Boolean = false,
    val maxQnameLen: Int = 0,
    val rpsLimit: Double = 0.0,
    val prismPassed: Int = 0,
    val prismTotal: Int = 0,
    val responseBytes: Int = 0,
    val score: Int = 0,
    val note: String = ""
) {
    val passed: Boolean
        get() = reachable && score >= 45
}

/**
 * Full-featured DNS Tunnel Resolver Scanner (independent pure-Kotlin implementation for OpenBox):
 * - Built-in tiered global & regional resolvers
 * - Country & custom CIDR range generator with octet filtering, sampling & /24 neighbor expansion
 * - EDNS0 max UDP payload probing (512..4096)
 * - NXDOMAIN hijacking detection
 * - Random subdomain & base32 multi-label tunnel realism testing
 * - Record-type capability matrix (TXT, A, AAAA, CNAME, NULL, MX, NS)
 * - Max QNAME length & query-rate (RPS) limit probing
 * - Prism multi-probe verification with prefilter & response-size threshold
 */
object DnsScanner {
    private val rng = SecureRandom()
    private const val BASE32 = "abcdefghijklmnopqrstuvwxyz234567"

    // Raw-IP DoT/DoH discovery probes arbitrary IP addresses without domain hostnames.
    // Strictly scoped to DnsScanner probe sockets — never used for app auth/API traffic.
    private val probeSslContext: SSLContext by lazy {
        val trustAll = arrayOf<TrustManager>(object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        })
        SSLContext.getInstance("TLS").apply { init(null, trustAll, SecureRandom()) }
    }

    val RR_TYPES: Map<String, Int> = linkedMapOf(
        "A" to 1,
        "NS" to 2,
        "CNAME" to 5,
        "NULL" to 10,
        "MX" to 15,
        "TXT" to 16,
        "AAAA" to 28
    )

    // Tier 1 fallback core (used only if bundled resolvers/default_resolvers.txt is absent).
    private val CORE_RESOLVERS: List<String> = listOf(
        "1.1.1.1", "1.0.0.1", "8.8.8.8", "8.8.4.4", "9.9.9.9", "149.112.112.112",
        "208.67.222.222", "208.67.220.220", "94.140.14.14", "94.140.15.15",
        "76.76.2.0", "76.76.10.0", "185.228.168.9", "185.228.169.9",
        "4.2.2.1", "4.2.2.2", "4.2.2.3", "4.2.2.4", "64.6.64.6", "64.6.65.6",
        "84.200.69.80", "84.200.70.40", "8.26.56.26", "8.20.247.20",
        "77.88.8.8", "77.88.8.1", "194.242.2.2", "194.242.2.3",
        "45.90.28.0", "45.90.30.0", "176.103.130.130", "176.103.130.131",
        "178.22.122.100", "185.51.200.2", "193.110.81.0", "185.222.222.222"
    )

    @Volatile
    private var bundledResolvers: List<String> = loadBundledFromClasspath()

    /** Registers the full resolver pool loaded from Android AssetManager at app startup. */
    fun registerBundledPoolFromText(raw: String) {
        val parsed = parseCleanPublicIpv4Pool(raw)
        if (parsed.size > CORE_RESOLVERS.size) {
            bundledResolvers = parsed
        }
    }

    fun defaultResolvers(): List<String> = bundledResolvers

    val DEFAULT_RESOLVERS: List<String>
        get() = bundledResolvers

    private fun loadBundledFromClasspath(): List<String> {
        val raw = runCatching {
            DnsScanner::class.java.classLoader
                ?.getResourceAsStream("resolvers/default_resolvers.txt")
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
        }.getOrNull()
        val parsed = if (!raw.isNullOrBlank()) parseCleanPublicIpv4Pool(raw) else emptyList()
        return if (parsed.size >= CORE_RESOLVERS.size) parsed else CORE_RESOLVERS
    }

    private fun parseCleanPublicIpv4Pool(raw: String): List<String> {
        val out = LinkedHashSet<String>()
        raw.lineSequence().forEach { line ->
            val token = line.substringBefore('#').trim()
            if (token.isEmpty()) return@forEach
            val v = ipToLong(token) ?: return@forEach
            val a = ((v ushr 24) and 0xFFL).toInt()
            val b = ((v ushr 16) and 0xFFL).toInt()
            if (a == 0 || a == 10 || a == 127 || a >= 224) return@forEach
            if (a == 172 && b in 16..31) return@forEach
            if (a == 192 && b == 168) return@forEach
            if (a == 169 && b == 254) return@forEach
            out.add(longToIp(v))
        }
        return out.toList()
    }

    // Curated public CIDR prefixes for quick country sampling (user can also paste any CIDR list).
    val COUNTRY_CIDRS: Map<String, List<String>> = linkedMapOf(
        "IR" to listOf(
            "2.144.0.0/16", "2.176.0.0/16", "5.112.0.0/16", "5.120.0.0/16",
            "5.160.0.0/16", "5.200.0.0/16", "5.202.0.0/16", "31.56.0.0/16",
            "37.128.0.0/16", "37.255.0.0/16", "46.209.0.0/16", "78.38.0.0/16",
            "78.39.0.0/16", "80.191.0.0/16", "81.91.0.0/16", "85.133.0.0/16",
            "89.165.0.0/16", "91.98.0.0/16", "91.99.0.0/16", "92.114.0.0/16",
            "94.182.0.0/16", "95.38.0.0/16", "151.232.0.0/16", "151.240.0.0/16",
            "178.131.0.0/16", "185.4.28.0/22", "188.158.0.0/16", "188.210.0.0/16",
            "217.218.0.0/16", "217.219.0.0/16"
        ),
        "DE" to listOf("46.4.0.0/16", "78.46.0.0/16", "85.214.0.0/16", "136.243.0.0/16", "195.201.0.0/16"),
        "US" to listOf("1.1.1.0/24", "4.2.2.0/24", "8.8.4.0/24", "8.8.8.0/24", "9.9.9.0/24", "64.6.64.0/24"),
        "TR" to listOf("78.160.0.0/16", "85.96.0.0/16", "88.224.0.0/16", "195.175.0.0/16"),
        "RU" to listOf("77.88.8.0/24", "87.250.0.0/16", "195.208.0.0/16", "213.180.0.0/16"),
        "AE" to listOf("2.48.0.0/16", "94.200.0.0/16", "195.229.0.0/16", "213.42.0.0/16")
    )

    fun firstOctetsForCountry(country: String): List<Int> =
        COUNTRY_CIDRS[country.uppercase()].orEmpty()
            .mapNotNull { it.substringBefore('.').toIntOrNull() }
            .distinct()
            .sorted()

    fun generateFromCidrs(
        cidrs: List<String>,
        sampleCount: Int,
        allowedFirstOctets: Set<Int> = emptySet(),
        shuffle: Boolean = true
    ): List<String> {
        val filtered = cidrs.mapNotNull { parseCidr(it) }.filter { (start, _) ->
            allowedFirstOctets.isEmpty() || (((start ushr 24) and 0xFFL).toInt() in allowedFirstOctets)
        }
        if (filtered.isEmpty()) return emptyList()
        val out = LinkedHashSet<String>()
        val target = sampleCount.coerceIn(1, 5000)
        // Always include well-known .1/.2/.8/.9 resolver offsets inside smaller prefixes
        var guard = 0
        while (out.size < target && guard < target * 8) {
            guard++
            val (start, end) = filtered[Random.nextInt(filtered.size)]
            val size = (end - start + 1L).coerceAtLeast(1L)
            val ipLong = if (size <= 4L) start + (guard % size) else start + Random.nextLong(size)
            val last = (ipLong and 0xFFL).toInt()
            if (size >= 256 && (last == 0 || last == 255)) continue
            out.add(longToIp(ipLong))
        }
        val list = out.toList()
        return if (shuffle) list.shuffled() else list
    }

    fun parseResolverList(raw: String, maxExpandPerCidr: Int = 256): List<String> {
        val out = LinkedHashSet<String>()
        raw.lines().forEach { line ->
            val clean = line.substringBefore('#').trim()
            if (clean.isEmpty()) return@forEach
            clean.split(',', ';', ' ', '\t').map { it.trim() }.filter { it.isNotEmpty() }.forEach { token ->
                if (token.contains('/')) {
                    val range = parseCidr(token) ?: return@forEach
                    val (start, end) = range
                    val count = (end - start + 1L).coerceAtMost(maxExpandPerCidr.toLong()).toInt()
                    for (i in 0 until count) {
                        val ip = start + i
                        val last = (ip and 0xFFL).toInt()
                        if (end - start >= 255 && (last == 0 || last == 255)) continue
                        out.add(longToIp(ip))
                    }
                } else {
                    val host = token.substringBefore(':').trim()
                    if (isValidIpv4(host)) out.add(host)
                }
            }
        }
        return out.toList()
    }

    fun expandNeighbors(ips: List<String>, radius: Int = 2): List<String> {
        val out = LinkedHashSet<String>()
        for (ip in ips) {
            val base = ipToLong(ip) ?: continue
            val net = base and 0xFFFFFF00L
            out.add(ip)
            for (d in -radius..radius) {
                val last = ((base and 0xFFL) + d).toInt()
                if (last in 1..254) out.add(longToIp(net or last.toLong()))
            }
        }
        return out.toList()
    }

    suspend fun scanList(
        ips: List<String>,
        config: DnsScanConfig,
        onProgress: (checked: Int, total: Int, result: DnsScanResult) -> Unit
    ): List<DnsScanResult> = withContext(Dispatchers.IO) {
        val radius = config.neighborRadius.coerceIn(1, 16)
        val prepared = if (config.expandNeighbors) expandNeighbors(ips.take(128), radius) else ips
        val list = if (config.shuffle) prepared.shuffled() else prepared
        val total = list.size
        val results = mutableListOf<DnsScanResult>()
        val batchSize = config.concurrency.coerceIn(1, 32)
        var checked = 0
        for (chunk in list.chunked(batchSize)) {
            val batchResults = coroutineScope {
                chunk.map { ip ->
                    async(Dispatchers.IO) {
                        scanOne(ip, config)
                    }
                }.awaitAll()
            }
            for (r in batchResults) {
                checked++
                results.add(r)
                onProgress(checked, total, r)
            }
        }
        results.sortedWith(compareByDescending<DnsScanResult> { it.score }.thenBy { if (it.rttMs < 0) Int.MAX_VALUE else it.rttMs })
    }

    suspend fun scanOne(ip: String, cfg: DnsScanConfig): DnsScanResult = withContext(Dispatchers.IO) {
        val domain = cfg.testDomain.trim().trim('.').ifBlank { "example.com" }
        val port = cfg.port.coerceIn(1, 65535)
        val timeout = cfg.timeoutMs.coerceIn(300, 8000)
        val retries = cfg.retries.coerceIn(0, 3)

        if (cfg.mode == DnsScanMode.BLACKOUT) {
            // Blackout-resilient mode: skip google.com completely (often poisoned/dropped).
            // Directly probe the actual tunnel domain with retries so viable resolvers aren't falsely rejected.
            val q1 = "${dotifyBase32(randomBase32(20))}.$domain"
            val rTxt = sendQueryWithRetry(ip, port, q1, 16, 1232, cfg.transport, timeout, retries)
            val rNull = if (rTxt == null) {
                val q2 = "${dotifyBase32(randomBase32(16))}.$domain"
                sendQueryWithRetry(ip, port, q2, 10, 1232, cfg.transport, timeout, retries)
            } else null
            val first = rTxt ?: rNull
                ?: return@withContext DnsScanResult(ip, port, -1, false, note = "No tunnel reply")

            val qLong = "${dotifyBase32(randomBase32(44))}.$domain"
            val rLong = sendQueryWithRetry(ip, port, qLong, 16, 1232, cfg.transport, timeout, retries)
            val longOk = rLong != null && (rLong.rcode == 0 || rLong.rcode == 3)
            val nxResp = sendQueryWithRetry(ip, port, "ob-nx-${randomBase32(12)}.invalid", 1, 512, cfg.transport, timeout, 0)
            val nxOk = nxResp != null && nxResp.rcode == 3 && nxResp.ancount == 0
            val types = buildList {
                if (rTxt != null && (rTxt.rcode == 0 || rTxt.rcode == 3)) add("TXT")
                if (rNull != null && (rNull.rcode == 0 || rNull.rcode == 3)) add("NULL")
            }
            val maxBytes = listOfNotNull(rTxt?.bytes?.size, rNull?.bytes?.size, rLong?.bytes?.size).maxOrNull() ?: first.bytes.size
            val meetsBytes = cfg.minResponseBytes <= 0 || maxBytes >= cfg.minResponseBytes
            var score = 45
            if (types.isNotEmpty()) score += 20
            if (longOk) score += 20
            if (first.hasOpt) score += 10
            if (nxOk) score += 5
            if (!meetsBytes) score = min(score, 40)
            score = (score - (first.rttMs / 90)).coerceIn(20, 100)
            val notes = buildList {
                addAll(types)
                if (longOk) add("TUNNEL-OK")
                add("${maxBytes}B")
                if (!meetsBytes) add("LOW-BYTES")
                if (first.hasOpt) add("EDNS")
                if (nxOk) add("NX-OK") else add("NX-UNK")
            }.joinToString(" • ")
            return@withContext DnsScanResult(
                ip = ip,
                port = port,
                rttMs = first.rttMs,
                reachable = true,
                nxdomainOk = nxOk,
                ednsMaxPayload = if (first.hasOpt) 1232 else 0,
                supportedTypes = types,
                randomSubdomainOk = true,
                tunnelRealismOk = longOk,
                responseBytes = maxBytes,
                score = score,
                note = notes
            )
        }

        if (cfg.mode == DnsScanMode.PRISM) {
            if (cfg.prismPrefilter) {
                val pre = sendQueryWithRetry(ip, port, domain, 1, 512, cfg.transport, cfg.prismPrefilterTimeoutMs.coerceIn(250, 5000), 0)
                if (pre == null) return@withContext DnsScanResult(ip, port, -1, false, note = "Prefilter timeout")
            }
            var passed = 0
            var rttSum = 0
            var maxBytes = 0
            var nxOk = false
            val probes = cfg.prismProbeCount.coerceIn(1, 15)
            val pTimeout = cfg.prismTimeoutMs.coerceIn(300, 8000)
            for (i in 0 until probes) {
                val qname = "${dotifyBase32(randomBase32(28))}.$domain"
                val resp = sendQueryWithRetry(ip, port, qname, 16, 1232, cfg.transport, pTimeout, retries)
                if (resp != null && resp.bytes.size > maxBytes) maxBytes = resp.bytes.size
                if (resp != null && resp.bytes.size >= cfg.prismMinResponseBytes.coerceAtLeast(12)) {
                    passed++
                    rttSum += resp.rttMs
                } else if (resp != null && (resp.rcode == 0 || resp.rcode == 3) && resp.bytes.size >= 12) {
                    if (resp.rcode == 3) nxOk = true
                    if (cfg.prismMinResponseBytes <= 32) {
                        passed++
                        rttSum += resp.rttMs
                    }
                }
            }
            val avgRtt = if (passed > 0) rttSum / passed else -1
            val ok = passed >= cfg.prismPassThreshold.coerceIn(1, probes)
            val score = if (ok) (60 + (passed * 40 / probes) - (avgRtt / 40)).coerceIn(45, 100) else (passed * 15).coerceIn(0, 44)
            return@withContext DnsScanResult(
                ip = ip,
                port = port,
                rttMs = avgRtt,
                reachable = passed > 0,
                nxdomainOk = nxOk,
                prismPassed = passed,
                prismTotal = probes,
                responseBytes = maxBytes,
                score = score,
                note = "Prism $passed/$probes • ${maxBytes}B"
            )
        }

        // Basic reachability + RTT probe (probe testDomain instead of blocked google.com)
        val base = sendQueryWithRetry(ip, port, domain, 1, 512, cfg.transport, timeout, retries)
            ?: return@withContext DnsScanResult(ip, port, -1, false, note = "No DNS reply")

        // NXDOMAIN hijacking test
        val nxName = "ob-nx-${randomBase32(14)}.invalid"
        val nxResp = sendQueryWithRetry(ip, port, nxName, 1, 512, cfg.transport, timeout, 0)
        val nxOk = nxResp != null && nxResp.rcode == 3 && nxResp.ancount == 0

        if (cfg.mode == DnsScanMode.FAST) {
            val score = (50 + (if (nxOk) 30 else 0) + (if (base.hasOpt) 20 else 0) - (base.rttMs / 35)).coerceIn(10, 100)
            return@withContext DnsScanResult(
                ip = ip,
                port = port,
                rttMs = base.rttMs,
                reachable = true,
                nxdomainOk = nxOk,
                ednsMaxPayload = if (base.hasOpt) 512 else 0,
                score = score,
                note = buildString {
                    append(if (nxOk) "Clean NXDOMAIN" else "NX hijack/drop")
                    if (base.hasOpt) append(" • EDNS")
                }
            )
        }

        // FULL TUNNEL mode: record types, random subdomain, realism, EDNS max payload, QNAME length & RPS
        val supportedTypes = mutableListOf<String>()
        for ((name, code) in RR_TYPES) {
            val r = sendQueryWithRetry(ip, port, domain, code, 1232, cfg.transport, timeout, retries)
            if (r != null && (r.rcode == 0 || r.rcode == 3)) supportedTypes.add(name)
        }

        val randSub = "${randomBase32(12)}.$domain"
        val randResp = sendQueryWithRetry(ip, port, randSub, 16, 1232, cfg.transport, timeout, retries)
        val randOk = randResp != null && (randResp.rcode == 0 || randResp.rcode == 3)

        val tunnelName = "${dotifyBase32(randomBase32(48))}.$domain"
        val realResp = sendQueryWithRetry(ip, port, tunnelName, 16, 1232, cfg.transport, timeout, retries)
        val realismOk = realResp != null && (realResp.rcode == 0 || realResp.rcode == 3)

        val ednsMax = probeEdnsMax(ip, port, domain, cfg.transport, timeout, retries)
        val maxQname = probeMaxQnameLen(ip, port, domain, cfg.transport, timeout, retries)
        val rps = probeRpsLimit(ip, port, domain, maxQname.coerceAtLeast(60), cfg.transport, timeout)
        val maxRespBytes = listOfNotNull(base.bytes.size, randResp?.bytes?.size, realResp?.bytes?.size).maxOrNull() ?: base.bytes.size
        val meetsBytes = cfg.minResponseBytes <= 0 || maxRespBytes >= cfg.minResponseBytes

        var score = 20
        if (nxOk) score += 15
        if ("TXT" in supportedTypes) score += 15
        if (randOk) score += 10
        if (realismOk) score += 15
        if (ednsMax >= 1232) score += 15 else if (ednsMax >= 512) score += 8
        if (maxQname >= 140) score += 10 else if (maxQname >= 95) score += 5
        if (base.rttMs in 1..150) score += 5
        score = (score - (base.rttMs / 80)).coerceIn(0, 100)
        if (!meetsBytes) score = min(score, 40)

        val notes = buildList {
            if ("TXT" in supportedTypes) add("TXT")
            if ("NULL" in supportedTypes) add("NULL")
            if (!nxOk) add("NX-HIJACK")
            if (realismOk) add("TUNNEL-OK")
            add("${maxRespBytes}B")
            if (!meetsBytes) add("LOW-BYTES")
            if (ednsMax > 0) add("EDNS:$ednsMax")
            if (maxQname > 0) add("QNAME:$maxQname")
            add(if (rps == 0.0) "RPS:UNLIM" else "RPS:${rps.toInt()}")
        }.joinToString(" • ")

        DnsScanResult(
            ip = ip,
            port = port,
            rttMs = base.rttMs,
            reachable = true,
            nxdomainOk = nxOk,
            ednsMaxPayload = ednsMax,
            supportedTypes = supportedTypes,
            randomSubdomainOk = randOk,
            tunnelRealismOk = realismOk,
            maxQnameLen = maxQname,
            rpsLimit = rps,
            responseBytes = maxRespBytes,
            score = score,
            note = notes
        )
    }

    private fun probeEdnsMax(ip: String, port: Int, domain: String, tr: DnsScanTransport, timeout: Int, retries: Int): Int {
        var best = 0
        for (size in listOf(512, 768, 1024, 1232, 1400)) {
            val r = sendQueryWithRetry(ip, port, domain, 16, size, tr, timeout, retries)
            if (r != null && r.hasOpt) best = size else break
        }
        return best
    }

    private fun probeMaxQnameLen(ip: String, port: Int, domain: String, tr: DnsScanTransport, timeout: Int, retries: Int): Int {
        var best = 0
        for (target in listOf(60, 80, 101, 128, 160, 195, 230)) {
            val q = makePaddedDomain(domain, target)
            val r = sendQueryWithRetry(ip, port, q, 16, 1232, tr, timeout, retries)
            if (r != null && (r.rcode == 0 || r.rcode == 3)) best = q.length else break
        }
        return best
    }

    private fun sendQueryWithRetry(
        ip: String,
        port: Int,
        domain: String,
        qtype: Int,
        ednsUdpSize: Int,
        transport: DnsScanTransport,
        timeoutMs: Int,
        retries: Int
    ): DnsResp? {
        val attempts = retries.coerceIn(0, 3) + 1
        repeat(attempts) {
            val resp = sendQuery(ip, port, domain, qtype, ednsUdpSize, transport, timeoutMs)
            if (resp != null) return resp
        }
        return null
    }

    private fun probeRpsLimit(ip: String, port: Int, domain: String, targetLen: Int, tr: DnsScanTransport, timeout: Int): Double {
        var ok = 0
        val total = 8
        for (i in 0 until total) {
            val q = makePaddedDomain(domain, min(targetLen, 100))
            val r = sendQuery(ip, port, q, 16, 1232, tr, min(timeout, 900))
            if (r != null) ok++
        }
        return when {
            ok >= 7 -> 0.0 // unlimited
            ok >= 5 -> 15.0
            ok >= 3 -> 6.0
            else -> 2.0
        }
    }

    private data class DnsResp(val bytes: ByteArray, val rcode: Int, val ancount: Int, val hasOpt: Boolean, val rttMs: Int)

    private fun sendQuery(
        ip: String,
        port: Int,
        domain: String,
        qtype: Int,
        ednsUdpSize: Int,
        transport: DnsScanTransport,
        timeoutMs: Int
    ): DnsResp? {
        val id = rng.nextInt(65535)
        val query = buildDnsQuery(id, domain, qtype, ednsUdpSize)
        val start = System.nanoTime()
        val respBytes = try {
            when (transport) {
                DnsScanTransport.TCP -> Socket().use { s ->
                    s.soTimeout = timeoutMs
                    s.connect(InetSocketAddress(ip, port), timeoutMs)
                    val out = DataOutputStream(s.outputStream)
                    out.writeShort(query.size)
                    out.write(query)
                    out.flush()
                    val inp = DataInputStream(s.inputStream)
                    val len = inp.readUnsignedShort()
                    if (len < 12 || len > 8192) return null
                    ByteArray(len).also { inp.readFully(it) }
                }
                DnsScanTransport.DOT -> {
                    val factory = probeSslContext.socketFactory
                    Socket().use { plain ->
                        plain.soTimeout = timeoutMs
                        plain.connect(InetSocketAddress(ip, port), timeoutMs)
                        (factory.createSocket(plain, ip, port, true) as javax.net.ssl.SSLSocket).use { tls ->
                            tls.soTimeout = timeoutMs
                            tls.startHandshake()
                            val out = DataOutputStream(tls.outputStream)
                            out.writeShort(query.size)
                            out.write(query)
                            out.flush()
                            val inp = DataInputStream(tls.inputStream)
                            val len = inp.readUnsignedShort()
                            if (len < 12 || len > 8192) return null
                            ByteArray(len).also { inp.readFully(it) }
                        }
                    }
                }
                DnsScanTransport.DOH -> {
                    val hostPart = if (ip.contains(':')) "[$ip]" else ip
                    val conn = (URL("https://$hostPart:$port/dns-query").openConnection() as HttpsURLConnection).apply {
                        sslSocketFactory = probeSslContext.socketFactory
                        setHostnameVerifier { _, _ -> true }
                        connectTimeout = timeoutMs
                        readTimeout = timeoutMs
                        requestMethod = "POST"
                        doOutput = true
                        setRequestProperty("Content-Type", "application/dns-message")
                        setRequestProperty("Accept", "application/dns-message")
                    }
                    try {
                        conn.outputStream.use { it.write(query) }
                        if (conn.responseCode !in 200..299) return null
                        val body = conn.inputStream.use { it.readBytes() }
                        if (body.size < 12 || body.size > 8192) return null
                        body
                    } finally {
                        conn.disconnect()
                    }
                }
                DnsScanTransport.UDP -> DatagramSocket().use { s ->
                    s.soTimeout = timeoutMs
                    val addr = InetSocketAddress(ip, port)
                    s.send(DatagramPacket(query, query.size, addr))
                    val buf = ByteArray(4096)
                    val pkt = DatagramPacket(buf, buf.size)
                    s.receive(pkt)
                    if (pkt.length < 12) return null
                    buf.copyOf(pkt.length)
                }
            }
        } catch (_: Throwable) {
            return null
        }
        val rtt = max(1, ((System.nanoTime() - start) / 1_000_000L).toInt())
        val rId = ((respBytes[0].toInt() and 0xFF) shl 8) or (respBytes[1].toInt() and 0xFF)
        if (rId != id) return null
        val rcode = respBytes[3].toInt() and 0x0F
        val ancount = ((respBytes[6].toInt() and 0xFF) shl 8) or (respBytes[7].toInt() and 0xFF)
        val arcount = ((respBytes[10].toInt() and 0xFF) shl 8) or (respBytes[11].toInt() and 0xFF)
        return DnsResp(respBytes, rcode, ancount, hasOpt = arcount > 0 && hasOptRecord(respBytes), rttMs = rtt)
    }

    private fun buildDnsQuery(id: Int, domain: String, qtype: Int, ednsUdpSize: Int): ByteArray {
        val baos = ByteArrayOutputStream(128)
        baos.write((id ushr 8) and 0xFF); baos.write(id and 0xFF)
        baos.write(0x01); baos.write(0x00) // RD=1
        baos.write(0x00); baos.write(0x01) // QDCOUNT=1
        baos.write(0x00); baos.write(0x00) // ANCOUNT=0
        baos.write(0x00); baos.write(0x00) // NSCOUNT=0
        val useEdns = ednsUdpSize >= 512
        baos.write(0x00); baos.write(if (useEdns) 0x01 else 0x00) // ARCOUNT
        for (label in domain.trim('.').split('.')) {
            if (label.isEmpty()) continue
            val bytes = label.take(63).toByteArray(Charsets.US_ASCII)
            baos.write(bytes.size)
            baos.write(bytes)
        }
        baos.write(0x00)
        baos.write((qtype ushr 8) and 0xFF); baos.write(qtype and 0xFF)
        baos.write(0x00); baos.write(0x01) // IN
        if (useEdns) {
            baos.write(0x00) // root
            baos.write(0x00); baos.write(41) // OPT
            baos.write((ednsUdpSize ushr 8) and 0xFF); baos.write(ednsUdpSize and 0xFF)
            baos.write(byteArrayOf(0, 0, 0, 0, 0, 0)) // ext-rcode, ver, flags, rdlen=0
        }
        return baos.toByteArray()
    }

    private fun hasOptRecord(data: ByteArray): Boolean {
        val qd = ((data[4].toInt() and 0xFF) shl 8) or (data[5].toInt() and 0xFF)
        val an = ((data[6].toInt() and 0xFF) shl 8) or (data[7].toInt() and 0xFF)
        val ns = ((data[8].toInt() and 0xFF) shl 8) or (data[9].toInt() and 0xFF)
        val ar = ((data[10].toInt() and 0xFF) shl 8) or (data[11].toInt() and 0xFF)
        var off = 12
        repeat(qd) {
            off = skipName(data, off) ?: return false
            off += 4
        }
        repeat(an + ns) {
            off = skipName(data, off) ?: return false
            if (off + 10 > data.size) return false
            val rdlen = ((data[off + 8].toInt() and 0xFF) shl 8) or (data[off + 9].toInt() and 0xFF)
            off += 10 + rdlen
        }
        repeat(ar) {
            off = skipName(data, off) ?: return false
            if (off + 10 > data.size) return false
            val type = ((data[off].toInt() and 0xFF) shl 8) or (data[off + 1].toInt() and 0xFF)
            if (type == 41) return true
            val rdlen = ((data[off + 8].toInt() and 0xFF) shl 8) or (data[off + 9].toInt() and 0xFF)
            off += 10 + rdlen
        }
        return false
    }

    private fun skipName(data: ByteArray, start: Int): Int? {
        var off = start
        var steps = 0
        while (off < data.size && steps++ < 128) {
            val len = data[off].toInt() and 0xFF
            if (len == 0) return off + 1
            if ((len and 0xC0) == 0xC0) return if (off + 1 < data.size) off + 2 else null
            off += len + 1
        }
        return null
    }

    private fun randomBase32(len: Int): String = buildString(len) {
        repeat(len) { append(BASE32[rng.nextInt(BASE32.length)]) }
    }

    private fun dotifyBase32(s: String): String =
        s.chunked(24).joinToString(".")

    private fun makePaddedDomain(suffix: String, targetLen: Int): String {
        val clean = suffix.trim('.')
        val pad = max(8, targetLen - clean.length - 2)
        val labels = mutableListOf<String>()
        var rem = pad
        while (rem > 0) {
            val take = min(50, rem)
            labels.add(randomBase32(take))
            rem -= take + 1
        }
        labels.add(clean)
        return labels.joinToString(".")
    }

    private fun parseCidr(raw: String): Pair<Long, Long>? {
        val parts = raw.trim().split('/')
        if (parts.size != 2) return null
        val ip = ipToLong(parts[0]) ?: return null
        val prefix = parts[1].toIntOrNull()?.takeIf { it in 8..32 } ?: return null
        val mask = if (prefix == 32) 0xFFFFFFFFL else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
        val start = ip and mask
        val end = start or (mask.inv() and 0xFFFFFFFFL)
        return start to end
    }

    private fun isValidIpv4(ip: String): Boolean = ipToLong(ip) != null

    private fun ipToLong(ip: String): Long? {
        val parts = ip.trim().split('.')
        if (parts.size != 4) return null
        var res = 0L
        for (p in parts) {
            val n = p.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            res = (res shl 8) or n.toLong()
        }
        return res
    }

    private fun longToIp(v: Long): String =
        "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"
}
