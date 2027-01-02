package io.openbox.vpn.core

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64

data class ParsedSidecarProfile(
    val engine: EngineType,
    val name: String,
    val group: String,
    val server: String,
    val port: Int,
    val proto: String,
    val canonicalUri: String,
    val configJson: String = "",
    val credentialsJson: String = "",
    val tokenJson: String = ""
)

data class SidecarLaunchSpec(
    val engine: EngineType,
    val args: List<String>,
    val readyMarker: String,
    val env: Map<String, String> = emptyMap(),
    val resolverPool: List<String> = emptyList(),
    val resolverArgIndex: Int = -1
)

/**
 * Pure-Kotlin codec & runtime config builder for all non-OpenVPN engines:
 * - Google-based: Skirk, GooseRelayVPN, FlowDriver
 * - DNS-based: MasterDNS, CottonDNS, Soar, DNSTT, NoizDNS, VayDNS, Slipstream
 * Reused directly by both Android and Windows Desktop.
 */
object SidecarProfileCodec {
    const val GOOSE_PREFIX = "goose://v1/"
    const val FLOW_PREFIX = "flow://v1/"
    const val SKIRK_PREFIX = "skirk:"
    const val MASTERDNS_PREFIX = "masterdns://v1/"
    const val COTTENDNS_PREFIX = "cottendns://v1/"
    const val SOAR_PREFIX = "soar://v1/"
    const val DNSTT_PREFIX = "dnstt://v1/"
    const val NOIZDNS_PREFIX = "noizdns://v1/"
    const val VAYDNS_PREFIX = "vaydns://v1/"
    const val SLIPSTREAM_PREFIX = "slipstream://v1/"

    val ALL_PREFIXES = listOf(
        SKIRK_PREFIX, GOOSE_PREFIX, FLOW_PREFIX,
        MASTERDNS_PREFIX, COTTENDNS_PREFIX, SOAR_PREFIX,
        DNSTT_PREFIX, NOIZDNS_PREFIX, VAYDNS_PREFIX, SLIPSTREAM_PREFIX
    )

    private val gson: Gson = GsonBuilder().disableHtmlEscaping().create()
    private val b64Enc = Base64.getUrlEncoder().withoutPadding()
    private val b64Dec = Base64.getUrlDecoder()

    fun detectEngine(storedOrRaw: String): EngineType {
        val t = storedOrRaw.trim()
        if (t.isEmpty()) return EngineType.OPENVPN
        return when {
            t.startsWith(SKIRK_PREFIX, ignoreCase = true) -> EngineType.SKIRK
            t.startsWith(GOOSE_PREFIX, ignoreCase = true) -> EngineType.GOOSE_RELAY
            t.startsWith(FLOW_PREFIX, ignoreCase = true) -> EngineType.FLOW_DRIVER
            t.startsWith(MASTERDNS_PREFIX, ignoreCase = true) -> EngineType.MASTER_DNS
            t.startsWith(COTTENDNS_PREFIX, ignoreCase = true) -> EngineType.COTTEN_DNS
            t.startsWith(SOAR_PREFIX, ignoreCase = true) -> EngineType.SOAR
            t.startsWith(DNSTT_PREFIX, ignoreCase = true) -> EngineType.DNSTT
            t.startsWith(NOIZDNS_PREFIX, ignoreCase = true) -> EngineType.NOIZ_DNS
            t.startsWith(VAYDNS_PREFIX, ignoreCase = true) -> EngineType.VAY_DNS
            t.startsWith(SLIPSTREAM_PREFIX, ignoreCase = true) -> EngineType.SLIPSTREAM
            OvpnUriCodec.isOvpnUri(t) -> EngineType.OPENVPN
            t.startsWith("{") -> {
                val obj = runCatching { JsonParser.parseString(t).asJsonObject }.getOrNull() ?: return EngineType.OPENVPN
                when {
                    obj.has("script_keys") || obj.has("relay_urls") || obj.has("tunnel_key") -> EngineType.GOOSE_RELAY
                    obj.has("storage_type") || obj.has("google_folder_id") || obj.has("credentials_json") -> EngineType.FLOW_DRIVER
                    obj.has("drive") && (obj.has("secret") || obj.has("tunnel")) -> EngineType.SKIRK
                    else -> EngineType.OPENVPN
                }
            }
            else -> EngineType.OPENVPN
        }
    }

    fun isSidecarInput(raw: String): Boolean = detectEngine(raw) != EngineType.OPENVPN

    fun prefixFor(engine: EngineType): String = when (engine) {
        EngineType.SKIRK -> SKIRK_PREFIX
        EngineType.GOOSE_RELAY -> GOOSE_PREFIX
        EngineType.FLOW_DRIVER -> FLOW_PREFIX
        EngineType.MASTER_DNS -> MASTERDNS_PREFIX
        EngineType.COTTEN_DNS -> COTTENDNS_PREFIX
        EngineType.SOAR -> SOAR_PREFIX
        EngineType.DNSTT -> DNSTT_PREFIX
        EngineType.NOIZ_DNS -> NOIZDNS_PREFIX
        EngineType.VAY_DNS -> VAYDNS_PREFIX
        EngineType.SLIPSTREAM -> SLIPSTREAM_PREFIX
        EngineType.OPENVPN -> error("OpenVPN has no sidecar prefix")
    }

