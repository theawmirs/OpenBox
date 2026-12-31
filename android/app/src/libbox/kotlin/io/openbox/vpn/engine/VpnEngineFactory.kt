package io.openbox.vpn.engine

import android.net.ConnectivityManager
import android.net.IpPrefix
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface as JavaNetworkInterface
import java.util.Collections

/**
 * Real sing-box v1.14.12 libbox engine adapter.
 * Automatically compiled when android/app/libs/libbox.aar is present.
 */
object VpnEngineFactory {
    fun create(): VpnEngine = LibboxVpnEngine()
}

private class LibboxVpnEngine : VpnEngine {
    override val isRealCore: Boolean = true

    @Volatile
    private var commandServer: CommandServer? = null

    @Volatile
    private var tunFd: ParcelFileDescriptor? = null

    private var platformAdapter: AndroidPlatformAdapter? = null

    override fun start(service: VpnService, singBoxJson: String, callbacks: VpnEngineCallbacks) {
        stop()
        try {
            val baseDir = File(service.filesDir, "sing-box").apply { mkdirs() }
            val workDir = File(baseDir, "work").apply { mkdirs() }
            val tempDir = File(service.cacheDir, "sing-box").apply { mkdirs() }

            val setup = SetupOptions().apply {
                basePath = baseDir.path
                workingPath = workDir.path
                tempPath = tempDir.path
                fixAndroidStack = true
                logMaxLines = 300L
                debug = false
            }
            Libbox.setup(setup)
            callbacks.onLog("libbox ${Libbox.version()} initialized (Go ${Libbox.goVersion()}).")

            // Validate config against the real sing-box v1.14.12 parser before starting.
            Libbox.checkConfig(singBoxJson)

            val handler = object : CommandServerHandler {
                override fun connectSSHAgent(): Int = -1

                override fun getSystemProxyStatus(): SystemProxyStatus =
                    SystemProxyStatus().apply {
                        available = false
                        enabled = false
                    }

                override fun serviceReload() {
                    callbacks.onLog("Service reload requested.")
                }

                override fun serviceStop() {
                    callbacks.onLog("Service stop requested by core.")
                    callbacks.onStopped(null)
                }

                override fun setSystemProxyEnabled(isEnabled: Boolean) = Unit

                override fun triggerNativeCrash() {
                    error("Native crash triggered")
                }

                override fun writeDebugMessage(message: String) {
                    if (message.isNotBlank()) callbacks.onLog(message)
                }
            }

            val adapter = AndroidPlatformAdapter(service, callbacks) { pfd ->
                tunFd = pfd
            }
            platformAdapter = adapter

            val server = Libbox.newCommandServer(handler, adapter)
            server.start()
            server.startOrReloadService(singBoxJson, OverrideOptions())
            commandServer = server

            callbacks.onLog("OpenBox tunnel started with sing-box openvpn-client endpoint.")
            callbacks.onStarted()
        } catch (t: Throwable) {
            callbacks.onLog("libbox start error: ${t.message}")
            stop()
            callbacks.onStopped(t.message ?: "Failed to start libbox")
        }
    }

    override fun stop() {
        val server = commandServer
        commandServer = null
        if (server != null) {
            runCatching { server.closeService() }
            runCatching { server.close() }
        }
        runCatching { platformAdapter?.close() }
        platformAdapter = null
        runCatching { tunFd?.close() }
        tunFd = null
    }
}

