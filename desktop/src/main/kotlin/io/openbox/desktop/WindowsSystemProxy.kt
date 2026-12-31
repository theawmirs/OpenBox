package io.openbox.desktop

import java.util.concurrent.TimeUnit

/**
 * Manages Windows per-user WinINet system proxy safely.
 *
 * Why OpenBox manages this directly instead of relying on sing-box's `set_system_proxy`:
 * On Windows, terminating sing-box.exe via Process.destroy() sends TerminateProcess (no cleanup hook),
 * leaving HKCU Internet Settings ProxyEnable=1 stuck and breaking system internet after disconnect.
 * This helper snapshots prior state, enables only after tunnel establishment, restores on stop/exit,
 * and cleans up stale loopback entries left behind after crashes.
 */
object WindowsSystemProxy {
    private const val REG_KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Internet Settings"""
    private const val DEFAULT_OVERRIDE =
        "localhost;127.*;10.*;172.16.*;172.17.*;172.18.*;172.19.*;172.20.*;172.21.*;172.22.*;172.23.*;172.24.*;172.25.*;172.26.*;172.27.*;172.28.*;172.29.*;172.30.*;172.31.*;192.168.*;<local>"

    private val isWindows: Boolean = System.getProperty("os.name")?.lowercase()?.contains("win") == true
    private val lock = Any()

    private data class Snapshot(
        val proxyEnable: Int,
        val proxyServer: String?,
        val proxyOverride: String?
    )

    @Volatile private var previous: Snapshot? = null
    @Volatile private var activePort: Int = 0

    fun enable(port: Int, onLog: (String) -> Unit = {}) = synchronized(lock) {
        if (!isWindows) return
        val cleanPort = port.coerceIn(1024, 65535)
        if (previous == null) {
            val cur = readSnapshot()
            // Avoid snapshotting our own stale entry as the "previous" state.
            previous = if (isOpenBoxProxy(cur.proxyServer, cleanPort)) {
                Snapshot(0, null, null)
            } else {
                cur
            }
        }
        activePort = cleanPort
        val server = "http://127.0.0.1:$cleanPort"
        val ok = runReg("add", REG_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", "1", "/f") &&
            runReg("add", REG_KEY, "/v", "ProxyServer", "/t", "REG_SZ", "/d", server, "/f") &&
            runReg("add", REG_KEY, "/v", "ProxyOverride", "/t", "REG_SZ", "/d", DEFAULT_OVERRIDE, "/f")
        notifyWinInetChanged()
        if (ok) {
            onLog("System proxy enabled: $server")
        } else {
            onLog("WARNING: Failed to enable Windows system proxy.")
        }
    }

    fun restore(onLog: (String) -> Unit = {}) = synchronized(lock) {
        if (!isWindows) return
        val prev = previous
        val port = activePort
        previous = null
        activePort = 0

        if (prev != null) {
            applySnapshot(prev)
            notifyWinInetChanged()
            onLog(if (prev.proxyEnable == 0) "System proxy disabled." else "System proxy restored.")
        } else if (port > 0) {
            cleanupStaleInternal(port, onLog)
        }
    }

    /** Clears any leftover OpenBox loopback proxy from a prior crash/forced kill. */
    fun cleanupStale(expectedPort: Int, onLog: (String) -> Unit = {}) = synchronized(lock) {
        if (!isWindows) return
        cleanupStaleInternal(expectedPort.coerceIn(1024, 65535), onLog)
    }

    private fun cleanupStaleInternal(port: Int, onLog: (String) -> Unit) {
        val cur = readSnapshot()
        if (cur.proxyEnable == 1 && isOpenBoxProxy(cur.proxyServer, port)) {
            applySnapshot(Snapshot(0, null, null))
            notifyWinInetChanged()
            onLog("Cleared stale Windows system proxy (${cur.proxyServer}).")
        }
    }

    private fun isOpenBoxProxy(server: String?, port: Int): Boolean {
        val s = server?.trim()?.lowercase().orEmpty()
        if (s.isEmpty()) return false
        return s == "http://127.0.0.1:$port" ||
            s == "127.0.0.1:$port" ||
            s == "socks=127.0.0.1:$port" ||
            s == "http://localhost:$port" ||
            s == "localhost:$port"
    }

    private fun applySnapshot(snap: Snapshot) {
        runReg("add", REG_KEY, "/v", "ProxyEnable", "/t", "REG_DWORD", "/d", snap.proxyEnable.toString(), "/f")
        if (snap.proxyServer != null) {
            runReg("add", REG_KEY, "/v", "ProxyServer", "/t", "REG_SZ", "/d", snap.proxyServer, "/f")
        } else {
            runReg("delete", REG_KEY, "/v", "ProxyServer", "/f")
        }
        if (snap.proxyOverride != null) {
            runReg("add", REG_KEY, "/v", "ProxyOverride", "/t", "REG_SZ", "/d", snap.proxyOverride, "/f")
        } else {
            runReg("delete", REG_KEY, "/v", "ProxyOverride", "/f")
        }
    }

    private fun readSnapshot(): Snapshot {
        val enable = queryRegValue("ProxyEnable")?.let { raw ->
            if (raw.startsWith("0x", ignoreCase = true)) raw.substring(2).toIntOrNull(16) else raw.toIntOrNull()
        } ?: 0
        val server = queryRegValue("ProxyServer")
        val override = queryRegValue("ProxyOverride")
        return Snapshot(enable, server, override)
    }

    private fun queryRegValue(valueName: String): String? = runCatching {
        val p = ProcessBuilder("reg", "query", REG_KEY, "/v", valueName)
            .redirectErrorStream(true)
            .start()
        val out = p.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (!p.waitFor(3, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            return null
        }
        if (p.exitValue() != 0) return null
        val line = out.lines().firstOrNull { it.trimStart().startsWith(valueName, ignoreCase = true) } ?: return null
        val parts = line.trim().split(Regex("""\s{2,}"""), limit = 3)
        parts.getOrNull(2)?.trim()
    }.getOrNull()

    private fun runReg(vararg args: String): Boolean = runCatching {
        val p = ProcessBuilder(listOf("reg") + args)
            .redirectErrorStream(true)
            .start()
        p.inputStream.readAllBytes()
        if (!p.waitFor(3, TimeUnit.SECONDS)) {
            p.destroyForcibly()
            return false
        }
        p.exitValue() == 0
    }.getOrDefault(false)

    private fun notifyWinInetChanged() {
        runCatching {
            val script = """
                Add-Type -MemberDefinition '[DllImport("wininet.dll", SetLastError=true)] public static extern bool InternetSetOption(IntPtr hInternet, int dwOption, IntPtr lpBuffer, int dwBufferLength);' -Name WinInet -Namespace OpenBox;
                [OpenBox.WinInet]::InternetSetOption([IntPtr]::Zero, 39, [IntPtr]::Zero, 0) | Out-Null;
                [OpenBox.WinInet]::InternetSetOption([IntPtr]::Zero, 37, [IntPtr]::Zero, 0) | Out-Null
            """.trimIndent()
            val p = ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-Command", script)
                .redirectErrorStream(true)
                .start()
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly()
            }
        }
    }
}