    fun parse(raw: String, fallbackName: String = "Imported", credentialsOverride: String = ""): ParsedSidecarProfile {
        val t = raw.trim()
        return when (val engine = detectEngine(t)) {
            EngineType.SKIRK -> parseSkirk(t, fallbackName)
            EngineType.GOOSE_RELAY -> parseGoose(t, fallbackName)
            EngineType.FLOW_DRIVER -> parseFlow(t, fallbackName, credentialsOverride)
            EngineType.MASTER_DNS,
            EngineType.COTTEN_DNS,
            EngineType.SOAR,
            EngineType.DNSTT,
            EngineType.NOIZ_DNS,
            EngineType.VAY_DNS,
            EngineType.SLIPSTREAM -> parseDnsEnvelope(engine, t, fallbackName)
            EngineType.OPENVPN -> error("Not a sidecar profile")
        }
    }

    fun parseEnvelope(uri: String): ParsedSidecarProfile = parse(uri, "")

    fun encodeEnvelope(
        engine: EngineType,
        name: String,
        group: String,
        configJson: String,
        credentialsJson: String = "",
        tokenJson: String = ""
    ): String {
        if (engine == EngineType.SKIRK) return configJson.trim()
        val obj = JsonObject().apply {
            addProperty("name", name)
            addProperty("group", group)
            add("config", JsonParser.parseString(configJson).asJsonObject)
            if (credentialsJson.isNotBlank()) addProperty("credentials_json", credentialsJson.trim())
            if (tokenJson.isNotBlank()) addProperty("token_json", tokenJson.trim())
        }
        val b64 = b64Enc.encodeToString(gson.toJson(obj).toByteArray(StandardCharsets.UTF_8))
        return "${prefixFor(engine)}$b64"
    }

    fun updateMeta(storedUri: String, newName: String, newGroup: String, credentialsJson: String = ""): String {
        val engine = detectEngine(storedUri)
        if (engine == EngineType.SKIRK) return storedUri
        val parsed = parseEnvelope(storedUri)
        val creds = credentialsJson.ifBlank { parsed.credentialsJson }
        return encodeEnvelope(engine, newName, newGroup, parsed.configJson, creds, parsed.tokenJson)
    }

    private fun parseSkirk(raw: String, fallbackName: String): ParsedSidecarProfile =
        ParsedSidecarProfile(
            engine = EngineType.SKIRK,
            name = fallbackName.ifBlank { "Skirk" },
            group = "Skirk",
            server = "drive.googleapis.com",
            port = 443,
            proto = "skirk",
            canonicalUri = raw,
            configJson = raw
        )

    private fun parseGoose(raw: String, fallbackName: String): ParsedSidecarProfile {
        val (name, group, cfgObj) = if (raw.startsWith(GOOSE_PREFIX, ignoreCase = true)) {
            val env = decodeJsonEnvelope(raw.substring(GOOSE_PREFIX.length))
            val cfg = env.getAsJsonObject("config") ?: error("GooseRelay profile missing config")
            Triple(env.getStr("name") ?: fallbackName.ifBlank { "GooseRelay" }, env.getStr("group") ?: "GooseRelay", cfg)
        } else {
            Triple(fallbackName.ifBlank { "GooseRelay" }, "GooseRelay", JsonParser.parseString(raw).asJsonObject)
        }
        val host = cfgObj.getStr("google_host")?.takeIf { it.isNotBlank() } ?: "script.google.com"
        return ParsedSidecarProfile(
            engine = EngineType.GOOSE_RELAY,
            name = name,
            group = group,
            server = host,
            port = 443,
            proto = "goose",
            canonicalUri = encodeEnvelope(EngineType.GOOSE_RELAY, name, group, gson.toJson(cfgObj)),
            configJson = gson.toJson(cfgObj)
        )
    }

    private fun parseFlow(raw: String, fallbackName: String, credsOverride: String): ParsedSidecarProfile {
        val (name, group, cfgObj, creds, token) = if (raw.startsWith(FLOW_PREFIX, ignoreCase = true)) {
            val env = decodeJsonEnvelope(raw.substring(FLOW_PREFIX.length))
            val cfg = env.getAsJsonObject("config") ?: error("FlowDriver profile missing config")
            Quint(
                env.getStr("name") ?: fallbackName.ifBlank { "FlowDriver" },
                env.getStr("group") ?: "FlowDriver",
                cfg,
                credsOverride.ifBlank { env.getStr("credentials_json").orEmpty() },
                env.getStr("token_json").orEmpty()
            )
        } else {
            val obj = JsonParser.parseString(raw).asJsonObject
            val embeddedCreds = credsOverride.ifBlank { obj.getStr("credentials_json").orEmpty() }
            val embeddedToken = obj.getStr("token_json").orEmpty()
            obj.remove("credentials_json")
            obj.remove("token_json")
            Quint(fallbackName.ifBlank { "FlowDriver" }, "FlowDriver", obj, embeddedCreds, embeddedToken)
        }
        val targetIp = cfgObj.getAsJsonObject("transport")?.getStr("TargetIP").orEmpty()
        return ParsedSidecarProfile(
            engine = EngineType.FLOW_DRIVER,
            name = name,
            group = group,
            server = targetIp.substringBefore(':').ifBlank { "www.googleapis.com" },
            port = targetIp.substringAfter(':', "443").toIntOrNull() ?: 443,
            proto = "flow",
            canonicalUri = encodeEnvelope(EngineType.FLOW_DRIVER, name, group, gson.toJson(cfgObj), creds, token),
            configJson = gson.toJson(cfgObj),
            credentialsJson = creds,
            tokenJson = token
        )
    }

