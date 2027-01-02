package io.openbox.vpn.core

/**
 * Per-engine tuning settings shared between Android and Windows Desktop.
 * All fields have defaults so Gson works inside stripped jlink runtimes (no Unsafe).
 */
data class SkirkSettings(
    val routeMode: String = "google_front_pinned",
    val googleIp: String = "216.239.38.120",
    val pollIntervalMs: Int = 1000,
    val burstPoll: Boolean = false,
    val burstPollMs: Int = 75,
    val burstPollWindowMs: Int = 5000,
    val uploadConcurrency: Int = 8,
    val downloadConcurrency: Int = 16,
    val concurrency: Int = 0,
    val chunkSize: Int = 0,
    val transport: String = "muxv5",
    val upstreamProxy: String = "",
    val clientId: String = "",
    val observe: Boolean = false
) {
    companion object {
        val ROUTE_MODES = listOf(
            "google_front_pinned",
            "google_front",
            "google_front_h1_pinned",
            "google_front_h1",
            "google_front_h3_pinned",
            "real_pinned",
            "direct"
        )
        val TRANSPORTS = listOf("muxv5", "muxv4")
    }
}

data class SkirkPreset(
    val id: String,
    val label: String,
    val description: String,
    val settings: SkirkSettings
)

val SKIRK_PRESETS = listOf(
    SkirkPreset(
        id = "balanced",
        label = "Balanced",
        description = "Recommended daily mix • 1000ms poll, 8/16",
        settings = SkirkSettings(
            routeMode = "google_front_pinned",
            pollIntervalMs = 1000,
            burstPoll = false,
            burstPollMs = 75,
            burstPollWindowMs = 5000,
            uploadConcurrency = 8,
            downloadConcurrency = 16,
            transport = "muxv5"
        )
    ),
    SkirkPreset(
        id = "low_latency",
        label = "Low Latency",
        description = "Snappier browsing & chat • 400ms + burst 75ms",
        settings = SkirkSettings(
            routeMode = "google_front_pinned",
            pollIntervalMs = 400,
            burstPoll = true,
            burstPollMs = 75,
            burstPollWindowMs = 5000,
            uploadConcurrency = 6,
            downloadConcurrency = 12,
            transport = "muxv5"
        )
    ),
    SkirkPreset(
        id = "high_throughput",
        label = "Throughput",
        description = "Faster downloads • 250ms + burst 60ms, 12/24",
        settings = SkirkSettings(
            routeMode = "google_front_pinned",
            pollIntervalMs = 250,
            burstPoll = true,
            burstPollMs = 60,
            burstPollWindowMs = 8000,
            uploadConcurrency = 12,
            downloadConcurrency = 24,
            transport = "muxv5"
        )
    ),
    SkirkPreset(
        id = "quota_saver",
        label = "Quota Saver",
        description = "Low Drive API usage • 2000ms poll, 3/6",
        settings = SkirkSettings(
            routeMode = "google_front_pinned",
            pollIntervalMs = 2000,
            burstPoll = false,
            burstPollMs = 150,
            burstPollWindowMs = 3000,
            uploadConcurrency = 3,
            downloadConcurrency = 6,
            transport = "muxv5"
        )
    )
)

data class GooseRelaySettings(
    val googleHost: String = "",
    val sniHostsText: String = "",
    val coalesceStepMs: Int = 0,
    val idleSlotsPerBucket: Int = 2,
    val debugTiming: Boolean = false,
    val scriptKeysText: String = "",
    val relayUrlsText: String = ""
) {
    fun parsedSniList(): List<String> =
        sniHostsText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    fun parsedScriptKeys(): List<String> =
        scriptKeysText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    fun parsedRelayUrls(): List<String> =
        relayUrlsText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
}

data class FlowDriverSettings(
    val refreshRateMs: Int = 0,
    val flushRateMs: Int = 0,
    val targetIp: String = "",
    val sni: String = "",
    val hostHeader: String = "",
    val insecureSkipVerify: Boolean = false,
    val googleFolderId: String = "",
    val clientId: String = ""
)

