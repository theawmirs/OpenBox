package io.openbox.desktop

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.SingBoxConfigBuilder
import java.io.File
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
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
    @Volatile private var running = false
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

    fun locateBinary(): File? {
        val isWin = System.getProperty("os.name").lowercase().contains("win")
        val exeName = if (isWin) "sing-box.exe" else "sing-box"
        val userDir = File(System.getProperty("user.dir") ?: ".")
        val codeDir = runCatching {
            File(SingBoxProcessManager::class.java.protectionDomain.codeSource.location.toURI()).parentFile
        }.getOrNull()
        val resourcesDir = System.getProperty("compose.application.resources.dir")?.let { File(it) }
        val candidates = listOfNotNull(
            File(userDir, "bin/$exeName"),
            File(userDir, "desktop/bin/$exeName"),
            codeDir?.let { File(it, "bin/$exeName") },
            codeDir?.parentFile?.let { File(it, "bin/$exeName") },
            resourcesDir?.let { File(it, exeName) },
            resourcesDir?.let { File(it, "bin/$exeName") },
            File(DesktopStore.homeDir, exeName)
        )
        return candidates.firstOrNull { it.exists() && it.isFile }
    }

    fun buildConfig(profile: DesktopProfile, settings: DesktopSettings): String {
        val localRules = DesktopStore.ensureBundledRuleSets()
        val cfg = OvpnUriCodec.decode(profile.ovpnUri)
        val baseJson = SingBoxConfigBuilder.build(cfg, settings.toRoutingOptions(localRules))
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

        // Ensure OpenVPN server hostname resolves via OS DNS cleanly.
        val route = root.getAsJsonObject("route")
        route.addProperty("default_domain_resolver", "dns-local")
        return gson.toJson(root)
    }

    fun start(profile: DesktopProfile, settings: DesktopSettings) {
        stop()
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

        val json = try {
            buildConfig(profile, settings)
        } catch (t: Throwable) {
            onLog("ERROR building config: ${t.message}")
            onState(DesktopVpnState.Error(t.message ?: "Invalid profile"))
            return
        }

        configFile.writeText(json, Charsets.UTF_8)
        onState(DesktopVpnState.Connecting(profile.name))
        onLog("Starting sing-box (${settings.connectionMode.label}) for ${profile.name}…")

        val pb = ProcessBuilder(bin.absolutePath, "run", "-c", configFile.absolutePath)
            .redirectErrorStream(true)
        val proc = try {
            pb.start()
        } catch (t: Throwable) {
            onLog("ERROR launching sing-box: ${t.message}")
            onState(DesktopVpnState.Error(t.message ?: "Failed to launch sing-box"))
            return
        }
        process = proc
        running = true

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