    private fun parseDnsEnvelope(engine: EngineType, raw: String, fallbackName: String): ParsedSidecarProfile {
        val prefix = prefixFor(engine)
        val env = decodeJsonEnvelope(raw.substring(prefix.length))
        val cfg = env.getAsJsonObject("config") ?: error("${engine.label} profile missing config")
        val name = env.getStr("name") ?: fallbackName.ifBlank { engine.label }
        val group = env.getStr("group") ?: engine.label
        val server = cfg.getStr("domain")
            ?: cfg.getStr("zone")
            ?: cfg.getAsJsonArray("domains")?.firstOrNull()?.asString
            ?: "dns"
        return ParsedSidecarProfile(
            engine = engine,
            name = name,
            group = group,
            server = server,
            port = 53,
            proto = engine.id,
            canonicalUri = encodeEnvelope(engine, name, group, gson.toJson(cfg)),
            configJson = gson.toJson(cfg)
        )
    }

    fun prepareLaunchSpec(
        storedUri: String,
        workDir: File,
        socksPort: Int,
        extraEnv: Map<String, String> = emptyMap(),
        engineSettings: EngineSettings = EngineSettings()
    ): SidecarLaunchSpec {
        workDir.mkdirs()
        val parsed = parseEnvelope(storedUri)
        val env = LinkedHashMap<String, String>(extraEnv)
        env.putIfAbsent("HOME", workDir.absolutePath)
        env.putIfAbsent("TMPDIR", workDir.absolutePath)

        return when (parsed.engine) {
            EngineType.SKIRK -> buildSkirkSpec(parsed, workDir, socksPort, env, engineSettings.skirk)
            EngineType.GOOSE_RELAY -> buildGooseSpec(parsed, workDir, socksPort, env, engineSettings.goose)
            EngineType.FLOW_DRIVER -> buildFlowSpec(parsed, workDir, socksPort, env, engineSettings.flow)
            EngineType.MASTER_DNS -> buildMasterDnsSpec(parsed, workDir, socksPort, env, engineSettings.masterDns)
            EngineType.COTTEN_DNS -> buildCottenDnsSpec(parsed, workDir, socksPort, env, engineSettings.cottenDns)
            EngineType.SOAR -> buildSoarSpec(parsed, workDir, socksPort, env, engineSettings.soar)
            EngineType.DNSTT -> buildNoizOrDnsttSpec(parsed, socksPort, env, engineSettings.dnstt.transport, engineSettings.dnstt.resolver, engineSettings.dnstt.utls, false, false, 0, "", EngineType.DNSTT)
            EngineType.NOIZ_DNS -> buildNoizOrDnsttSpec(parsed, socksPort, env, engineSettings.noizDns.transport, engineSettings.noizDns.resolver, engineSettings.noizDns.utls, engineSettings.noizDns.enableNoiz, engineSettings.noizDns.stealth, engineSettings.noizDns.maxPayload, engineSettings.noizDns.deviceManufacturer, EngineType.NOIZ_DNS)
            EngineType.VAY_DNS -> buildVayDnsSpec(parsed, socksPort, env, engineSettings.vayDns)
            EngineType.SLIPSTREAM -> buildSlipstreamSpec(parsed, workDir, socksPort, env, engineSettings.slipstream)
            EngineType.OPENVPN -> error("OpenVPN does not use a sidecar process")
        }
    }