data class MasterDnsSettings(
    val resolversText: String = "8.8.8.8\n1.1.1.1\n9.9.9.9",
    val dataEncryptionMethod: Int = -1, // -1 = use profile value
    val balancingStrategy: Int = 9,
    val packetDuplication: Int = 3,
    val setupDuplication: Int = 4,
    val uploadCompression: Int = 0,
    val downloadCompression: Int = 0,
    val compressionMinSize: Int = 120,
    val baseEncodeData: Boolean = false,
    val failoverResendThreshold: Int = 2,
    val failoverCooldownSec: Double = 2.5,
    val recheckInactive: Boolean = true,
    val autoSaveRankedResolvers: Boolean = true,
    val autoDisableTimeout: Boolean = true,
    val autoDisableWindowSec: Double = 30.0,
    val localDnsEnabled: Boolean = false,
    val rxTxWorkers: Int = 4,
    val tunnelProcessWorkers: Int = 6,
    val minUploadMtu: Int = 38,
    val minDownloadMtu: Int = 200,
    val maxUploadMtu: Int = 150,
    val maxDownloadMtu: Int = 4000,
    val microBurstEnabled: Boolean = true,
    val maxActiveResolvers: Int = 15,
    val maxBurstLossRatio: Double = 0.20,
    val sessionInitRacingCount: Int = 3,
    val arqWindowSize: Int = 1000
) {
    fun parsedResolvers(): List<String> =
        resolversText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
}

data class EnginePreset<T>(
    val id: String,
    val label: String,
    val description: String,
    val settings: T
)

val MASTERDNS_PRESETS = listOf(
    EnginePreset(
        "balanced", "Balanced", "Default lossy mix • Strategy 9, dup 3/4, 4/6 workers",
        MasterDnsSettings(balancingStrategy = 9, packetDuplication = 3, setupDuplication = 4, uploadCompression = 0, downloadCompression = 0, rxTxWorkers = 4, tunnelProcessWorkers = 6, microBurstEnabled = true, maxActiveResolvers = 15, sessionInitRacingCount = 3, arqWindowSize = 1000)
    ),
    EnginePreset(
        "speed", "Speed", "Clean/moderate loss • Strategy 5, dup 2/3, LZ4",
        MasterDnsSettings(balancingStrategy = 5, packetDuplication = 2, setupDuplication = 3, uploadCompression = 2, downloadCompression = 2, rxTxWorkers = 6, tunnelProcessWorkers = 8, microBurstEnabled = true, maxActiveResolvers = 20, maxBurstLossRatio = 0.15, sessionInitRacingCount = 2, arqWindowSize = 1500)
    ),
    EnginePreset(
        "survival", "Survival", "Heavy loss • Strategy 3, dup 5/7, ZSTD, base-encode",
        MasterDnsSettings(balancingStrategy = 3, packetDuplication = 5, setupDuplication = 7, uploadCompression = 1, downloadCompression = 1, baseEncodeData = true, failoverResendThreshold = 1, failoverCooldownSec = 1.5, rxTxWorkers = 4, tunnelProcessWorkers = 6, minUploadMtu = 30, minDownloadMtu = 120, maxActiveResolvers = 10, maxBurstLossRatio = 0.35, sessionInitRacingCount = 5, arqWindowSize = 1000)
    ),
    EnginePreset(
        "low_latency", "Low Latency", "Snappy browsing • Strategy 4, dup 2/3, fast failover",
        MasterDnsSettings(balancingStrategy = 4, packetDuplication = 2, setupDuplication = 3, failoverResendThreshold = 1, failoverCooldownSec = 1.0, rxTxWorkers = 6, tunnelProcessWorkers = 8, microBurstEnabled = true, maxActiveResolvers = 12, sessionInitRacingCount = 3, arqWindowSize = 1000)
    ),
    EnginePreset(
        "max_throughput", "Max Throughput", "Downloads • Strategy 9, LZ4, 8/10 workers, ARQ 2000",
        MasterDnsSettings(balancingStrategy = 9, packetDuplication = 2, setupDuplication = 3, uploadCompression = 2, downloadCompression = 2, rxTxWorkers = 8, tunnelProcessWorkers = 10, maxUploadMtu = 150, maxDownloadMtu = 4000, microBurstEnabled = true, maxActiveResolvers = 25, maxBurstLossRatio = 0.25, sessionInitRacingCount = 3, arqWindowSize = 2000)
    )
)

