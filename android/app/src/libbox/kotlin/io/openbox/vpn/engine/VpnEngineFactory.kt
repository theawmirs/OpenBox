package io.openbox.vpn.engine

import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import io.nekohasekai.libbox.BoxService
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import java.io.File
import java.net.InetAddress

/**
 * Real sing-box 1.14+ libbox engine adapter.
 * Automatically compiled when android/app/libs/libbox.aar is present.
 *
 * Note: Because sing-box's experimental/libbox PlatformInterface evolves slightly across
 * minor releases, verify any optional interface methods against your built libbox.aar tag.
 */
object VpnEngineFactory {
    fun create(): VpnEngine = LibboxVpnEngine()
}

private class LibboxVpnEngine : VpnEngine {
    override val isRealCore: Boolean = true
    private var serviceInstance: BoxService? = null
    private var tunFd: ParcelFileDescriptor? = null

    override fun start(service: VpnService, singBoxJson: String, callbacks: VpnEngineCallbacks) {
        stop()
        try {
            val baseDir = File(service.filesDir, "sing-box").apply { mkdirs() }
            val workDir = File(baseDir, "work").apply { mkdirs() }
            val tempDir = File(service.cacheDir, "sing-box").apply { mkdirs() }
            Libbox.setup(baseDir.path, workDir.path, tempDir.path, false)

            val platform = AndroidPlatformAdapter(service, callbacks) { fd ->
                tunFd = fd
            }
            val box = Libbox.newService(singBoxJson, platform)
            box.start()
            serviceInstance = box
            callbacks.onLog("libbox started with OpenVPN client endpoint.")
            callbacks.onStarted()
        } catch (t: Throwable) {
            callbacks.onLog("libbox start error: ${t.message}")
            stop()
            callbacks.onStopped(t.message ?: "Failed to start libbox")
        }
    }

    override fun stop() {
        runCatching { serviceInstance?.close() }
        serviceInstance = null
        runCatching { tunFd?.close() }
        tunFd = null
    }
}

private class AndroidPlatformAdapter(
    private val vpnService: VpnService,
    private val callbacks: VpnEngineCallbacks,
    private val onTunOpened: (ParcelFileDescriptor) -> Unit
) : PlatformInterface {

    override fun autoDetectInterfaceControl(fd: Int) {
        vpnService.protect(fd)
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun openTun(options: TunOptions): Int {
        val builder = vpnService.Builder()
            .setSession("OpenBox")
            .setMtu(options.mtu)

        val v4 = options.inet4Address
        while (v4.hasNext()) {
            val addr = v4.next()
            builder.addAddress(addr.address(), addr.prefix())
        }
        val v6 = options.inet6Address
        while (v6.hasNext()) {
            val addr = v6.next()
            builder.addAddress(addr.address(), addr.prefix())
        }

        val dnsServer = options.dnsServerAddress
        if (dnsServer != null && dnsServer.value.isNotEmpty()) {
            builder.addDnsServer(dnsServer.value)
        }

        if (options.autoRoute) {
            builder.addRoute("0.0.0.0", 0)
            builder.addRoute("::", 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val ex4 = options.inet4RouteExcludeAddress
                while (ex4.hasNext()) {
                    val p = ex4.next()
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(p.address()), p.prefix()))
                }
                val ex6 = options.inet6RouteExcludeAddress
                while (ex6.hasNext()) {
                    val p = ex6.next()
                    builder.excludeRoute(IpPrefix(InetAddress.getByName(p.address()), p.prefix()))
                }
            }
        }

        val include = options.includePackage
        if (include.hasNext()) {
            while (include.hasNext()) {
                runCatching { builder.addAllowedApplication(include.next()) }
            }
        } else {
            val exclude = options.excludePackage
            while (exclude.hasNext()) {
                runCatching { builder.addDisallowedApplication(exclude.next()) }
            }
            // Always bypass ourselves to avoid routing loops.
            runCatching { builder.addDisallowedApplication(vpnService.packageName) }
        }

        val pfd = builder.establish() ?: error("VpnService.Builder.establish() returned null")
        onTunOpened(pfd)
        return pfd.fd
    }

    override fun writeLog(message: String) {
        callbacks.onLog(message)
    }

    override fun sendNotification(notification: Notification) {
        callbacks.onLog("${notification.title}: ${notification.body}")
    }

    override fun useProcFS(): Boolean = false

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): Int = -1

    override fun packageNameByUid(uid: Int): String =
        vpnService.packageManager.getNameForUid(uid) ?: ""

    override fun uidByPackageName(packageName: String): Int =
        runCatching { vpnService.packageManager.getPackageUid(packageName, 0) }.getOrDefault(-1)

    override fun clearDNSCache() = Unit

    override fun readWIFIState(): io.nekohasekai.libbox.WIFIState? = null

    override fun systemCertificates(): StringIterator? = null
}