    private fun buildSkirkSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, sk: SkirkSettings): SidecarLaunchSpec {
        val cfgFile = File(workDir, "skirk_client.skirk")
        cfgFile.writeText(parsed.configJson, StandardCharsets.UTF_8)
        val args = mutableListOf("serve-client", "--config", cfgFile.absolutePath, "--listen", "127.0.0.1:$socksPort")
        if (sk.routeMode.isNotBlank()) { args.add("--route-mode"); args.add(sk.routeMode.trim()) }
        if (sk.googleIp.isNotBlank() && sk.routeMode.contains("pinned")) { args.add("--google-ip"); args.add(sk.googleIp.trim()) }
        if (sk.pollIntervalMs > 0) { args.add("--poll-ms"); args.add(sk.pollIntervalMs.toString()) }
        if (sk.burstPoll) {
            args.add("--burst-poll")
            if (sk.burstPollMs > 0) { args.add("--burst-poll-ms"); args.add(sk.burstPollMs.toString()) }
            if (sk.burstPollWindowMs > 0) { args.add("--burst-poll-window-ms"); args.add(sk.burstPollWindowMs.toString()) }
        } else {
            args.add("--no-burst-poll")
        }
        if (sk.uploadConcurrency > 0) { args.add("--upload-concurrency"); args.add(sk.uploadConcurrency.toString()) }
        if (sk.downloadConcurrency > 0) { args.add("--download-concurrency"); args.add(sk.downloadConcurrency.toString()) }
        if (sk.concurrency > 0) { args.add("--concurrency"); args.add(sk.concurrency.toString()) }
        if (sk.chunkSize > 0) { args.add("--chunk-size"); args.add(sk.chunkSize.toString()) }
        if (sk.transport.isNotBlank()) { args.add("--transport"); args.add(sk.transport.trim()) }
        if (sk.upstreamProxy.isNotBlank()) { args.add("--upstream-proxy"); args.add(sk.upstreamProxy.trim()) }
        if (sk.clientId.isNotBlank()) { args.add("--client-id"); args.add(sk.clientId.trim()) }
        if (sk.observe) args.add("--observe")
        return SidecarLaunchSpec(EngineType.SKIRK, args, "skirk client SOCKS5 listening on", env)
    }

    private fun buildGooseSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, g: GooseRelaySettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        cfg.addProperty("socks_host", "127.0.0.1")
        cfg.addProperty("socks_port", socksPort)
        cfg.addProperty("socks_user", "")
        cfg.addProperty("socks_pass", "")
        if (g.googleHost.isNotBlank()) cfg.addProperty("google_host", g.googleHost.trim().substringBefore(':'))
        g.parsedSniList().takeIf { it.isNotEmpty() }?.let { snis -> cfg.add("sni", JsonArray().apply { snis.forEach { add(it) } }) }
        if (g.coalesceStepMs >= 0) cfg.addProperty("coalesce_step_ms", g.coalesceStepMs)
        if (g.idleSlotsPerBucket in 1..3) cfg.addProperty("idle_slots_per_bucket", g.idleSlotsPerBucket)
        cfg.addProperty("debug_timing", g.debugTiming)
        g.parsedScriptKeys().takeIf { it.isNotEmpty() }?.let { ks -> cfg.add("script_keys", JsonArray().apply { ks.forEach { add(it) } }) }
        g.parsedRelayUrls().takeIf { it.isNotEmpty() }?.let { rs -> cfg.add("relay_urls", JsonArray().apply { rs.forEach { add(it) } }) }
        val cfgFile = File(workDir, "goose_client.json")
        cfgFile.writeText(gson.toJson(cfg), StandardCharsets.UTF_8)
        return SidecarLaunchSpec(EngineType.GOOSE_RELAY, listOf("--config", cfgFile.absolutePath), "ready: local SOCKS5 is listening on", env)
    }

    private fun buildFlowSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, fl: FlowDriverSettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        cfg.addProperty("listen_addr", "127.0.0.1:$socksPort")
        if (fl.refreshRateMs > 0) cfg.addProperty("refresh_rate_ms", fl.refreshRateMs)
        if (fl.flushRateMs > 0) cfg.addProperty("flush_rate_ms", fl.flushRateMs)
        if (fl.googleFolderId.isNotBlank()) cfg.addProperty("google_folder_id", fl.googleFolderId.trim())
        if (fl.clientId.isNotBlank()) cfg.addProperty("client_id", fl.clientId.trim())
        val tr = if (cfg.has("transport") && cfg.get("transport").isJsonObject) cfg.getAsJsonObject("transport") else JsonObject().also { cfg.add("transport", it) }
        if (fl.targetIp.isNotBlank()) {
            val t = fl.targetIp.trim()
            tr.addProperty("TargetIP", if (t.contains(':')) t else "$t:443")
        }
        if (fl.sni.isNotBlank()) tr.addProperty("SNI", fl.sni.trim())
        if (fl.hostHeader.isNotBlank()) tr.addProperty("HostHeader", fl.hostHeader.trim())
        if (fl.insecureSkipVerify) tr.addProperty("InsecureSkipVerify", true)
        val cfgFile = File(workDir, "flow_client.json")
        cfgFile.writeText(gson.toJson(cfg), StandardCharsets.UTF_8)
        val credsFile = File(workDir, "flow_credentials.json")
        if (parsed.credentialsJson.isNotBlank()) credsFile.writeText(parsed.credentialsJson, StandardCharsets.UTF_8)
        val tokenFile = File(workDir, "flow_credentials.json.token")
        if (parsed.tokenJson.isNotBlank()) tokenFile.writeText(parsed.tokenJson, StandardCharsets.UTF_8)
        return SidecarLaunchSpec(EngineType.FLOW_DRIVER, listOf("-c", cfgFile.absolutePath, "-gc", credsFile.absolutePath), "Listening for SOCKS5 on", env)
    }

    private fun buildMasterDnsSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, m: MasterDnsSettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        val domains = cfg.getStringList("domains").ifEmpty { listOfNotNull(cfg.getStr("domain")) }
        val key = cfg.getStr("encryption_key").orEmpty()
        val encMethod = if (m.dataEncryptionMethod in 0..5) m.dataEncryptionMethod else (cfg.getInt("data_encryption_method") ?: 1)
        val resolvers = m.parsedResolvers().ifEmpty { cfg.getStringList("resolvers") }.ifEmpty { listOf("8.8.8.8", "1.1.1.1") }

        val resFile = File(workDir, "masterdns_resolvers.txt")
        resFile.writeText(resolvers.joinToString("\n") + "\n", StandardCharsets.UTF_8)

        val toml = buildString {
            appendLine("DOMAINS = ${tomlStringArray(domains)}")
            appendLine("DATA_ENCRYPTION_METHOD = $encMethod")
            appendLine("ENCRYPTION_KEY = ${tomlString(key)}")
            appendLine("PROTOCOL_TYPE = \"SOCKS5\"")
            appendLine("LISTEN_IP = \"127.0.0.1\"")
            appendLine("LISTEN_PORT = $socksPort")
            appendLine("SOCKS5_AUTH = false")
            appendLine("LOCAL_DNS_ENABLED = ${m.localDnsEnabled}")
            appendLine("RESOLVER_BALANCING_STRATEGY = ${m.balancingStrategy.coerceIn(0, 9)}")
            appendLine("PACKET_DUPLICATION_COUNT = ${m.packetDuplication.coerceIn(1, 10)}")
            appendLine("SETUP_PACKET_DUPLICATION_COUNT = ${m.setupDuplication.coerceIn(m.packetDuplication.coerceIn(1, 10), 12)}")
            appendLine("STREAM_RESOLVER_FAILOVER_RESEND_THRESHOLD = ${m.failoverResendThreshold.coerceIn(1, 256)}")
            appendLine("STREAM_RESOLVER_FAILOVER_COOLDOWN = ${m.failoverCooldownSec.coerceIn(0.1, 120.0)}")
            appendLine("RECHECK_INACTIVE_SERVERS_ENABLED = ${m.recheckInactive}")
            appendLine("AUTO_SAVE_RANKED_RESOLVERS = ${m.autoSaveRankedResolvers}")
            appendLine("AUTO_DISABLE_TIMEOUT_SERVERS = ${m.autoDisableTimeout}")
            appendLine("AUTO_DISABLE_TIMEOUT_WINDOW_SECONDS = ${m.autoDisableWindowSec.coerceIn(1.0, 86400.0)}")
            appendLine("BASE_ENCODE_DATA = ${m.baseEncodeData}")
            appendLine("UPLOAD_COMPRESSION_TYPE = ${m.uploadCompression.coerceIn(0, 3)}")
            appendLine("DOWNLOAD_COMPRESSION_TYPE = ${m.downloadCompression.coerceIn(0, 3)}")
            appendLine("COMPRESSION_MIN_SIZE = ${m.compressionMinSize.coerceAtLeast(120)}")
            appendLine("RX_TX_WORKERS = ${m.rxTxWorkers.coerceIn(1, 32)}")
            appendLine("TUNNEL_PROCESS_WORKERS = ${m.tunnelProcessWorkers.coerceIn(1, 32)}")
            appendLine("MIN_UPLOAD_MTU = ${m.minUploadMtu.coerceAtLeast(0)}")
            appendLine("MIN_DOWNLOAD_MTU = ${m.minDownloadMtu.coerceAtLeast(0)}")
            appendLine("MAX_UPLOAD_MTU = ${m.maxUploadMtu.coerceAtLeast(0)}")
            appendLine("MAX_DOWNLOAD_MTU = ${m.maxDownloadMtu.coerceAtLeast(0)}")
            appendLine("MICRO_BURST_TEST_ENABLED = ${m.microBurstEnabled}")
            appendLine("MAX_ACTIVE_RESOLVERS = ${m.maxActiveResolvers.coerceAtLeast(0)}")
            appendLine("MAX_BURST_LOSS_RATIO = ${m.maxBurstLossRatio.coerceIn(0.0, 1.0)}")
            appendLine("SESSION_INIT_RACING_COUNT = ${m.sessionInitRacingCount.coerceIn(1, 5)}")
            appendLine("ARQ_WINDOW_SIZE = ${m.arqWindowSize.coerceIn(64, 16384)}")
        }
        val cfgFile = File(workDir, "masterdns_client.toml")
        cfgFile.writeText(toml, StandardCharsets.UTF_8)
        return SidecarLaunchSpec(
            EngineType.MASTER_DNS,
            listOf("-config", cfgFile.absolutePath, "-resolvers", resFile.absolutePath),
            "127.0.0.1:$socksPort",
            env
        )
    }

    private fun buildCottenDnsSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, c: CottenDnsSettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        val domains = cfg.getStringList("domains").ifEmpty { listOfNotNull(cfg.getStr("domain")) }
        val key = cfg.getStr("encryption_key").orEmpty()
        val encMethod = cfg.getInt("data_encryption_method") ?: 3
        val mode = c.tunnelMode.ifBlank { cfg.getStr("tunnel_mode") ?: "legacy" }
        val resolvers = c.parsedResolvers().ifEmpty { cfg.getStringList("resolvers") }.ifEmpty { listOf("8.8.8.8", "1.1.1.1") }

        val resFile = File(workDir, "cottendns_resolvers.txt")
        resFile.writeText(resolvers.joinToString("\n") + "\n", StandardCharsets.UTF_8)

        val encHop = c.resolverTransport.lowercase() in setOf("dot", "doh", "doh3", "doq")
        val safePadding = if (encHop) c.dnsPaddingBlockSize.coerceAtLeast(0) else 0
        val toml = buildString {
            if (c.configPreset.isNotBlank() && c.configPreset != "default") {
                appendLine("CONFIG_PRESET = ${tomlString(c.configPreset.trim())}")
            }
            appendLine("TUNNEL_MODE = ${tomlString(mode)}")
            appendLine("QNAME_LABEL_LENGTH = ${c.qnameLabelLength.coerceIn(20, 63)}")
            appendLine("DOMAINS = ${tomlStringArray(domains)}")
            appendLine("STANDBY_DOMAINS = ${tomlStringArray(c.parsedStandbyDomains())}")
            appendLine("QUERY_TYPES = ${tomlStringArray(c.parsedQueryTypes())}")
            appendLine("DATA_ENCRYPTION_METHOD = $encMethod")
            appendLine("ENCRYPTION_KEY = ${tomlString(key)}")
            appendLine("PROTOCOL_TYPE = \"SOCKS5\"")
            appendLine("LISTEN_IP = \"127.0.0.1\"")
            appendLine("LISTEN_PORT = $socksPort")
            appendLine("SOCKS5_AUTH = false")
            appendLine("RESOLVER_TRANSPORT = ${tomlString(c.resolverTransport.ifBlank { "auto" })}")
            appendLine("RESOLVER_DOT_PORT = ${c.dotPort.coerceIn(1, 65535)}")
            appendLine("RESOLVER_DOH_PORT = ${c.dohPort.coerceIn(1, 65535)}")
            appendLine("RESOLVER_DOH_PATH = ${tomlString(c.dohPath.ifBlank { "/dns-query" })}")
            appendLine("RESOLVER_DOQ_PORT = ${c.doqPort.coerceIn(1, 65535)}")
            if (c.tlsServerName.isNotBlank()) appendLine("RESOLVER_TLS_SERVER_NAME = ${tomlString(c.tlsServerName.trim())}")
            if (c.tlsPin.isNotBlank()) appendLine("RESOLVER_TLS_PIN = ${tomlString(c.tlsPin.trim())}")
            appendLine("RESOLVER_TLS_INSECURE_SKIP_VERIFY = ${c.tlsInsecureSkipVerify}")
            appendLine("RESOLVER_HTTP3_FALLBACK = ${c.http3Fallback}")
            appendLine("DNS_PADDING_BLOCK_SIZE = $safePadding")
            appendLine("DUPLICATION_PREFER_DISTINCT_DOMAINS = ${c.duplicationDistinctDomains}")
            appendLine("ADAPTIVE_DUPLICATION = ${c.adaptiveDuplication}")
            appendLine("ADAPTIVE_DUPLICATION_TARGET_DELIVERY = ${c.adaptiveTargetDelivery.coerceIn(0.5, 0.999)}")
            appendLine("RESOLVER_BALANCING_STRATEGY = ${c.balancingStrategy.coerceIn(1, 5)}")
            appendLine("PACKET_DUPLICATION_COUNT = ${c.packetDuplication.coerceIn(1, 10)}")
            appendLine("UPLOAD_COMPRESSION_TYPE = ${c.uploadCompression.coerceIn(0, 3)}")
            appendLine("DOWNLOAD_COMPRESSION_TYPE = ${c.downloadCompression.coerceIn(0, 3)}")
            appendLine("COTTENMAX_HOLD_MILLISECONDS = ${c.cottenMaxHoldMs.coerceIn(0, 1500)}")
            appendLine("COTTENMAX_SAFE_QNAME = ${c.cottenMaxSafeQname.coerceIn(40, 253)}")
            appendLine("COTTENMAX_MAX_QNAME = ${c.cottenMaxMaxQname.coerceIn(60, 253)}")
            appendLine("COTTENMAX_MAX_ANSWER = ${c.cottenMaxMaxAnswer.coerceIn(512, 4096)}")
            appendLine("COTTENMAX_MAX_INFLIGHT = ${c.cottenMaxMaxInflight.coerceIn(1, 4096)}")
            appendLine("COTTENMAX_MAX_PATH_WINDOW = ${c.cottenMaxMaxPathWindow.coerceIn(1, 1024)}")
            appendLine("COTTENMAX_FAILOVER_AFTER_MILLISECONDS = ${c.cottenMaxFailoverMs.coerceAtLeast(500)}")
            appendLine("COTTENMAX_SESSION_IDLE_MILLISECONDS = ${c.cottenMaxSessionIdleMs.coerceAtLeast(10000)}")
            appendLine("COTTENMAX_QNAME_LOSS_GUARD = ${c.cottenMaxQnameLossGuard}")
            appendLine("QNAME_LABEL_COUNT_JITTER = ${c.qnameLabelJitter}")
            appendLine("COTTENMAX_FEC_DOWNLOAD_ENABLED = ${c.fecDownloadEnabled}")
            appendLine("COTTENMAX_FEC_DATA_SHARDS = ${c.fecDataShards.coerceIn(1, 32)}")
            appendLine("COTTENMAX_FEC_PARITY_SHARDS = ${c.fecParityShards.coerceIn(1, 16)}")
            appendLine("RESOLVER_DISCOVERY_ENABLED = ${c.discoveryEnabled}")
            appendLine("RESOLVER_DISCOVERY_COUNTRY = ${tomlString(c.discoveryCountry.trim())}")
            appendLine("RESOLVER_DISCOVERY_SAMPLE_RANGES = ${c.discoverySampleRanges.coerceAtLeast(0)}")
            appendLine("RESOLVER_DISCOVERY_WANT = ${c.discoveryWant.coerceIn(1, 4096)}")
            appendLine("RESOLVER_DISCOVERY_CONCURRENCY = ${c.discoveryConcurrency.coerceIn(1, 64)}")
            appendLine("RESOLVER_DISCOVERY_PACE_MILLISECONDS = ${c.discoveryPaceMs.coerceAtLeast(0)}")
            if (c.discoveryNetworkId.isNotBlank()) appendLine("RESOLVER_DISCOVERY_NETWORK_ID = ${tomlString(c.discoveryNetworkId.trim())}")
        }
        val cfgFile = File(workDir, "cottendns_client.toml")
        cfgFile.writeText(toml, StandardCharsets.UTF_8)
        return SidecarLaunchSpec(
            EngineType.COTTEN_DNS,
            listOf("-config", cfgFile.absolutePath, "-resolvers", resFile.absolutePath),
            "127.0.0.1:$socksPort",
            env
        )
    }

    private fun buildSoarSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, s: SoarSettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        val zone = cfg.getStr("zone").orEmpty()
        val pubkey = cfg.getStr("pubkey").orEmpty()
        val resolvers = s.parsedResolvers().ifEmpty { cfg.getStringList("resolvers") }.ifEmpty { listOf("8.8.8.8:53", "1.1.1.1:53") }
        val args = mutableListOf(
            "-zone", zone,
            "-pubkey", pubkey,
            "-listen", "127.0.0.1:$socksPort",
            "-resolvers", resolvers.joinToString(","),
            "-tcp", s.tcpMode.ifBlank { cfg.getStr("tcp_mode") ?: "auto" },
            "-safe-qname", s.safeQname.coerceIn(40, 253).toString(),
            "-max-qname", s.maxQname.coerceIn(60, 253).toString(),
            "-hold-ms", s.holdMs.coerceIn(0, 5000).toString(),
            "-max-inflight", s.maxInflight.coerceIn(1, 1024).toString(),
            "-max-path-window", s.maxPathWindow.coerceIn(1, 256).toString(),
            "-max-answer", s.maxAnswer.coerceIn(512, 4096).toString(),
            "-max-streams", s.maxStreams.coerceIn(1, 256).toString(),
            "-session-idle-s", s.sessionIdleSec.coerceIn(10, 600).toString()
        )
        if (s.discoverEnabled) {
            args.add("-discover")
            if (s.discoveryCountry.isNotBlank()) { args.add("-country"); args.add(s.discoveryCountry.trim()) }
            if (s.sampleRanges > 0) { args.add("-sample-ranges"); args.add(s.sampleRanges.toString()) }
            args.add("-cache-file"); args.add(File(workDir, "soar_cache.json").absolutePath)
        }
        return SidecarLaunchSpec(EngineType.SOAR, args, "Soar SOCKS5 listening on", env)
    }

    private fun formatResolverForTransport(tr: String, raw: String): String = when (tr) {
        "doh" -> if (raw.startsWith("http")) raw else "https://$raw/dns-query"
        "dot" -> normalizeHostPort(raw, 853)
        else -> normalizeHostPort(raw, 53)
    }

    private fun buildNoizOrDnsttSpec(
        parsed: ParsedSidecarProfile,
        socksPort: Int,
        env: Map<String, String>,
        transport: String,
        resolverOverride: String,
        utls: String,
        enableNoiz: Boolean,
        stealth: Boolean,
        maxPayload: Int,
        deviceManufacturer: String,
        engine: EngineType
    ): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        val domain = cfg.getStr("domain").orEmpty()
        val pubkey = cfg.getStr("pubkey").orEmpty()
        val tr = transport.ifBlank { cfg.getStr("transport") ?: "udp" }.lowercase()
        val poolRaw = resolverOverride.split(',', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf(cfg.getStr("resolver").orEmpty().ifBlank { "1.1.1.1:53" }) }
        val pool = poolRaw.map { formatResolverForTransport(tr, it) }.distinct()
        val args = mutableListOf<String>()
        when (tr) {
            "doh" -> { args.add("-doh"); args.add(pool.first()) }
            "dot" -> { args.add("-dot"); args.add(pool.first()) }
            else -> { args.add("-udp"); args.add(pool.first()) }
        }
        args.add("-pubkey"); args.add(pubkey)
        if (utls.isNotBlank()) { args.add("-utls"); args.add(utls.trim()) }
        if (enableNoiz) {
            args.add("-noiz")
            if (stealth) args.add("-stealth")
            if (maxPayload > 0) { args.add("-max-payload"); args.add(maxPayload.toString()) }
            if (deviceManufacturer.isNotBlank()) { args.add("-device-manufacturer"); args.add(deviceManufacturer.trim()) }
        }
        args.add(domain)
        args.add("127.0.0.1:$socksPort")
        return SidecarLaunchSpec(engine, args, "127.0.0.1:$socksPort", env, resolverPool = pool, resolverArgIndex = 1)
    }

    private fun buildVayDnsSpec(parsed: ParsedSidecarProfile, socksPort: Int, env: Map<String, String>, v: VayDnsSettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        val domain = cfg.getStr("domain").orEmpty()
        val pubkey = cfg.getStr("pubkey").orEmpty()
        val tr = v.transport.ifBlank { cfg.getStr("transport") ?: "udp" }.lowercase()
        val poolRaw = v.parsedResolvers()
            .ifEmpty { listOf(cfg.getStr("resolver").orEmpty().ifBlank { "1.1.1.1:53" }) }
        val pool = poolRaw.map { formatResolverForTransport(tr, it) }.distinct()
        val args = mutableListOf<String>()
        when (tr) {
            "doh" -> { args.add("-doh"); args.add(pool.first()) }
            "dot" -> { args.add("-dot"); args.add(pool.first()) }
            else -> { args.add("-udp"); args.add(pool.first()) }
        }
        args.add("-pubkey"); args.add(pubkey)
        args.add("-domain"); args.add(domain)
        args.add("-listen"); args.add("127.0.0.1:$socksPort")
        if (v.utls.isNotBlank()) { args.add("-utls"); args.add(v.utls.trim()) }
        args.add("-record-type"); args.add(v.recordType.ifBlank { "txt" }.lowercase())
        args.add("-max-qname-len"); args.add(v.maxQnameLen.coerceIn(0, 253).toString())
        if (v.maxNumLabels > 0) { args.add("-max-num-labels"); args.add(v.maxNumLabels.toString()) }
        if (v.rpsLimit > 0.0) { args.add("-rps"); args.add(v.rpsLimit.toString()) }
        if (v.idleTimeout.isNotBlank()) { args.add("-idle-timeout"); args.add(v.idleTimeout.trim()) }
        if (v.keepAlive.isNotBlank()) { args.add("-keepalive"); args.add(v.keepAlive.trim()) }
        if (v.reconnectMin.isNotBlank()) { args.add("-reconnect-min"); args.add(v.reconnectMin.trim()) }
        if (v.reconnectMax.isNotBlank()) { args.add("-reconnect-max"); args.add(v.reconnectMax.trim()) }
        if (v.openStreamTimeout.isNotBlank()) { args.add("-open-stream-timeout"); args.add(v.openStreamTimeout.trim()) }
        if (v.maxStreams > 0) { args.add("-max-streams"); args.add(v.maxStreams.toString()) }
        if (v.udpWorkers > 0) { args.add("-udp-workers"); args.add(v.udpWorkers.toString()) }
        if (v.udpSharedSocket) args.add("-udp-shared-socket")
        if (v.udpTimeout.isNotBlank()) { args.add("-udp-timeout"); args.add(v.udpTimeout.trim()) }
        if (v.udpAcceptErrors) args.add("-udp-accept-errors")
        if (v.dnsttCompat) {
            args.add("-dnstt-compat")
        } else {
            args.add("-clientid-size"); args.add(v.clientIdSize.coerceIn(1, 8).toString())
        }
        if (v.queueSize > 0) { args.add("-queue-size"); args.add(v.queueSize.toString()) }
        if (v.kcpWindowSize > 0) { args.add("-kcp-window-size"); args.add(v.kcpWindowSize.toString()) }
        if (v.queueOverflow.isNotBlank()) { args.add("-queue-overflow"); args.add(v.queueOverflow.trim()) }
        return SidecarLaunchSpec(EngineType.VAY_DNS, args, "127.0.0.1:$socksPort", env, resolverPool = pool, resolverArgIndex = 1)
    }

    private fun buildSlipstreamSpec(parsed: ParsedSidecarProfile, workDir: File, socksPort: Int, env: Map<String, String>, sl: SlipstreamSettings): SidecarLaunchSpec {
        val cfg = JsonParser.parseString(parsed.configJson).asJsonObject
        val domain = cfg.getStr("domain").orEmpty()
        val certPem = cfg.getStr("cert_pem").orEmpty()
        val resolvers = sl.parsedResolvers().ifEmpty { cfg.getStringList("resolvers") }.ifEmpty { listOf("1.1.1.1:53") }
        val args = mutableListOf(
            "--tcp-listen-host", "127.0.0.1",
            "--tcp-listen-port", socksPort.toString(),
            "--domain", domain,
            "--congestion-control", sl.congestionControl.ifBlank { "bbr" },
            "--keep-alive-interval", sl.keepAliveIntervalMs.coerceIn(200, 60000).toString()
        )
        val rFlag = if (sl.authoritativeMode) "--authoritative" else "--resolver"
        resolvers.forEach { r ->
            args.add(rFlag)
            args.add(normalizeHostPort(r, 53))
        }
        if (certPem.isNotBlank()) {
            val certFile = File(workDir, "slipstream_cert.pem")
            certFile.writeText(certPem, StandardCharsets.UTF_8)
            args.add("--cert")
            args.add(certFile.absolutePath)
        }
        if (sl.gso) args.add("--gso")
        if (sl.debugPoll) args.add("--debug-poll")
        if (sl.debugStreams) args.add("--debug-streams")
        return SidecarLaunchSpec(EngineType.SLIPSTREAM, args, "Listening", env)
    }

    private fun normalizeHostPort(raw: String, defaultPort: Int): String {
        val t = raw.trim()
        if (t.startsWith("[")) return if (t.contains("]:")) t else "$t:$defaultPort"
        val colonCount = t.count { it == ':' }
        return when {
            colonCount == 0 -> "$t:$defaultPort"
            colonCount == 1 -> t
            else -> "[$t]:$defaultPort"
        }
    }

    private fun tomlString(s: String): String =
        "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\""

    private fun tomlStringArray(items: List<String>): String =
        "[" + items.joinToString(", ") { tomlString(it) } + "]"

    private fun decodeJsonEnvelope(b64: String): JsonObject {
        val clean = b64.trim().replace("=", "")
        val bytes = b64Dec.decode(clean)
        return JsonParser.parseString(String(bytes, StandardCharsets.UTF_8)).asJsonObject
    }

    private fun JsonObject.getStr(key: String): String? =
        if (has(key) && get(key).isJsonPrimitive) get(key).asString else null

    private fun JsonObject.getInt(key: String): Int? =
        if (has(key) && get(key).isJsonPrimitive) runCatching { get(key).asInt }.getOrNull() else null

    private fun JsonObject.getStringList(key: String): List<String> {
        if (!has(key) || !get(key).isJsonArray) return emptyList()
        return getAsJsonArray(key).mapNotNull { el ->
            if (el.isJsonPrimitive) el.asString.trim().takeIf { it.isNotEmpty() } else null
        }
    }

    private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
}