private class AndroidPlatformAdapter(
    private val vpnService: VpnService,
    private val callbacks: VpnEngineCallbacks,
    private val onTunOpened: (ParcelFileDescriptor) -> Unit
) : PlatformInterface {

    private val connectivity: ConnectivityManager =
        vpnService.getSystemService(ConnectivityManager::class.java)

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastIfKey: String = ""
    private var currentUnderlyingNetwork: Network? = null

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!vpnService.protect(fd)) {
            callbacks.onLog("Warning: VpnService.protect($fd) returned false.")
        }
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun openTun(options: TunOptions): Int {
        val builder = vpnService.Builder()
            .setSession("OpenBox")
            .setMtu(options.mtu)

        val v4Addrs = options.inet4Address
        while (v4Addrs.hasNext()) {
            val addr = v4Addrs.next()
            builder.addAddress(addr.address(), addr.prefix())
        }
        var hasV6 = false
        val v6Addrs = options.inet6Address
        while (v6Addrs.hasNext()) {
            val addr = v6Addrs.next()
            builder.addAddress(addr.address(), addr.prefix())
            hasV6 = true
        }

        val dnsServers = options.dnsServerAddress
        while (dnsServers.hasNext()) {
            val dns = dnsServers.next()
            if (dns.isNotBlank()) builder.addDnsServer(dns)
        }

        if (options.autoRoute) {
            val v4Routes = options.inet4RouteAddress
            if (v4Routes.hasNext()) {
                while (v4Routes.hasNext()) {
                    val r = v4Routes.next()
                    builder.addRoute(r.address(), r.prefix())
                }
            } else {
                builder.addRoute("0.0.0.0", 0)
            }

            val v6Routes = options.inet6RouteAddress
            if (v6Routes.hasNext()) {
                while (v6Routes.hasNext()) {
                    val r = v6Routes.next()
                    builder.addRoute(r.address(), r.prefix())
                }
            } else if (hasV6) {
                builder.addRoute("::", 0)
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val ex4 = options.inet4RouteExcludeAddress
                while (ex4.hasNext()) {
                    val p = ex4.next()
                    runCatching {
                        builder.excludeRoute(IpPrefix(InetAddress.getByName(p.address()), p.prefix()))
                    }
                }
                val ex6 = options.inet6RouteExcludeAddress
                while (ex6.hasNext()) {
                    val p = ex6.next()
                    runCatching {
                        builder.excludeRoute(IpPrefix(InetAddress.getByName(p.address()), p.prefix()))
                    }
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
            // Always exclude OpenBox itself to prevent routing loops.
            runCatching { builder.addDisallowedApplication(vpnService.packageName) }
        }

        val pfd = builder.establish() ?: error("VpnService.Builder.establish() returned null")
        onTunOpened(pfd)
        return pfd.fd
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        closeDefaultInterfaceMonitor(listener)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                currentUnderlyingNetwork = network
                notifyInterface(network, listener)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (currentUnderlyingNetwork == null || network == currentUnderlyingNetwork) {
                    notifyInterface(network, listener)
                }
            }

            override fun onLost(network: Network) {
                if (network == currentUnderlyingNetwork) {
                    currentUnderlyingNetwork = null
                    lastIfKey = ""
                    listener.updateDefaultInterface("", -1, false, false)
                }
            }
        }
        networkCallback = callback
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            connectivity.registerNetworkCallback(request, callback)
            // Seed initial underlying non-VPN network synchronously
            @Suppress("DEPRECATION")
            val seed = connectivity.allNetworks.firstOrNull { net ->
                val c = connectivity.getNetworkCapabilities(net)
                c != null &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
            if (seed != null) {
                currentUnderlyingNetwork = seed
                notifyInterface(seed, listener)
            }
        }.onFailure { err ->
            callbacks.onLog("Default network monitor error: ${err.message}")
        }
    }

    private fun notifyInterface(network: Network, listener: InterfaceUpdateListener) {
        val lp = connectivity.getLinkProperties(network) ?: return
        val caps = connectivity.getNetworkCapabilities(network)
        if (caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) {
            return
        }
        val ifName = lp.interfaceName ?: return
        if (ifName.startsWith("tun")) return
        val ifIndex = runCatching { JavaNetworkInterface.getByName(ifName)?.index ?: -1 }.getOrDefault(-1)
        val isExpensive = caps != null && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isConstrained = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && caps != null) {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED)
        } else {
            false
        }
        // Deduplicate RSSI/bandwidth-only onCapabilitiesChanged events to prevent core reconnect storms.
        val key = "$ifName|$ifIndex|$isExpensive|$isConstrained"
        if (key == lastIfKey) return
        lastIfKey = key
        callbacks.onLog("Default interface -> $ifName (idx=$ifIndex, metered=$isExpensive)")
        listener.updateDefaultInterface(ifName, ifIndex, isExpensive, isConstrained)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        val cb = networkCallback ?: return
        networkCallback = null
        currentUnderlyingNetwork = null
        lastIfKey = ""
        runCatching { connectivity.unregisterNetworkCallback(cb) }
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val result = mutableListOf<LibboxNetworkInterface>()
        val rawInterfaces = runCatching {
            Collections.list(JavaNetworkInterface.getNetworkInterfaces())
        }.getOrDefault(emptyList())

        for (ni in rawInterfaces) {
            if (!ni.isUp || ni.isLoopback || ni.name.startsWith("tun")) continue
            val addrs = ni.interfaceAddresses
                .mapNotNull { ia ->
                    val host = ia.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    "$host/${ia.networkPrefixLength}"
                }
            if (addrs.isEmpty()) continue
            val entry = LibboxNetworkInterface().apply {
                index = ni.index
                name = ni.name
                mtu = runCatching { ni.mtu }.getOrDefault(1500)
                addresses = ListStringIterator(addrs)
                type = guessInterfaceType(ni.name)
                metered = false
            }
            result.add(entry)
        }
        return ListNetworkInterfaceIterator(result)
    }

    private fun guessInterfaceType(name: String): Int = when {
        name.startsWith("wlan") || name.startsWith("wifi") -> Libbox.InterfaceTypeWIFI
        name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("pdp") -> Libbox.InterfaceTypeCellular
        name.startsWith("eth") || name.startsWith("en") -> Libbox.InterfaceTypeEthernet
        else -> Libbox.InterfaceTypeOther
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        val owner = ConnectionOwner()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val uid = connectivity.getConnectionOwnerUid(
                    ipProtocol,
                    InetSocketAddress(sourceAddress, sourcePort),
                    InetSocketAddress(destinationAddress, destinationPort)
                )
                owner.userId = uid
                if (uid >= 0) {
                    val pkgs = vpnService.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
                    if (pkgs.isNotEmpty()) {
                        owner.setAndroidPackageNames(ListStringIterator(pkgs))
                    }
                }
            }
        }
        return owner
    }

    override fun sendNotification(notification: Notification) {
        callbacks.onLog("${notification.title}: ${notification.body}")
    }

    override fun cancelNotification(typeName: String, id: Int) = Unit

    override fun clearDNSCache() = Unit

    override fun readWIFIState(): WIFIState? = null

    override fun registerMyInterface(name: String) = Unit

    override fun includeAllNetworks(): Boolean = false

    override fun localDNSTransport(): LocalDNSTransport? = null

    override fun startNeighborMonitor(listener: NeighborUpdateListener) = Unit

    override fun closeNeighborMonitor(listener: NeighborUpdateListener) = Unit

    override fun usePlatformBridge(): Boolean = false

    override fun createBridge(options: BridgeOptions): BridgeSession {
        throw UnsupportedOperationException("Platform bridge not enabled")
    }

    override fun usePlatformShell(): Boolean = false

    override fun checkPlatformShell() {
        throw UnsupportedOperationException("Platform shell not enabled")
    }

    override fun lookupUser(name: String): PlatformUser {
        throw UnsupportedOperationException("Platform shell not enabled")
    }

    override fun lookupSFTPServer(): String {
        throw UnsupportedOperationException("Platform shell not enabled")
    }

    override fun readSystemSSHHostKey(): String {
        throw UnsupportedOperationException("Platform shell not enabled")
    }

    override fun openShellSession(
        user: PlatformUser,
        command: String,
        env: StringIterator,
        dir: String,
        rows: Int,
        cols: Int
    ): ShellSession {
        throw UnsupportedOperationException("Platform shell not enabled")
    }

    override fun tailscaleHostname(): String = ""

    override fun underAppStore(): Boolean = false

    override fun underNetworkExtension(): Boolean = false

    fun close() {
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { connectivity.unregisterNetworkCallback(cb) }
    }
}

private class ListStringIterator(private val items: List<String>) : StringIterator {
    private var idx = 0
    override fun hasNext(): Boolean = idx < items.size
    override fun len(): Int = items.size
    override fun next(): String = items[idx++]
}

private class ListNetworkInterfaceIterator(
    private val items: List<LibboxNetworkInterface>
) : NetworkInterfaceIterator {
    private var idx = 0
    override fun hasNext(): Boolean = idx < items.size
    override fun next(): LibboxNetworkInterface = items[idx++]
}
