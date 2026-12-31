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
import io.nekohasekai.libbox.CommandClient
import io.nekohasekai.libbox.CommandClientHandler
import io.nekohasekai.libbox.CommandClientOptions
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionEvents
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.ExchangeContext
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.LogIterator
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OutboundGroupItemIterator
import io.nekohasekai.libbox.OutboundGroupIterator
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StatusMessage
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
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
    private var statusClient: CommandClient? = null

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

            startStatusClient(callbacks)

            callbacks.onLog("OpenBox tunnel started with sing-box openvpn-client endpoint.")
            callbacks.onStarted()
        } catch (t: Throwable) {
            callbacks.onLog("libbox start error: ${t.message}")
            stop()
            callbacks.onStopped(t.message ?: "Failed to start libbox")
        }
    }

    private fun startStatusClient(callbacks: VpnEngineCallbacks) {
        val options = CommandClientOptions().apply {
            addCommand(Libbox.CommandStatus)
            statusInterval = 1_000_000_000L // 1 second in nanoseconds
        }
        val clientHandler = object : CommandClientHandler {
            override fun clearLogs() = Unit
            override fun connected() = Unit
            override fun disconnected(message: String) = Unit
            override fun initializeClashMode(modeList: StringIterator, currentMode: String) = Unit
            override fun setDefaultLogLevel(level: Int) = Unit
            override fun updateClashMode(newMode: String) = Unit
            override fun writeConnectionEvents(events: ConnectionEvents) = Unit
            override fun writeGroups(groups: OutboundGroupIterator) = Unit
            override fun writeLogs(messageList: LogIterator) = Unit
            override fun writeOutbounds(outbounds: OutboundGroupItemIterator) = Unit
            override fun writeStatus(message: StatusMessage) {
                if (message.trafficAvailable) {
                    callbacks.onTraffic(
                        upSpeedBps = message.uplink,
                        downSpeedBps = message.downlink,
                        upTotalBytes = message.uplinkTotal,
                        downTotalBytes = message.downlinkTotal
                    )
                }
            }
        }
        runCatching {
            val client = Libbox.newCommandClient(clientHandler, options)
            client.connect()
            statusClient = client
        }.onFailure { err ->
            callbacks.onLog("Traffic monitor unavailable: ${err.message}")
        }
    }

    override fun stop() {
        val client = statusClient
        statusClient = null
        if (client != null) {
            runCatching { client.disconnect() }
        }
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
    private var loggedInterfacesOnce: Boolean = false
    @Volatile
    private var tunOpened: Boolean = false

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!vpnService.protect(fd) && tunOpened) {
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
        tunOpened = true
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
        val seenNames = mutableSetOf<String>()

        // Prefer Android ConnectivityManager + LinkProperties (SELinux-safe on Android 14/15/16).
        @Suppress("DEPRECATION")
        val networks = runCatching { connectivity.allNetworks.toList() }.getOrDefault(emptyList())
        for (net in networks) {
            val caps = connectivity.getNetworkCapabilities(net) ?: continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) continue
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
            val lp = connectivity.getLinkProperties(net) ?: continue
            val ifName = lp.interfaceName ?: continue
            if (ifName.startsWith("tun") || !seenNames.add(ifName)) continue

            val javaNi = runCatching { JavaNetworkInterface.getByName(ifName) }.getOrNull()
            val ifIndex = javaNi?.index ?: continue
            val addrList = lp.linkAddresses.mapNotNull { la ->
                val host = la.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                "$host/${la.prefixLength}"
            }
            if (addrList.isEmpty()) continue

            val dnsList = lp.dnsServers.mapNotNull { it.hostAddress?.substringBefore('%') }
            val gwList = lp.routes
                .filter { it.isDefaultRoute && it.hasGateway() }
                .mapNotNull { it.gateway?.hostAddress?.substringBefore('%') }
                .distinct()

            var flags = IFF_UP or IFF_RUNNING
            val isP2p = runCatching { javaNi.isPointToPoint }.getOrDefault(false)
            flags = flags or if (isP2p) IFF_POINTOPOINT else (IFF_BROADCAST or IFF_MULTICAST)
            if (runCatching { javaNi.isLoopback }.getOrDefault(false)) flags = flags or IFF_LOOPBACK

            val ifType = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> guessInterfaceType(ifName)
            }
            val mtuVal = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && lp.mtu > 0) {
                lp.mtu
            } else {
                runCatching { javaNi.mtu }.getOrDefault(1500).takeIf { it > 0 } ?: 1500
            }
            val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

            val entry = LibboxNetworkInterface().apply {
                index = ifIndex
                name = ifName
                mtu = mtuVal
                addresses = ListStringIterator(addrList)
                this.flags = flags
                type = ifType
                if (dnsList.isNotEmpty()) setDNSServer(ListStringIterator(dnsList))
                if (gwList.isNotEmpty()) setGateway(ListStringIterator(gwList))
                metered = isMetered
            }
            result.add(entry)
        }

        // Fallback if ConnectivityManager returned nothing (rare OEM quirk).
        if (result.isEmpty()) {
            val rawInterfaces = runCatching {
                Collections.list(JavaNetworkInterface.getNetworkInterfaces())
            }.getOrDefault(emptyList())

            for (ni in rawInterfaces) {
                if (!ni.isUp || ni.isLoopback || ni.name.startsWith("tun")) continue
                val addrs = ni.interfaceAddresses.mapNotNull { ia ->
                    val host = ia.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    "$host/${ia.networkPrefixLength}"
                }
                if (addrs.isEmpty()) continue
                var flags = IFF_UP or IFF_RUNNING
                flags = flags or if (runCatching { ni.isPointToPoint }.getOrDefault(false)) {
                    IFF_POINTOPOINT
                } else {
                    IFF_BROADCAST or IFF_MULTICAST
                }
                result.add(
                    LibboxNetworkInterface().apply {
                        index = ni.index
                        name = ni.name
                        mtu = runCatching { ni.mtu }.getOrDefault(1500).takeIf { it > 0 } ?: 1500
                        addresses = ListStringIterator(addrs)
                        this.flags = flags
                        type = guessInterfaceType(ni.name)
                        metered = false
                    }
                )
            }
        }

        if (!loggedInterfacesOnce) {
            loggedInterfacesOnce = true
            val summary = result.joinToString { "${it.name}(idx=${it.index},flags=${it.flags},type=${it.type})" }
            callbacks.onLog("Interfaces: [$summary]")
        }
        return ListNetworkInterfaceIterator(result)
    }

    companion object {
        // Linux net/if.h IFF_* flags required by sing-box InterfaceFinder
        private const val IFF_UP = 1 shl 0
        private const val IFF_BROADCAST = 1 shl 1
        private const val IFF_LOOPBACK = 1 shl 3
        private const val IFF_POINTOPOINT = 1 shl 4
        private const val IFF_RUNNING = 1 shl 6
        private const val IFF_MULTICAST = 1 shl 12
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

    override fun localDNSTransport(): LocalDNSTransport = object : LocalDNSTransport {
        override fun raw(): Boolean = false

        override fun exchange(ctx: ExchangeContext, message: ByteArray) {
            ctx.errorCode(2) // SERVFAIL — raw mode disabled
        }

        override fun lookup(ctx: ExchangeContext, network: String, domain: String) {
            try {
                val net = currentUnderlyingNetwork
                val resolved = if (net != null) {
                    net.getAllByName(domain)
                } else {
                    InetAddress.getAllByName(domain)
                }
                val filtered = when (network) {
                    "ip4" -> resolved.filterIsInstance<Inet4Address>()
                    "ip6" -> resolved.filterIsInstance<Inet6Address>()
                    else -> resolved.toList()
                }.mapNotNull { it.hostAddress?.substringBefore('%') }.distinct()

                if (filtered.isEmpty()) {
                    callbacks.onLog("LocalDNS $domain ($network) -> NXDOMAIN")
                    ctx.errorCode(3)
                } else {
                    callbacks.onLog("LocalDNS $domain ($network) -> ${filtered.joinToString(",")}")
                    ctx.success(filtered.joinToString("\n"))
                }
            } catch (_: UnknownHostException) {
                callbacks.onLog("LocalDNS $domain ($network) -> unknown host")
                ctx.errorCode(3)
            } catch (t: Throwable) {
                callbacks.onLog("LocalDNS $domain ($network) error: ${t.message}")
                ctx.errorCode(2)
            }
        }
    }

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