data class CottenDnsSettings(
    val resolversText: String = "8.8.8.8\n1.1.1.1",
    val tunnelMode: String = "legacy", // legacy | cottenmax
    val configPreset: String = "default", // default | speed | survival | tcp-survival
    val resolverTransport: String = "auto", // auto | udp | tcp | dot | doh | doh3 | doq
    val dotPort: Int = 853,
    val dohPort: Int = 443,
    val dohPath: String = "/dns-query",
    val doqPort: Int = 853,
    val tlsServerName: String = "",
    val tlsPin: String = "",
    val tlsInsecureSkipVerify: Boolean = false,
    val http3Fallback: Boolean = false,
    val dnsPaddingBlockSize: Int = 0,
    val qnameLabelLength: Int = 63,
    val queryTypesText: String = "TXT",
    val standbyDomainsText: String = "",
    val duplicationDistinctDomains: Boolean = false,
    val adaptiveDuplication: Boolean = false,
    val adaptiveTargetDelivery: Double = 0.95,
    val cottenMaxHoldMs: Int = 500,
    val cottenMaxSafeQname: Int = 101,
    val cottenMaxMaxQname: Int = 253,
    val cottenMaxMaxAnswer: Int = 1232,
    val cottenMaxMaxInflight: Int = 256,
    val cottenMaxMaxPathWindow: Int = 256,
    val cottenMaxFailoverMs: Int = 3000,
    val cottenMaxSessionIdleMs: Int = 90000,
    val cottenMaxQnameLossGuard: Boolean = false,
    val qnameLabelJitter: Boolean = false,
    val fecDownloadEnabled: Boolean = false,
    val fecDataShards: Int = 4,
    val fecParityShards: Int = 1,
    val discoveryEnabled: Boolean = false,
    val discoveryCountry: String = "",
    val discoverySampleRanges: Int = 0,
    val discoveryWant: Int = 16,
    val discoveryConcurrency: Int = 16,
    val discoveryPaceMs: Int = 20,
    val discoveryNetworkId: String = "",
    val balancingStrategy: Int = 3,
    val packetDuplication: Int = 3,
    val uploadCompression: Int = 0,
    val downloadCompression: Int = 0
) {
    fun parsedResolvers(): List<String> =
        resolversText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    fun parsedQueryTypes(): List<String> =
        queryTypesText.split(',', '\n', ';').map { it.trim().uppercase() }.filter { it.isNotEmpty() }.ifEmpty { listOf("TXT") }

    fun parsedStandbyDomains(): List<String> =
        standbyDomainsText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        val TUNNEL_MODES = listOf("legacy", "cottenmax")
        val PRESETS = listOf("default", "speed", "survival", "tcp-survival")
        val TRANSPORTS = listOf("auto", "udp", "tcp", "dot", "doh", "doh3", "doq")
    }
}

val COTTENDNS_PRESETS = listOf(
    EnginePreset(
        "normal_default", "Normal (Default)", "Legacy mode • auto UDP/TCP, strategy 3, label 63",
        CottenDnsSettings(tunnelMode = "legacy", configPreset = "default", resolverTransport = "auto", qnameLabelLength = 63, balancingStrategy = 3, packetDuplication = 3)
    ),
    EnginePreset(
        "speed", "Speed", "Legacy speed preset • MTU-weighted (5), dup 2, LZ4",
        CottenDnsSettings(tunnelMode = "legacy", configPreset = "speed", resolverTransport = "auto", qnameLabelLength = 63, balancingStrategy = 5, packetDuplication = 2, uploadCompression = 2, downloadCompression = 2)
    ),
    EnginePreset(
        "survival", "Survival", "Lossy UDP • label 42, dup 5, adaptive duplication",
        CottenDnsSettings(tunnelMode = "legacy", configPreset = "survival", resolverTransport = "auto", qnameLabelLength = 42, balancingStrategy = 3, packetDuplication = 5, adaptiveDuplication = true, uploadCompression = 1, downloadCompression = 1)
    ),
    EnginePreset(
        "tcp_survival", "TCP Survival", "Fallback over TCP/53 • dup 2, stable path",
        CottenDnsSettings(tunnelMode = "legacy", configPreset = "tcp-survival", resolverTransport = "tcp", qnameLabelLength = 63, balancingStrategy = 3, packetDuplication = 2)
    ),
    EnginePreset(
        "cottenmax_fast", "CottenMax Fast", "Max engine • hold 500ms, QNAME 101/253, inflight 256",
        CottenDnsSettings(tunnelMode = "cottenmax", configPreset = "speed", resolverTransport = "auto", qnameLabelLength = 63, cottenMaxHoldMs = 500, cottenMaxSafeQname = 101, cottenMaxMaxQname = 253, cottenMaxMaxAnswer = 1232, cottenMaxMaxInflight = 256, cottenMaxMaxPathWindow = 256, balancingStrategy = 5, packetDuplication = 2)
    ),
    EnginePreset(
        "cottenmax_survival", "CottenMax Survival", "Max + FEC 4+1 + loss guard + label jitter + adaptive dup",
        CottenDnsSettings(tunnelMode = "cottenmax", configPreset = "survival", resolverTransport = "auto", qnameLabelLength = 42, cottenMaxHoldMs = 700, cottenMaxSafeQname = 80, cottenMaxMaxQname = 180, cottenMaxMaxAnswer = 1024, cottenMaxMaxInflight = 128, cottenMaxMaxPathWindow = 64, cottenMaxQnameLossGuard = true, qnameLabelJitter = true, fecDownloadEnabled = true, fecDataShards = 4, fecParityShards = 1, adaptiveDuplication = true, balancingStrategy = 3, packetDuplication = 4)
    ),
    EnginePreset(
        "cottenmax_doh", "CottenMax DoH", "Max over encrypted DoH • 128B EDNS query padding",
        CottenDnsSettings(tunnelMode = "cottenmax", configPreset = "default", resolverTransport = "doh", dohPort = 443, dohPath = "/dns-query", dnsPaddingBlockSize = 128, qnameLabelLength = 63, cottenMaxHoldMs = 500, cottenMaxSafeQname = 101, cottenMaxMaxQname = 253, cottenMaxMaxAnswer = 1232, cottenMaxMaxInflight = 256, cottenMaxMaxPathWindow = 128)
    )
)

