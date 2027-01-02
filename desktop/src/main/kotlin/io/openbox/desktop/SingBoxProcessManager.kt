package io.openbox.desktop

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.openbox.vpn.core.EngineType
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.SidecarProfileCodec
import io.openbox.vpn.core.SingBoxConfigBuilder
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Manages the sing-box desktop executable (sing-box.exe on Windows, sing-box on Linux/macOS):
 * - System Proxy mode (no Admin required): mixed inbound + Windows system proxy
 * - TUN mode (Admin required): virtual interface full VPN
 * - Real-time speed/bytes via Clash API /traffic & /connections
 * - Real Exit IP probed through loopback HTTP proxy
 */
class SingBoxProcessManager(
    private val onLog: (String) -> Unit,
    private val onState: (DesktopVpnState) -> Unit,
    private val onTraffic: (LiveTrafficState) -> Unit,
    private val onPersistDelta: (profileId: String, deltaUp: Long, deltaDown: Long) -> Unit
) {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val configFile = File(DesktopStore.homeDir, "active_config.json")

    @Volatile private var process: Process? = null
    @Volatile private var sidecarProcess: Process? = null
    @Volatile private var running = false
    private val launchGen = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var currentProfileId = ""
    @Volatile private var currentProfileName = ""
    @Volatile private var connectedSinceMs = 0L
    @Volatile private var resolvedIp = ""
    @Volatile private var endpointAddr = ""
    @Volatile private var exitIp = ""
    @Volatile private var curUpTotal = 0L
    @Volatile private var curDownTotal = 0L
    @Volatile private var persistedUp = 0L
    @Volatile private var persistedDown = 0L
    @Volatile private var connected = false
    @Volatile private var activeProxyMode = false
    @Volatile private var activeProxyPort = 10808

    fun locateBinary(): File? = locateNamedBinary("sing-box")

    fun locateSidecarBinary(engine: EngineType): File? =
        engine.binaryBaseName?.let { locateNamedBinary(it) }

    private fun locateNamedBinary(baseName: String): File? {
        val isWin = System.getProperty("os.name").lowercase().contains("win")
        val exeName = if (isWin) "$baseName.exe" else baseName
        val userDir = File(System.getProperty("user.dir") ?: ".")
        val codeDir = runCatching {
            File(SingBoxProcessManager::class.java.protectionDomain.codeSource.location.toURI()).parentFile
        }.getOrNull()
        val resourcesDir = System.getProperty("compose.application.resources.dir")?.let { File(it) }
        val appExeDir = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let { File(it).parentFile }
        val candidates = listOfNotNull(
            appExeDir?.let { File(it, "bin/$exeName") },
            codeDir?.parentFile?.let { File(it, "bin/$exeName") },
            codeDir?.let { File(it, "bin/$exeName") },
            File(userDir, "bin/$exeName"),
            File(userDir, "desktop/bin/$exeName"),
            resourcesDir?.let { File(it, exeName) },
            resourcesDir?.let { File(it, "bin/$exeName") },
            File(DesktopStore.homeDir, exeName)
        )
        return candidates.firstOrNull { it.exists() && it.isFile }
    }

    private fun pickFreePort(): Int =
        runCatching { ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort } }.getOrDefault(10901)

    fun buildConfig(profile: DesktopProfile, settings: DesktopSettings, sidecarPort: Int = 0): String {
        val localRules = DesktopStore.ensureBundledRuleSets()
        val engine = SidecarProfileCodec.detectEngine(profile.ovpnUri)
        val routingOpts = settings.toRoutingOptions(localRules)
        val baseJson = if (engine == EngineType.OPENVPN) {
            val cfg = OvpnUriCodec.decode(profile.ovpnUri)
            SingBoxConfigBuilder.build(cfg, routingOpts)
        } else {
            val port = if (sidecarPort in 1..65535) sidecarPort else 10901
            SingBoxConfigBuilder.buildForSocksUpstream(port, engine.supportsUdp, routingOpts)
        }
        val root = JsonParser.parseString(baseJson).asJsonObject

        // Patch desktop inbound according to selected DesktopConnectionMode.
        val inbounds = root.getAsJsonArray("inbounds")
        val listenHost = if (settings.allowLanProxy) "0.0.0.0" else "127.0.0.1"
        val localPort = settings.proxyPort.coerceIn(1024, 65535)
        if (settings.connectionMode == DesktopConnectionMode.SYSTEM_PROXY) {
            inbounds.remove(0)
            val mixed = JsonObject().apply {
                addProperty("type", "mixed")
                addProperty("tag", "mixed-in")
                addProperty("listen", listenHost)
                addProperty("listen_port", localPort)
                // Managed directly by WindowsSystemProxy so Disconnect/Exit/crash never leaves ProxyEnable=1 stuck.
                addProperty("set_system_proxy", false)
            }
            inbounds.add(mixed)
        } else {
            // Give our dedicated Windows Wintun adapter a clean recognizable name.
            inbounds.get(0).asJsonObject.addProperty("interface_name", "OpenBox")
            val probe = JsonObject().apply {
                addProperty("type", "http")
                addProperty("tag", "probe-in")
                addProperty("listen", "127.0.0.1")
                addProperty("listen_port", localPort)
            }
            inbounds.add(probe)
        }

        // Enable loopback-only Clash API for exact live speed & traffic totals.
        val experimental = JsonObject().apply {
            add("clash_api", JsonObject().apply {
                addProperty("external_controller", "127.0.0.1:${settings.clashApiPort}")
            })
        }
        root.add("experimental", experimental)

        // Ensure sidecar binaries bypass TUN/proxy outbound AND use direct DNS to prevent routing loops!
        val route = root.getAsJsonObject("route")
        if (engine != EngineType.OPENVPN) {
            val sidecarProcs = com.google.gson.JsonArray().apply {
                EngineType.entries.mapNotNull { it.binaryBaseName }.distinct().forEach { name ->
                    add("$name.exe")
                    add(name)
                }
            }
            val rules = route.getAsJsonArray("rules")
            val bypassRule = JsonObject().apply {
                add("process_name", sidecarProcs.deepCopy())
                addProperty("outbound", "direct")
            }
            // Insert at index 0 (BEFORE sniff & hijack-dns!) so raw DNS tunnel packets and
            // Google-front traffic from sidecar binaries are NEVER hijacked or looped back into ovpn-out.
            val rebuilt = com.google.gson.JsonArray()
            rebuilt.add(bypassRule)
            for (i in 0 until rules.size()) {
                rebuilt.add(rules.get(i))
            }
            route.add("rules", rebuilt)

            val dnsObj = root.getAsJsonObject("dns")
            val dnsRules = dnsObj.getAsJsonArray("rules")
            val dnsBypass = JsonObject().apply {
                add("process_name", sidecarProcs.deepCopy())
                addProperty("server", "dns-direct")
            }
            val rebuiltDns = com.google.gson.JsonArray()
            rebuiltDns.add(dnsBypass)
            for (i in 0 until dnsRules.size()) rebuiltDns.add(dnsRules.get(i))
            dnsObj.add("rules", rebuiltDns)
        }

        // Ensure OpenVPN server hostname resolves via OS DNS cleanly.
        route.addProperty("default_domain_resolver", "dns-local")
        return gson.toJson(root)
    }

    fun start(profile: DesktopProfile, settings: DesktopSettings) {
        stop()
        val myGen = launchGen.incrementAndGet()
        val bin = locateBinary()
        if (bin == null) {
            val msg = "sing-box binary not found. Place sing-box.exe in desktop/bin/ or ~/.openbox/."
            onLog("ERROR: $msg")
            onState(DesktopVpnState.Error(msg))
            return
        }

        currentProfileId = profile.id
        currentProfileName = profile.name
        resolvedIp = ""
        endpointAddr = "${profile.server}:${profile.port}"
        exitIp = ""
        curUpTotal = 0L
        curDownTotal = 0L
        persistedUp = 0L
        persistedDown = 0L
        connected = false
        activeProxyMode = settings.connectionMode == DesktopConnectionMode.SYSTEM_PROXY
        activeProxyPort = settings.proxyPort.coerceIn(1024, 65535)
        running = true

        // Immediately show Connecting state on UI thread; run all process/socket waits asynchronously.
        onState(DesktopVpnState.Connecting(profile.name))

        Thread({
            startAsync(myGen, bin, profile, settings)
        }, "openbox-starter").apply { isDaemon = true; start() }
    }

    private fun startAsync(myGen: Int, bin: File, profile: DesktopProfile, settings: DesktopSettings) {
        fun stillActive(): Boolean = running && launchGen.get() == myGen

        val engine = SidecarProfileCodec.detectEngine(profile.ovpnUri)
        val isSidecar = engine != EngineType.OPENVPN
        var sidecarPort = 0
        if (isSidecar) {
            val sidecarBin = locateSidecarBinary(engine)
            if (sidecarBin == null) {
                val msg = "${engine.label} binary not found in desktop/bin/ or ~/.openbox/."
                onLog("ERROR: $msg")
                if (stillActive()) stop(msg)
                return
            }
            sidecarPort = pickFreePort()
            val workDir = File(DesktopStore.homeDir, "sidecar/${engine.id}")
            if (engine == EngineType.FLOW_DRIVER) {
                val parsedFlow = runCatching { SidecarProfileCodec.parseEnvelope(profile.ovpnUri) }.getOrNull()
                val existingToken = File(workDir, "flow_credentials.json.token")
                if (parsedFlow != null && parsedFlow.tokenJson.isBlank() && !existingToken.exists()) {
                    val msg = "FlowDriver OAuth token missing. Re-sync your subscription to pull token_json."
                    onLog("ERROR: $msg")
                    if (stillActive()) stop(msg)
                    return
                }
            }
            val spec = try {
                SidecarProfileCodec.prepareLaunchSpec(
                    profile.ovpnUri,
                    workDir,
                    sidecarPort,
                    engineSettings = settings.engineSettings
                )
            } catch (t: Throwable) {
                val msg = "${engine.label} config error: ${t.message}"
                onLog("ERROR: $msg")
                if (stillActive()) stop(msg)
                return
            }
            val pool = if (spec.resolverArgIndex >= 0 && spec.resolverPool.size > 1) spec.resolverPool else listOf("")
            var portUp = false
            var sproc: Process? = null
            var activeResLabel = ""
            for ((idx, candidateRes) in pool.withIndex()) {
                if (!stillActive()) return
                val attemptArgs = spec.args.toMutableList()
                if (candidateRes.isNotEmpty() && spec.resolverArgIndex in attemptArgs.indices) {
                    attemptArgs[spec.resolverArgIndex] = candidateRes
                    activeResLabel = candidateRes
                    if (pool.size > 1) {
                        onLog("Starting ${engine.label} (${idx + 1}/${pool.size}) with resolver $candidateRes…")
                    } else {
                        onLog("Starting ${engine.label} sidecar on 127.0.0.1:$sidecarPort…")
                    }
                } else {
                    onLog("Starting ${engine.label} sidecar on 127.0.0.1:$sidecarPort…")
                }

                val spb = ProcessBuilder(listOf(sidecarBin.absolutePath) + attemptArgs)
                    .directory(workDir)
                    .redirectErrorStream(true)
                spec.env.forEach { (k, v) -> spb.environment()[k] = v }
                val started = try {
                    spb.start()
                } catch (t: Throwable) {
                    onLog("ERROR launching ${engine.label}: ${t.message}")
                    if (stillActive()) stop(t.message ?: "Failed to launch ${engine.label}")
                    return
                }
                if (!stillActive()) {
                    runCatching { started.destroyForcibly() }
                    return
                }
                sproc = started
                sidecarProcess = started
                val readyLatch = CountDownLatch(1)
                Thread({
                    started.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (line.isNotBlank()) onLog("[${engine.shortBadge}] $line")
                            if (line.contains(spec.readyMarker, ignoreCase = true)) {
                                readyLatch.countDown()
                            }
                        }
                    }
                    readyLatch.countDown()
                    if (stillActive() && sidecarProcess === started) {
                        val exit = runCatching { started.waitFor() }.getOrDefault(-1)
                        // Only stop session if we are already connected; during startup loop, let auto-rotate try next resolver.
                        if (connected) {
                            stop("${engine.label} exited (code $exit)")
                        }
                    }
                }, "openbox-sidecar-reader").apply { isDaemon = true; start() }

                val waitMs = when {
                    pool.size > 1 -> 12_000L
                    engine == EngineType.MASTER_DNS || engine == EngineType.COTTEN_DNS -> 45_000L
                    else -> 25_000L
                }
                val deadline = System.currentTimeMillis() + waitMs
                portUp = false
                while (stillActive() && started.isAlive && System.currentTimeMillis() < deadline) {
                    portUp = runCatching {
                        java.net.Socket().use { it.connect(InetSocketAddress("127.0.0.1", sidecarPort), 150) }
                        true
                    }.getOrDefault(false)
                    if (portUp) break
                    Thread.sleep(150L)
                }
                if (!stillActive()) return
                if (portUp && started.isAlive) break

                // Rotate to next resolver if available
                runCatching { started.destroyForcibly() }
                if (idx < pool.lastIndex) {
                    onLog("Resolver $activeResLabel failed — auto-rotating to next (${idx + 2}/${pool.size})…")
                }
            }
            if (!portUp || sproc == null || !sproc.isAlive) {
                val triedMsg = if (pool.size > 1) " after trying ${pool.size} resolvers" else ""
                val msg = "${engine.label} did not open local SOCKS5 port $sidecarPort$triedMsg (check resolver/network or Logs)."
                onLog("ERROR: $msg")
                stop(msg)
                return
            }
            val suffix = if (activeResLabel.isNotEmpty()) " via $activeResLabel" else ""
            onLog("${engine.label} ready on 127.0.0.1:$sidecarPort$suffix")
        }

        val json = try {
            buildConfig(profile, settings, sidecarPort)
        } catch (t: Throwable) {
            onLog("ERROR building config: ${t.message}")
            if (stillActive()) stop(t.message ?: "Invalid profile")
            return
        }

        if (!stillActive()) return
        configFile.writeText(json, Charsets.UTF_8)
        onLog("Starting sing-box (${settings.connectionMode.label}) for ${profile.name}…")

        val pb = ProcessBuilder(bin.absolutePath, "run", "-c", configFile.absolutePath)
            .redirectErrorStream(true)
        val proc = try {
            pb.start()
        } catch (t: Throwable) {
            onLog("ERROR launching sing-box: ${t.message}")
            if (stillActive()) stop(t.message ?: "Failed to launch sing-box")
            return
        }
        if (!stillActive()) {
            runCatching { proc.destroyForcibly() }
            return
        }
        process = proc

        if (isSidecar) {
            // Sidecar profiles do not emit OpenVPN's "tunnel established" line; mark connected once sing-box starts.
            Thread({
                Thread.sleep(450L)
                if (stillActive() && !connected && proc.isAlive) {
                    connected = true
                    connectedSinceMs = System.currentTimeMillis()
                    if (activeProxyMode) WindowsSystemProxy.enable(activeProxyPort, onLog)
                    onState(DesktopVpnState.Connected(currentProfileId, currentProfileName, connectedSinceMs))
                    onTraffic(LiveTrafficState(endpointAddr = "${engine.label} • 127.0.0.1:$sidecarPort"))
                    startExitIpProbe(settings.proxyPort)
                }
            }, "openbox-sidecar-ready").apply { isDaemon = true; start() }
        }

        // Stream stdout/stderr
        Thread({
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.isNotBlank()) onLog(line)
                    val lookupMarker = "dns: lookup succeed for "
                    val li = line.indexOf(lookupMarker)
                    if (li >= 0 && resolvedIp.isEmpty()) {
                        val ips = line.substring(li + lookupMarker.length).substringAfter(": ", "").trim()
                        val first = ips.split(' ').firstOrNull { it.contains('.') || it.contains(':') }.orEmpty()
                        if (first.isNotEmpty()) resolvedIp = first
                    }
                    val estMarker = "tunnel established to "
                    val ei = line.indexOf(estMarker)
                    if (ei >= 0 && !connected) {
                        val target = line.substring(ei + estMarker.length).substringBefore(" over ").trim()
                        val port = target.substringAfterLast(':', "")
                        endpointAddr = if (resolvedIp.isNotEmpty() && port.isNotEmpty()) "$resolvedIp:$port" else target
                        connected = true
                        connectedSinceMs = System.currentTimeMillis()
                        if (activeProxyMode) {
                            WindowsSystemProxy.enable(activeProxyPort, onLog)
                        }
                        onState(DesktopVpnState.Connected(currentProfileId, currentProfileName, connectedSinceMs))
                        onTraffic(LiveTrafficState(endpointAddr = endpointAddr))
                        startExitIpProbe(settings.proxyPort)
                    }
                    val termIdx = line.indexOf("client terminated:")
                    if (termIdx >= 0 && running) {
                        val reason = line.substring(termIdx).trim()
                        stop(reason)
                    }
                }
            }
            if (running) {
                val exit = runCatching { proc.waitFor() }.getOrDefault(-1)
                stop(if (exit == 0) null else "sing-box exited (code $exit)")
            }
        }, "openbox-log-reader").apply { isDaemon = true; start() }

        // Poll Clash API /traffic & /connections for real speeds & totals
        Thread({
            var lastPersist = System.currentTimeMillis()
            while (running) {
                if (connected) {
                    val (upSpd, downSpd, upTot, downTot) = pollClashTraffic(settings.clashApiPort)
                    if (upTot >= curUpTotal) curUpTotal = upTot
                    if (downTot >= curDownTotal) curDownTotal = downTot
                    val now = System.currentTimeMillis()
                    if (now - lastPersist >= 4_000L) {
                        flushDelta()
                        lastPersist = now
                    }
                    onTraffic(
                        LiveTrafficState(
                            upSpeedBps = upSpd,
                            downSpeedBps = downSpd,
                            sessionUpBytes = curUpTotal,
                            sessionDownBytes = curDownTotal,
                            exitIp = exitIp,
                            endpointAddr = endpointAddr
                        )
                    )
                }
                Thread.sleep(1_000L)
            }
        }, "openbox-traffic-poller").apply { isDaemon = true; start() }
    }

    private fun startExitIpProbe(proxyPort: Int) {
        Thread({
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyPort))
            for (u in listOf("https://api.ipify.org", "https://icanhazip.com")) {
                if (!running || !connected) return@Thread
                val ip = runCatching {
                    val conn = (URL(u).openConnection(proxy) as HttpURLConnection).apply {
                        connectTimeout = 6_000
                        readTimeout = 6_000
                    }
                    try {
                        if (conn.responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText().trim() } else ""
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault("")
                if (ip.isNotBlank() && ip.length <= 45 && !ip.contains(' ')) {
                    exitIp = ip
                    onLog("Exit IP: $ip")
                    onTraffic(
                        LiveTrafficState(
                            sessionUpBytes = curUpTotal,
                            sessionDownBytes = curDownTotal,
                            exitIp = exitIp,
                            endpointAddr = endpointAddr
                        )
                    )
                    return@Thread
                }
            }
        }, "openbox-exit-ip").apply { isDaemon = true; start() }
    }

    private data class ClashStats(val upSpd: Long, val downSpd: Long, val upTot: Long, val downTot: Long)

    private var prevConnUp = 0L
    private var prevConnDown = 0L
    private var hasTrafficSample = false

    private fun pollClashTraffic(port: Int): ClashStats {
        return runCatching {
            val conn = (URL("http://127.0.0.1:$port/connections").openConnection() as HttpURLConnection).apply {
                connectTimeout = 900
                readTimeout = 900
            }
            try {
                val obj = JsonParser.parseString(conn.inputStream.bufferedReader().use { it.readText() }).asJsonObject
                val upTot = obj.get("uploadTotal")?.asLong ?: 0L
                val downTot = obj.get("downloadTotal")?.asLong ?: 0L
                val upSpd = if (hasTrafficSample) (upTot - prevConnUp).coerceAtLeast(0L) else 0L
                val downSpd = if (hasTrafficSample) (downTot - prevConnDown).coerceAtLeast(0L) else 0L
                prevConnUp = upTot
                prevConnDown = downTot
                hasTrafficSample = true
                ClashStats(upSpd, downSpd, upTot, downTot)
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(ClashStats(0L, 0L, curUpTotal, curDownTotal))
    }

    private fun flushDelta() {
        val du = (curUpTotal - persistedUp).coerceAtLeast(0L)
        val dd = (curDownTotal - persistedDown).coerceAtLeast(0L)
        if (du > 0L || dd > 0L) {
            persistedUp = curUpTotal
            persistedDown = curDownTotal
            onPersistDelta(currentProfileId, du, dd)
        }
    }

    fun stop(error: String? = null) {
        launchGen.incrementAndGet()
        val wasRunning = running
        val hadProxy = activeProxyMode
        val lastPort = activeProxyPort
        running = false
        connected = false
        activeProxyMode = false
        flushDelta()
        prevConnUp = 0L
        prevConnDown = 0L
        hasTrafficSample = false
        val p = process
        process = null
        if (p != null) {
            p.destroy()
            if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly()
        }
        val sp = sidecarProcess
        sidecarProcess = null
        if (sp != null) {
            sp.destroy()
            if (!sp.waitFor(2, TimeUnit.SECONDS)) sp.destroyForcibly()
        }
        // Always restore Windows system proxy cleanly after stopping sing-box (even on error/crash).
        if (hadProxy || wasRunning) {
            WindowsSystemProxy.restore(onLog)
            if (hadProxy) WindowsSystemProxy.cleanupStale(lastPort, onLog)
        }
        if (wasRunning || error != null) {
            onTraffic(LiveTrafficState())
            onState(if (error.isNullOrBlank()) DesktopVpnState.Disconnected else DesktopVpnState.Error(error))
        }
    }
}
