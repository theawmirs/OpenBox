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
    private var logTailRunning: Boolean = false
    private var currentState: String = STATE_DISCONNECTED
    private var currentProfileId: String = ""
    private var currentProfileName: String = ""
    private var connectedSinceMs: Long = 0L
    private var lastError: String = ""

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
                val profileName = intent.getStringExtra(EXTRA_PROFILE_NAME).orEmpty()
                startTunnel(profileId, profileName)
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

    private fun startTunnel(profileId: String, profileName: String) {
        ensureChannel()
        currentProfileId = profileId
        currentProfileName = profileName
        currentState = STATE_CONNECTING
        lastError = ""
        promoteForeground(getString(R.string.vpn_connecting))
        broadcastState()

        val configFile = File(filesDir, CONFIG_FILE_NAME)
        if (!configFile.exists()) {
            stopTunnel("Missing active config file")
            return
        }
        val json = configFile.readText()
        startLogTail()

        Thread {
            engine.start(
                this,
                json,
                object : VpnEngineCallbacks {
                    override fun onLog(line: String) {
                        broadcastLog(line)
                    }

                    override fun onStarted() {
                        // Keep state at Connecting until sing-box logs "tunnel established"
                        // so UI never falsely shows Connected during TCP/TLS handshake.
                        currentState = STATE_CONNECTING
                        promoteForeground(getString(R.string.vpn_connecting))
                        broadcastState()
                        // Safety fallback if a static-key or future version uses a different log string.
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (currentState == STATE_CONNECTING && logTailRunning) {
                                markConnected()
                            }
                        }, 15_000L)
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
        promoteForeground("${getString(R.string.vpn_connected)} — $currentProfileName")
        broadcastState()
    }

    private fun stopTunnel(error: String?) {
        if (!error.isNullOrBlank()) {
            broadcastLog("ERROR: $error")
        }
        logTailRunning = false
        engine.stop()
        currentState = if (error.isNullOrBlank()) STATE_DISCONNECTED else STATE_ERROR
        lastError = error.orEmpty()
        connectedSinceMs = 0L
        broadcastState()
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

    private fun promoteForeground(text: String) {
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
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_tile)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.vpn_disconnect), stopIntent)
            .build()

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
                                    if (utf8.contains("tunnel established") && currentState == STATE_CONNECTING) {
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

    private fun broadcastLog(line: String) {
        val intent = Intent(ACTION_LOG).apply {
            setPackage(packageName)
            putExtra(EXTRA_LOG_LINE, line)
        }
        sendBroadcast(intent)
    }

    companion object {
        const val CONFIG_FILE_NAME = "active_config.json"
        const val LOG_FILE_NAME = "sing-box/openbox.log"
        const val CHANNEL_ID = "openbox_vpn_channel"
        const val NOTIF_ID = 1001

        const val ACTION_START = "io.openbox.vpn.action.START"
        const val ACTION_STOP = "io.openbox.vpn.action.STOP"
        const val ACTION_QUERY_STATUS = "io.openbox.vpn.action.QUERY_STATUS"
        const val ACTION_STATE_CHANGED = "io.openbox.vpn.broadcast.STATE_CHANGED"
        const val ACTION_LOG = "io.openbox.vpn.broadcast.LOG"

        const val EXTRA_PROFILE_ID = "profile_id"
        const val EXTRA_PROFILE_NAME = "profile_name"
        const val EXTRA_STATE = "state"
        const val EXTRA_SINCE_MS = "since_ms"
        const val EXTRA_ERROR = "error"
        const val EXTRA_LOG_LINE = "log_line"

        const val STATE_DISCONNECTED = "disconnected"
        const val STATE_CONNECTING = "connecting"
        const val STATE_CONNECTED = "connected"
        const val STATE_ERROR = "error"
    }
}