data class SoarSettings(
    val resolversText: String = "8.8.8.8:53\n1.1.1.1:53\n9.9.9.9:53",
    val tcpMode: String = "auto", // auto | on | only | off
    val discoverEnabled: Boolean = false,
    val discoveryCountry: String = "IR",
    val sampleRanges: Int = 0,
    val safeQname: Int = 101,
    val maxQname: Int = 253,
    val holdMs: Int = 500,
    val maxInflight: Int = 128,
    val maxPathWindow: Int = 32,
    val maxAnswer: Int = 1232,
    val maxStreams: Int = 64,
    val sessionIdleSec: Int = 90
) {
    fun parsedResolvers(): List<String> =
        resolversText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        val TCP_MODES = listOf("auto", "on", "only", "off")
    }
}

val SOAR_PRESETS = listOf(
    EnginePreset("balanced", "Balanced", "auto UDP/TCP • QNAME 101/253, inflight 128", SoarSettings(tcpMode = "auto", safeQname = 101, maxQname = 253, holdMs = 500, maxInflight = 128, maxPathWindow = 32, maxAnswer = 1232, maxStreams = 64)),
    EnginePreset("max_throughput", "Max Throughput", "inflight 512, window 64, 128 streams", SoarSettings(tcpMode = "auto", safeQname = 101, maxQname = 253, holdMs = 400, maxInflight = 512, maxPathWindow = 64, maxAnswer = 1232, maxStreams = 128)),
    EnginePreset("survival_ir", "Survival (IR Discovery)", "Discover IR resolvers • safe QNAME 80, hold 800ms", SoarSettings(tcpMode = "auto", discoverEnabled = true, discoveryCountry = "IR", safeQname = 80, maxQname = 180, holdMs = 800, maxInflight = 64, maxPathWindow = 16, maxAnswer = 1024, maxStreams = 32)),
    EnginePreset("tcp_only", "TCP/53 Only", "Force TCP/53 when UDP is blocked", SoarSettings(tcpMode = "only", safeQname = 101, maxQname = 253, holdMs = 600, maxInflight = 64, maxPathWindow = 16, maxAnswer = 1232, maxStreams = 32))
)

data class DnsttSettings(
    val transport: String = "udp", // udp | dot | doh
    val resolver: String = "1.1.1.1:53",
    val utls: String = DEFAULT_UTLS
) {
    fun parsedResolvers(): List<String> =
        resolver.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        const val DEFAULT_UTLS = "4*random,3*Firefox_120,1*Firefox_105,3*Chrome_120,1*Chrome_102,1*iOS_14,1*iOS_13"
        val TRANSPORTS = listOf("udp", "dot", "doh")
    }
}

data class NoizDnsSettings(
    val transport: String = "udp", // udp | dot | doh
    val resolver: String = "1.1.1.1:53",
    val utls: String = DnsttSettings.DEFAULT_UTLS,
    val enableNoiz: Boolean = true,
    val stealth: Boolean = false,
    val maxPayload: Int = 100,
    val deviceManufacturer: String = ""
) {
    fun parsedResolvers(): List<String> =
        resolver.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
}

val NOIZDNS_PRESETS = listOf(
    EnginePreset("standard", "Standard Noiz", "Base36 + CDN prefixes • maxPayload 100", NoizDnsSettings(enableNoiz = true, stealth = false, maxPayload = 100)),
    EnginePreset("stealth", "Stealth CDN", "Max cover traffic + 100% CDN prefixes", NoizDnsSettings(enableNoiz = true, stealth = true, maxPayload = 90)),
    EnginePreset("low_mtu", "Low MTU Safe", "Smaller 60-byte queries for strict DPI", NoizDnsSettings(enableNoiz = true, stealth = false, maxPayload = 60))
)

