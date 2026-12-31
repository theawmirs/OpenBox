package io.openbox.vpn.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Lightweight TCP connect latency probe (works for TCP OpenVPN remotes and
 * gives quick reachability feedback similar to v2rayNG TCPing).
 */
object PingTester {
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
}
