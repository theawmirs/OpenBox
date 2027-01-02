package io.openbox.vpn.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import io.openbox.vpn.MainActivity
import io.openbox.vpn.R
import io.openbox.vpn.core.ByteFormat
import io.openbox.vpn.data.TrafficStatsStore
import io.openbox.vpn.engine.VpnEngine
import io.openbox.vpn.engine.VpnEngineCallbacks
import io.openbox.vpn.engine.VpnEngineFactory
import java.io.File

/**
 * Runs in dedicated `:vpn` process to stay lightweight and survive UI kills.
 * Receives the active sing-box 1.14 JSON via private internal file (`active_config.json`)
 * to avoid Android's Binder Intent size cap and keep secrets out of Intent logs.
 */
class OpenBoxVpnService : VpnService() {

    private val engine: VpnEngine = VpnEngineFactory.create()
    @Volatile
    private var sidecarProcess: Process? = null
    @Volatile
    private var activeSidecarEngine: String = ""
    @Volatile
    private var logTailRunning: Boolean = false
    private var currentState: String = STATE_DISCONNECTED
    private var currentProfileId: String = ""
    private var currentProfileName: String = ""
    private var connectedSinceMs: Long = 0L
    private var lastError: String = ""
    @Volatile
    private var curUpSpeed: Long = 0L
    @Volatile
    private var curDownSpeed: Long = 0L
    @Volatile
    private var curUpTotal: Long = 0L
    @Volatile
    private var curDownTotal: Long = 0L
    private var persistedUpTotal: Long = 0L
    private var persistedDownTotal: Long = 0L
    private var lastPersistMs: Long = 0L
    private var lastNotifMs: Long = 0L
    @Volatile
    private var resolvedServerIp: String = ""
    @Volatile
    private var connectedEndpoint: String = ""
    @Volatile
    private var exitIp: String = ""
    private var probePort: Int = 0
    private var proxyOnlyMode: Boolean = false
    private var proxyPort: Int = 10808

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
                val profileName = intent.getStringExtra(EXTRA_PROFILE_NAME).orEmpty()
                probePort = intent.getIntExtra(EXTRA_PROBE_PORT, 0)
                proxyOnlyMode = intent.getBooleanExtra(EXTRA_PROXY_MODE, false)
                proxyPort = intent.getIntExtra(EXTRA_PROXY_PORT, 10808)
                activeSidecarEngine = intent.getStringExtra(EXTRA_SIDECAR_ENGINE).orEmpty()
                val sidecarPort = intent.getIntExtra(EXTRA_SIDECAR_PORT, 0)
                startTunnel(profileId, profileName, sidecarPort)
            }
            ACTION_STOP -> stopTunnel(null)
            ACTION_QUERY_STATUS -> broadcastState()
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopTunnel("VPN permission revoked")
        super.onRevoke()
    }

    override fun onDestroy() {
        engine.stop()
        super.onDestroy()
    }

    private fun sidecarBinaryFile(engineId: String): File? {
        val base = io.openbox.vpn.core.EngineType.fromId(engineId).binaryBaseName ?: return null
        val f = File(applicationInfo.nativeLibraryDir, "lib$base.so")
        return f.takeIf { it.exists() && it.canExecute() }
    }

    private fun startSidecarAndWait(engineId: String, sidecarPort: Int): Boolean {
        val specFile = File(filesDir, SIDECAR_SPEC_FILE_NAME)
        if (!specFile.exists()) {
            broadcastLog("ERROR: Missing sidecar spec file")
            return false
        }
        val bin = sidecarBinaryFile(engineId)
        if (bin == null) {
            broadcastLog("ERROR: Native binary for '$engineId' is not bundled in this APK.")
            return false
        }
        val specJson = com.google.gson.JsonParser.parseString(specFile.readText(Charsets.UTF_8)).asJsonObject
        val baseArgs = specJson.getAsJsonArray("args").map { it.asString }
        val readyMarker = specJson.get("readyMarker")?.asString.orEmpty()
        val envObj = specJson.getAsJsonObject("env")
        val resolverArgIdx = specJson.get("resolverArgIndex")?.asInt ?: -1
        val resolverPool = specJson.getAsJsonArray("resolverPool")?.map { it.asString }.orEmpty()
        val pool = if (resolverArgIdx >= 0 && resolverPool.size > 1) resolverPool else listOf("")
        val workDir = File(filesDir, "sidecar/$engineId").apply { mkdirs() }

        var portOpen = false
        var activeProc: Process? = null
        var chosenLabel = ""
        for ((idx, candidateRes) in pool.withIndex()) {
            if (currentState == STATE_DISCONNECTED) return false
            val args = baseArgs.toMutableList()
            if (candidateRes.isNotEmpty() && resolverArgIdx in args.indices) {
                args[resolverArgIdx] = candidateRes
                chosenLabel = candidateRes
                broadcastLog(if (pool.size > 1) "Starting $engineId (${idx + 1}/${pool.size}) via $candidateRes..." else "Starting $engineId sidecar on 127.0.0.1:$sidecarPort...")
            } else {
                broadcastLog("Starting $engineId sidecar on 127.0.0.1:$sidecarPort...")
            }

            val pb = ProcessBuilder(listOf(bin.absolutePath) + args)
                .directory(workDir)
                .redirectErrorStream(true)
            envObj?.entrySet()?.forEach { (k, v) -> pb.environment()[k] = v.asString }

            val proc = try {
                pb.start()
            } catch (t: Throwable) {
                broadcastLog("ERROR launching $engineId: ${t.message}")
                return false
            }
            activeProc = proc
            sidecarProcess = proc
            val latch = java.util.concurrent.CountDownLatch(1)
            Thread {
                runCatching {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            if (line.isNotBlank()) broadcastLog("[${engineId.uppercase()}] $line")
                            if (readyMarker.isNotEmpty() && line.contains(readyMarker, ignoreCase = true)) {
                                latch.countDown()
                            }
                        }
                    }
                }
                latch.countDown()
                if (currentState == STATE_CONNECTED && sidecarProcess === proc) {
                    val code = runCatching { proc.waitFor() }.getOrDefault(-1)
                    Handler(Looper.getMainLooper()).post {
                        if (currentState == STATE_CONNECTED && sidecarProcess === proc) {
                            stopTunnel("$engineId exited (code $code)")
                        }
                    }
                }
            }.start()

            val waitMs = when {
                pool.size > 1 -> 12_000L
                engineId == "masterdns" || engineId == "cottendns" -> 45_000L
                else -> 25_000L
            }
            val deadline = System.currentTimeMillis() + waitMs
            portOpen = false
            while (currentState != STATE_DISCONNECTED && proc.isAlive && System.currentTimeMillis() < deadline) {
                portOpen = runCatching {
                    java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", sidecarPort), 150) }
                    true
                }.getOrDefault(false)
                if (portOpen) break
                Thread.sleep(150L)
            }
            if (portOpen && proc.isAlive) break
            runCatching { proc.destroyForcibly() }
            if (idx < pool.lastIndex) {
                broadcastLog("Resolver $chosenLabel failed — auto-rotating (${idx + 2}/${pool.size})...")
            }
        }
        if (!portOpen || activeProc == null || !activeProc.isAlive) {
            val tried = if (pool.size > 1) " after trying ${pool.size} resolvers" else ""
            broadcastLog("ERROR: $engineId did not open local SOCKS5 port $sidecarPort$tried.")
            return false
        }
        if (chosenLabel.isNotEmpty()) broadcastLog("$engineId ready via $chosenLabel")
        return true
    }

    private fun startTunnel(profileId: String, profileName: String, sidecarPort: Int = 0) {
        ensureChannel()
        currentProfileId = profileId
        currentProfileName = profileName
        currentState = STATE_CONNECTING
        lastError = ""
        curUpSpeed = 0L
        curDownSpeed = 0L
        curUpTotal = 0L
        curDownTotal = 0L
        persistedUpTotal = 0L
        persistedDownTotal = 0L
        lastPersistMs = 0L
        lastNotifMs = 0L
        resolvedServerIp = ""
        connectedEndpoint = ""
        exitIp = ""
        promoteForeground(getString(R.string.app_name), getString(R.string.vpn_connecting), showChronometer = false)
        broadcastState()
        broadcastTraffic()

        val configFile = File(filesDir, CONFIG_FILE_NAME)
        if (!configFile.exists()) {
            stopTunnel("Missing active config file")
            return
        }
        val json = configFile.readText()
        startLogTail()
        val isSidecar = activeSidecarEngine.isNotEmpty()
        val sidecarId = activeSidecarEngine

        Thread {
            if (isSidecar) {
                if (!startSidecarAndWait(sidecarId, sidecarPort)) {
                    Handler(Looper.getMainLooper()).post {
                        stopTunnel("Failed to start $sidecarId core")
                    }
                    return@Thread
                }
                connectedEndpoint = "${sidecarId.uppercase()} • 127.0.0.1:$sidecarPort"
            }
            engine.start(
                this,
                json,
                object : VpnEngineCallbacks {
                    override fun onLog(line: String) {
                        broadcastLog(line)
                    }

                    override fun onStarted() {
                        if (isSidecar) {
                            Handler(Looper.getMainLooper()).postDelayed({
                                if (currentState == STATE_CONNECTING && logTailRunning) {
                                    markConnected()
                                }
                            }, 400L)
                            return
                        }
                        // Keep state at Connecting until sing-box logs "tunnel established"
                        // so UI never falsely shows Connected during TCP/TLS handshake.
                        currentState = STATE_CONNECTING
                        promoteForeground(getString(R.string.app_name), getString(R.string.vpn_connecting), showChronometer = false)
                        broadcastState()
                        // Safety fallback if a static-key or future version uses a different log string.
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (currentState == STATE_CONNECTING && logTailRunning) {
                                markConnected()
                            }
                        }, 15_000L)
                    }

                    override fun onTraffic(
                        upSpeedBps: Long,
                        downSpeedBps: Long,
                        upTotalBytes: Long,
                        downTotalBytes: Long
                    ) {
                        curUpSpeed = upSpeedBps.coerceAtLeast(0L)
                        curDownSpeed = downSpeedBps.coerceAtLeast(0L)
                        curUpTotal = upTotalBytes.coerceAtLeast(0L)
                        curDownTotal = downTotalBytes.coerceAtLeast(0L)

                        val now = System.currentTimeMillis()
                        if (now - lastPersistMs >= 4_000L) {
                            flushTrafficDelta()
                            lastPersistMs = now
                        }
                        if (currentState == STATE_CONNECTED && now - lastNotifMs >= 1_000L) {
                            lastNotifMs = now
                            updateConnectedNotification()
                        }
                        broadcastTraffic()
                    }

                    override fun onStopped(error: String?) {
                        stopTunnel(error)
                    }
                }
            )
        }.start()
    }

    private fun markConnected() {
        currentState = STATE_CONNECTED
        connectedSinceMs = System.currentTimeMillis()
        lastNotifMs = connectedSinceMs
        updateConnectedNotification()
        broadcastState()
        broadcastTraffic()
        fetchExitIpThroughTunnel()
    }

    private fun fetchExitIpThroughTunnel() {
        val port = probePort
        if (port !in 1..65535) return
        Thread {
            val proxy = java.net.Proxy(
                java.net.Proxy.Type.HTTP,
                java.net.InetSocketAddress("127.0.0.1", port)
            )
            val urls = listOf("https://api.ipify.org", "https://icanhazip.com", "https://ifconfig.me/ip")
            for (u in urls) {
                if (currentState != STATE_CONNECTED) return@Thread
                val ip = runCatching {
                    val conn = (java.net.URL(u).openConnection(proxy) as java.net.HttpURLConnection).apply {
                        connectTimeout = 6_000
                        readTimeout = 6_000
                        setRequestProperty("User-Agent", "OpenBox/0.3")
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.bufferedReader().use { it.readText().trim() }
                        } else {
                            ""
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault("")
                if (ip.isNotBlank() && ip.length <= 45 && !ip.contains('<') && !ip.contains(' ')) {
                    exitIp = ip
                    broadcastLog("Exit IP: $ip")
                    broadcastTraffic()
                    return@Thread
                }
            }
        }.start()
    }

    private fun updateConnectedNotification() {
        val title = if (proxyOnlyMode) {
            "Proxy :$proxyPort • $currentProfileName"
        } else {
            "Connected to $currentProfileName"
        }
        val body = "↑ ${ByteFormat.speed(curUpSpeed)}  •  ↓ ${ByteFormat.speed(curDownSpeed)}"
        promoteForeground(title, body, showChronometer = true)
    }

    private fun flushTrafficDelta() {
        val deltaUp = (curUpTotal - persistedUpTotal).coerceAtLeast(0L)
        val deltaDown = (curDownTotal - persistedDownTotal).coerceAtLeast(0L)
        if (deltaUp > 0L || deltaDown > 0L) {
            persistedUpTotal = curUpTotal
            persistedDownTotal = curDownTotal
            val key = currentProfileId.ifBlank { currentProfileName }
            TrafficStatsStore.addDelta(this, key, deltaUp, deltaDown)
        }
    }

    private fun stopTunnel(error: String?) {
        if (!error.isNullOrBlank()) {
            broadcastLog("ERROR: $error")
        }
        flushTrafficDelta()
        curUpSpeed = 0L
        curDownSpeed = 0L
        exitIp = ""
        connectedEndpoint = ""
        resolvedServerIp = ""
        logTailRunning = false
        engine.stop()
        val sp = sidecarProcess
        sidecarProcess = null
        activeSidecarEngine = ""
        if (sp != null) {
            runCatching { sp.destroy() }
            runCatching {
                if (!sp.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)) sp.destroyForcibly()
            }
        }
        currentState = if (error.isNullOrBlank()) STATE_DISCONNECTED else STATE_ERROR
        lastError = error.orEmpty()
        connectedSinceMs = 0L
        broadcastState()
        broadcastTraffic()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.vpn_channel_name),
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(channel)
    }

    private fun promoteForeground(title: String, body: String, showChronometer: Boolean) {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OpenBoxVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_tile)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, getString(R.string.vpn_disconnect), stopIntent)

        if (showChronometer && connectedSinceMs > 0L) {
            builder.setUsesChronometer(true)
                .setShowWhen(true)
                .setWhen(connectedSinceMs)
        } else {
            builder.setShowWhen(false)
        }

        val notification = builder.build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun broadcastState() {
        val intent = Intent(ACTION_STATE_CHANGED).apply {
            setPackage(packageName)
            putExtra(EXTRA_STATE, currentState)
            putExtra(EXTRA_PROFILE_ID, currentProfileId)
            putExtra(EXTRA_PROFILE_NAME, currentProfileName)
            putExtra(EXTRA_SINCE_MS, connectedSinceMs)
            putExtra(EXTRA_ERROR, lastError)
        }
        sendBroadcast(intent)
    }

    private fun startLogTail() {
        logTailRunning = false
        val logFile = File(filesDir, LOG_FILE_NAME)
        logFile.parentFile?.mkdirs()
        runCatching { logFile.writeText("") }
        logTailRunning = true
        Thread {
            var offset = 0L
            while (logTailRunning) {
                runCatching {
                    if (logFile.exists() && logFile.length() > offset) {
                        java.io.RandomAccessFile(logFile, "r").use { raf ->
                            raf.seek(offset)
                            var line = raf.readLine()
                            while (line != null) {
                                val utf8 = String(line.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
                                if (utf8.isNotBlank()) {
                                    broadcastLog(utf8)
                                    val lookupMarker = "dns: lookup succeed for "
                                    val lookupIdx = utf8.indexOf(lookupMarker)
                                    if (lookupIdx >= 0 && resolvedServerIp.isEmpty()) {
                                        val after = utf8.substring(lookupIdx + lookupMarker.length)
                                        val ipsPart = after.substringAfter(": ", "").trim()
                                        val firstIp = ipsPart.split(' ').firstOrNull { it.contains('.') || it.contains(':') }.orEmpty()
                                        if (firstIp.isNotEmpty()) resolvedServerIp = firstIp
                                    }
                                    val estMarker = "tunnel established to "
                                    val estIdx = utf8.indexOf(estMarker)
                                    if (estIdx >= 0 && currentState == STATE_CONNECTING) {
                                        val target = utf8.substring(estIdx + estMarker.length)
                                            .substringBefore(" over ")
                                            .trim()
                                        val port = target.substringAfterLast(':', "")
                                        connectedEndpoint = if (resolvedServerIp.isNotEmpty() && port.isNotEmpty()) {
                                            "$resolvedServerIp:$port"
                                        } else {
                                            target
                                        }
                                        Handler(Looper.getMainLooper()).post {
                                            if (currentState == STATE_CONNECTING && logTailRunning) {
                                                markConnected()
                                            }
                                        }
                                    }
                                    val termIdx = utf8.indexOf("client terminated:")
                                    if (termIdx >= 0 && currentState != STATE_DISCONNECTED) {
                                        val reason = utf8.substring(termIdx).trim()
                                        logTailRunning = false
                                        Handler(Looper.getMainLooper()).post {
                                            if (currentState != STATE_DISCONNECTED && currentState != STATE_ERROR) {
                                                stopTunnel(reason)
                                            }
                                        }
                                        return@Thread
                                    }
                                }
                                line = raf.readLine()
                            }
                            offset = raf.filePointer
                        }
                    }
                }
                Thread.sleep(400L)
            }
        }.start()
    }

    private fun broadcastTraffic() {
        val intent = Intent(ACTION_TRAFFIC).apply {
            setPackage(packageName)
            putExtra(EXTRA_UP_SPEED, curUpSpeed)
            putExtra(EXTRA_DOWN_SPEED, curDownSpeed)
            putExtra(EXTRA_UP_TOTAL, curUpTotal)
            putExtra(EXTRA_DOWN_TOTAL, curDownTotal)
            putExtra(EXTRA_EXIT_IP, exitIp)
            putExtra(EXTRA_ENDPOINT_ADDR, connectedEndpoint)
        }
        sendBroadcast(intent)
    }

    private fun broadcastLog(line: String) {
        val intent = Intent(ACTION_LOG).apply {
            setPackage(packageName)
            putExtra(EXTRA_LOG_LINE, line)
        }
        sendBroadcast(intent)
    }

    companion object {
        const val CONFIG_FILE_NAME = "active_config.json"
        const val SIDECAR_SPEC_FILE_NAME = "active_sidecar.json"
        const val LOG_FILE_NAME = "sing-box/openbox.log"
        const val CHANNEL_ID = "openbox_vpn_channel"
        const val NOTIF_ID = 1001

        const val ACTION_START = "io.openbox.vpn.action.START"
        const val ACTION_STOP = "io.openbox.vpn.action.STOP"
        const val ACTION_QUERY_STATUS = "io.openbox.vpn.action.QUERY_STATUS"
        const val ACTION_STATE_CHANGED = "io.openbox.vpn.broadcast.STATE_CHANGED"
        const val ACTION_TRAFFIC = "io.openbox.vpn.broadcast.TRAFFIC"
        const val ACTION_LOG = "io.openbox.vpn.broadcast.LOG"

        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_PROFILE_NAME = "profile_name"
        const val EXTRA_STATE = "state"
        const val EXTRA_SINCE_MS = "since_ms"
        const val EXTRA_ERROR = "error"
        const val EXTRA_UP_SPEED = "up_speed"
        const val EXTRA_DOWN_SPEED = "down_speed"
        const val EXTRA_UP_TOTAL = "up_total"
        const val EXTRA_DOWN_TOTAL = "down_total"
        const val EXTRA_EXIT_IP = "exit_ip"
        const val EXTRA_ENDPOINT_ADDR = "endpoint_addr"
        const val EXTRA_PROBE_PORT = "probe_port"
        const val EXTRA_PROXY_MODE = "proxy_mode"
        const val EXTRA_PROXY_PORT = "proxy_port"
        const val EXTRA_SIDECAR_ENGINE = "sidecar_engine"
        const val EXTRA_SIDECAR_PORT = "sidecar_port"
        const val EXTRA_LOG_LINE = "log_line"

        const val STATE_DISCONNECTED = "disconnected"
        const val STATE_CONNECTING = "connecting"
        const val STATE_CONNECTED = "connected"
        const val STATE_ERROR = "error"
    }
}