data class VayDnsSettings(
    val transport: String = "udp", // udp | dot | doh
    val resolver: String = "1.1.1.1:53",
    val utls: String = DnsttSettings.DEFAULT_UTLS,
    val recordType: String = "txt",
    val maxQnameLen: Int = 101,
    val maxNumLabels: Int = 0,
    val rpsLimit: Double = 0.0,
    val idleTimeout: String = "10s",
    val keepAlive: String = "2s",
    val reconnectMin: String = "500ms",
    val reconnectMax: String = "5s",
    val openStreamTimeout: String = "3s",
    val maxStreams: Int = 0,
    val udpWorkers: Int = 4,
    val udpSharedSocket: Boolean = false,
    val udpTimeout: String = "1s",
    val udpAcceptErrors: Boolean = false,
    val dnsttCompat: Boolean = false,
    val clientIdSize: Int = 2,
    val queueSize: Int = 128,
    val kcpWindowSize: Int = 0,
    val queueOverflow: String = "drop"
) {
    fun parsedResolvers(): List<String> =
        resolver.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        val RECORD_TYPES = listOf("txt", "null", "cname", "a", "aaaa", "mx", "ns", "srv", "caa")
        val OVERFLOW_MODES = listOf("drop", "block")
    }
}

val VAYDNS_PRESETS = listOf(
    EnginePreset("balanced", "Balanced TXT", "TXT, QNAME 101, 4 workers, queue 128", VayDnsSettings(recordType = "txt", maxQnameLen = 101, rpsLimit = 0.0, udpWorkers = 4, queueSize = 128, dnsttCompat = false)),
    EnginePreset("max_speed", "Max Speed", "QNAME 220, 8 workers, queue 256", VayDnsSettings(recordType = "txt", maxQnameLen = 220, rpsLimit = 0.0, udpWorkers = 8, queueSize = 256, dnsttCompat = false)),
    EnginePreset("restrictive", "Restrictive", "QNAME 80, RPS 4, A record fallback", VayDnsSettings(recordType = "a", maxQnameLen = 80, rpsLimit = 4.0, udpWorkers = 2, queueSize = 64, dnsttCompat = false)),
    EnginePreset("dnstt_compat", "DNSTT Compat", "Original 8-byte ClientID wire format", VayDnsSettings(recordType = "txt", maxQnameLen = 101, dnsttCompat = true))
)

data class SlipstreamSettings(
    val resolversText: String = "1.1.1.1:53",
    val authoritativeMode: Boolean = false,
    val congestionControl: String = "bbr", // bbr | dcubic
    val gso: Boolean = false,
    val keepAliveIntervalMs: Int = 5000,
    val idlePollIntervalMs: Int = 2000,
    val debugPoll: Boolean = false,
    val debugStreams: Boolean = false
) {
    fun parsedResolvers(): List<String> =
        resolversText.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        val CONGESTION_CONTROLS = listOf("bbr", "dcubic")
    }
}

val SLIPSTREAM_PRESETS = listOf(
    EnginePreset("bbr_fast", "BBR Fast", "Best throughput • keep-alive 400ms", SlipstreamSettings(congestionControl = "bbr", authoritativeMode = false, keepAliveIntervalMs = 400)),
    EnginePreset("dcubic_stable", "DCubic Stable", "Smoother on jittery links • keep-alive 1500ms", SlipstreamSettings(congestionControl = "dcubic", authoritativeMode = false, keepAliveIntervalMs = 1500)),
    EnginePreset("authoritative", "Authoritative Direct", "Direct to VPS IP:53 without recursive hop", SlipstreamSettings(congestionControl = "bbr", authoritativeMode = true, keepAliveIntervalMs = 400))
)

data class EngineSettings(
    val skirk: SkirkSettings = SkirkSettings(),
    val goose: GooseRelaySettings = GooseRelaySettings(),
    val flow: FlowDriverSettings = FlowDriverSettings(),
    val masterDns: MasterDnsSettings = MasterDnsSettings(),
    val cottenDns: CottenDnsSettings = CottenDnsSettings(),
    val soar: SoarSettings = SoarSettings(),
    val dnstt: DnsttSettings = DnsttSettings(),
    val noizDns: NoizDnsSettings = NoizDnsSettings(),
    val vayDns: VayDnsSettings = VayDnsSettings(),
    val slipstream: SlipstreamSettings = SlipstreamSettings()
)
