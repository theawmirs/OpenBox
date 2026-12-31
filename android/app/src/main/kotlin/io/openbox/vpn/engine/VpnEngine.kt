package io.openbox.vpn.engine

import android.net.VpnService

interface VpnEngineCallbacks {
    fun onLog(line: String)
    fun onStarted()
    fun onTraffic(upSpeedBps: Long, downSpeedBps: Long, upTotalBytes: Long, downTotalBytes: Long) = Unit
    fun onStopped(error: String? = null)
}

/**
 * Abstracts the underlying sing-box libbox runtime.
 * Gradle automatically binds src/libbox when libs/libbox.aar exists,
 * or src/stub when building without libbox.aar.
 */
interface VpnEngine {
    val isRealCore: Boolean
    fun start(service: VpnService, singBoxJson: String, callbacks: VpnEngineCallbacks)
    fun stop()
}
