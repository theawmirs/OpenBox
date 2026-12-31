package io.openbox.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowScope
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import javax.imageio.ImageIO
import io.openbox.vpn.core.OvpnParser
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.PingTester
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.util.UUID
import javax.swing.SwingUtilities

private enum class DRoute {
    HOME, PROFILES, ADD_PROFILE, SETTINGS, CONN_MODE, ROUTING_MODE, DNS, RULES, DATA_USAGE, SUBS, RULE_SETS, LOGS
}

fun main() = application {
    val windowState = rememberWindowState(size = DpSize(430.dp, 820.dp))
    val traySupported = remember { runCatching { SystemTray.isSupported() }.getOrDefault(false) }
    var isWindowVisible by remember { mutableStateOf(true) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var isTunnelActive by remember { mutableStateOf(false) }
    val shutdownRef = remember { arrayOf<(() -> Unit)?>(null) }
    var awtWindowRef by remember { mutableStateOf<java.awt.Window?>(null) }

    val appBufferedImage = remember {
        runCatching {
            val stream = object {}.javaClass.classLoader.getResourceAsStream("openbox.png")
            stream?.use { ImageIO.read(it) }
        }.getOrNull()
    }
    val appIcon = remember(appBufferedImage) { appBufferedImage?.toPainter() }

    fun restoreFromTray() {
        SwingUtilities.invokeLater {
            isWindowVisible = true
            windowState.isMinimized = false
            awtWindowRef?.let { w ->
                w.isVisible = true
                w.toFront()
                w.requestFocus()
            }
        }
    }

    fun exitCompletely() {
        runCatching { shutdownRef[0]?.invoke() }
        exitApplication()
    }

    // Native Windows System Tray ("Show hidden icons") support.
    DisposableEffect(traySupported, appBufferedImage) {
        var addedIcon: TrayIcon? = null
        if (traySupported && appBufferedImage != null) {
            runCatching {
                val tray = SystemTray.getSystemTray()
                val menu = PopupMenu().apply {
                    add(MenuItem("Show OpenBox").apply {
                        addActionListener { restoreFromTray() }
                    })
                    addSeparator()
                    add(MenuItem("Exit").apply {
                        addActionListener {
                            SwingUtilities.invokeLater { exitCompletely() }
                        }
                    })
                }
                val icon = TrayIcon(appBufferedImage, "OpenBox", menu).apply {
                    isImageAutoSize = true
                    addMouseListener(object : MouseAdapter() {
                        override fun mouseClicked(e: MouseEvent) {
                            if (e.button == MouseEvent.BUTTON1) {
                                restoreFromTray()
                            }
                        }
                    })
                }
                tray.add(icon)
                addedIcon = icon
            }
        }
        onDispose {
            addedIcon?.let { icon ->
                runCatching { SystemTray.getSystemTray().remove(icon) }
            }
        }
    }

    Window(
        onCloseRequest = {
            if (!isWindowVisible) restoreFromTray()
            showExitConfirm = true
        },
        visible = isWindowVisible,
        title = "OpenBox",
        icon = appIcon,
        undecorated = true,
        resizable = false,
        state = windowState
    ) {
        DisposableEffect(window) {
            awtWindowRef = window
            onDispose { awtWindowRef = null }
        }
        OpenBoxDesktopTheme {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(OpenBoxColors.Canvas)
                    .border(1.dp, OpenBoxColors.Hairline)
            ) {
                OpenBoxWindowTitleBar(
                    onMinimize = {
                        if (traySupported) {
                            isWindowVisible = false
                        } else {
                            windowState.isMinimized = true
                        }
                    },
                    onClose = { showExitConfirm = true }
                )
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    OpenBoxDesktopApp(
                        onTunnelActiveChanged = { isTunnelActive = it },
                        onRegisterShutdown = { shutdownRef[0] = it }
                    )
                }
            }

            if (showExitConfirm) {
                AlertDialog(
                    onDismissRequest = { showExitConfirm = false },
                    containerColor = OpenBoxColors.SurfaceElevated,
                    title = {
                        Text(
                            "Exit OpenBox?",
                            color = OpenBoxColors.TextPrimary,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    text = {
                        Text(
                            if (isTunnelActive) {
                                "Your connection will be disconnected and OpenBox will close. Use Minimize to keep running in the system tray."
                            } else {
                                "Are you sure you want to close OpenBox?"
                            },
                            color = OpenBoxColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showExitConfirm = false
                                exitCompletely()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFB43440),
                                contentColor = Color.White
                            )
                        ) {
                            Text("Exit")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showExitConfirm = false }) {
                            Text("Cancel", color = OpenBoxColors.TextSecondary)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun WindowScope.OpenBoxWindowTitleBar(
    onMinimize: () -> Unit,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(38.dp)
            .background(OpenBoxColors.Canvas),
        verticalAlignment = Alignment.CenterVertically
    ) {
        WindowDraggableArea(modifier = Modifier.weight(1f).fillMaxHeight()) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OpenBoxBrandMark(18.dp)
                Spacer(Modifier.width(9.dp))
                Text(
                    "OpenBox",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = OpenBoxColors.TextPrimary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "v0.3.4",
                    style = MaterialTheme.typography.labelSmall,
                    color = OpenBoxColors.TextMuted
                )
            }
        }
        WindowCaptionButton(
            hoverColor = OpenBoxColors.SurfaceElevated,
            iconTint = OpenBoxColors.TextSecondary,
            onClick = onMinimize
        ) {
            Icon(Icons.Outlined.Remove, contentDescription = "Minimize", modifier = Modifier.size(16.dp))
        }
        WindowCaptionButton(
            hoverColor = Color(0xFFB43440),
            iconTint = OpenBoxColors.TextSecondary,
            onClick = onClose
        ) {
            Icon(Icons.Outlined.Close, contentDescription = "Close", modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
private fun WindowCaptionButton(
    hoverColor: Color,
    iconTint: Color,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        modifier = Modifier
            .width(44.dp)
            .fillMaxHeight()
            .background(if (hovered) hoverColor else Color.Transparent)
            .hoverable(interaction)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides if (hovered) OpenBoxColors.TextPrimary else iconTint
        ) {
            content()
        }
    }
}

@Composable
private fun OpenBoxDesktopApp(
    onTunnelActiveChanged: (Boolean) -> Unit,
    onRegisterShutdown: (() -> Unit) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var profiles by remember { mutableStateOf(DesktopStore.loadProfiles()) }
    var subs by remember { mutableStateOf(DesktopStore.loadSubscriptions()) }
    var settings by remember { mutableStateOf(DesktopStore.loadSettings()) }
    var trafficSnapshot by remember { mutableStateOf(DesktopStore.loadTraffic()) }
    var vpnState by remember { mutableStateOf<DesktopVpnState>(DesktopVpnState.Disconnected) }
    var liveTraffic by remember { mutableStateOf(LiveTrafficState()) }
    var logs by remember { mutableStateOf<List<String>>(emptyList()) }
    var isBusy by remember { mutableStateOf(false) }

    // Always-fresh holders prevent async operations (pingAll, subscription sync) from overwriting concurrent edits.
    val profilesRef = remember { arrayOf(profiles) }
    val subsRef = remember { arrayOf(subs) }
    val settingsRef = remember { arrayOf(settings) }
    fun setProfilesAndSave(next: List<DesktopProfile>) {
        profilesRef[0] = next
        profiles = next
        DesktopStore.saveProfiles(next)
    }
    fun setSubsAndSave(next: List<DesktopSubscription>) {
        subsRef[0] = next
        subs = next
        DesktopStore.saveSubscriptions(next)
    }

    val backStack = remember { mutableStateListOf(DRoute.HOME) }
    val currentRoute = backStack.last()
    fun nav(r: DRoute) { if (backStack.last() != r) backStack.add(r) }
    fun back() { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) }

    var shareTarget by remember { mutableStateOf<DesktopProfile?>(null) }
    var editTarget by remember { mutableStateOf<DesktopProfile?>(null) }

    fun toast(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }
    fun appendLog(line: String) { logs = (logs + line).takeLast(300) }
    fun updateSettings(transform: (DesktopSettings) -> DesktopSettings) {
        val next = transform(settingsRef[0])
        settingsRef[0] = next
        settings = next
        runCatching { DesktopStore.saveSettings(next) }
            .onFailure { toast("Failed to save settings: ${it.message}") }
    }

    val manager = remember {
        SingBoxProcessManager(
            onLog = { line -> javax.swing.SwingUtilities.invokeLater { appendLog(line) } },
            onState = { st ->
                javax.swing.SwingUtilities.invokeLater {
                    vpnState = st
                    onTunnelActiveChanged(st is DesktopVpnState.Connected || st is DesktopVpnState.Connecting)
                    if (st is DesktopVpnState.Disconnected || st is DesktopVpnState.Error) {
                        trafficSnapshot = DesktopStore.loadTraffic()
                    }
                }
            },
            onTraffic = { t -> javax.swing.SwingUtilities.invokeLater { liveTraffic = t } },
            onPersistDelta = { pid, up, down ->
                val updated = DesktopStore.addTrafficDelta(pid, up, down)
                javax.swing.SwingUtilities.invokeLater { trafficSnapshot = updated }
            }
        )
    }

    DisposableEffect(Unit) {
        DesktopStore.ensureBundledRuleSets()
        // Clean up any leftover loopback proxy left by a prior crash or forced shutdown.
        Thread({
            WindowsSystemProxy.cleanupStale(settingsRef[0].proxyPort) { msg ->
                SwingUtilities.invokeLater { appendLog(msg) }
            }
        }, "openbox-proxy-cleanup").apply { isDaemon = true; start() }
        val shutdownThread = Thread({ manager.stop() }, "openbox-shutdown-hook")
        runCatching { Runtime.getRuntime().addShutdownHook(shutdownThread) }
        onRegisterShutdown { manager.stop() }
        onDispose {
            runCatching { Runtime.getRuntime().removeShutdownHook(shutdownThread) }
            manager.stop()
        }
    }

    fun importText(raw: String, fallbackName: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) { toast("Input is empty"); return false }
        return try {
            val cfg = if (OvpnUriCodec.isOvpnUri(trimmed)) OvpnUriCodec.decode(trimmed) else OvpnParser.parse(trimmed).also {
                if (it.name.isBlank()) it.name = fallbackName
            }
            if (cfg.remotes.isEmpty()) { toast("No remote server found"); return false }
            if (cfg.name.isBlank()) cfg.name = cfg.primaryRemote()
            val r = cfg.remotes.first()
            val p = DesktopProfile(UUID.randomUUID().toString(), cfg.name, cfg.group.ifBlank { "Default" }, r.host, r.port, r.proto, OvpnUriCodec.encode(cfg))
            setProfilesAndSave(listOf(p) + profilesRef[0])
            updateSettings { it.copy(activeProfileId = p.id) }
            toast("Imported: ${p.name}")
            if (cfg.authUserPass && (cfg.username.isBlank() || cfg.password.isBlank())) editTarget = p
            true
        } catch (t: Throwable) {
            appendLog("Import error: ${t.message}")
            toast("Import failed: ${t.message}")
            false
        }
    }

    fun copyClipboard(text: String) {
        runCatching {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
            toast("Copied to clipboard")
        }
    }

    fun readClipboard(): String = runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor)?.toString().orEmpty()
    }.getOrDefault("")

    fun pickOvpnFile(): String? {
        val dlg = FileDialog(null as Frame?, "Select .ovpn profile", FileDialog.LOAD).apply {
            file = "*.ovpn"
            isVisible = true
        }
        val dir = dlg.directory ?: return null
        val fn = dlg.file ?: return null
        return File(dir, fn).readText(Charsets.UTF_8)
    }

    val activeProfile = profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()

    OpenBoxDesktopTheme {
        Scaffold(containerColor = OpenBoxColors.Canvas, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
            Box(Modifier.fillMaxSize().background(OpenBoxColors.Canvas).padding(pad)) {
                AnimatedContent(
                    targetState = currentRoute,
                    transitionSpec = {
                        if (targetState == DRoute.HOME) {
                            (fadeIn() + slideInHorizontally { -it / 8 }) togetherWith (fadeOut() + slideOutHorizontally { it / 8 })
                        } else {
                            (fadeIn() + slideInHorizontally { it / 8 }) togetherWith (fadeOut() + slideOutHorizontally { -it / 8 })
                        }
                    }
                ) { route ->
                    when (route) {
                        DRoute.HOME -> DesktopHomeScreen(
                            activeProfile = activeProfile,
                            settings = settings,
                            vpnState = vpnState,
                            liveTraffic = liveTraffic,
                            trafficSnapshot = trafficSnapshot,
                            onToggleConnect = {
                                if (vpnState is DesktopVpnState.Connected || vpnState is DesktopVpnState.Connecting) {
                                    manager.stop()
                                } else if (activeProfile == null) {
                                    nav(DRoute.ADD_PROFILE)
                                } else {
                                    manager.start(activeProfile, settings)
                                }
                            },
                            onOpenProfiles = { nav(DRoute.PROFILES) },
                            onOpenRouting = { nav(DRoute.ROUTING_MODE) },
                            onOpenDataUsage = { nav(DRoute.DATA_USAGE) },
                            onOpenSettings = { nav(DRoute.SETTINGS) },
                            onOpenLogs = { nav(DRoute.LOGS) },
                            onCopyProxy = ::copyClipboard
                        )
                        DRoute.PROFILES -> DesktopProfilesScreen(
                            profiles = profiles,
                            activeId = activeProfile?.id,
                            isBusy = isBusy,
                            onBack = { back() },
                            onAdd = { nav(DRoute.ADD_PROFILE) },
                            onPingAll = {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        val snapshot = profilesRef[0]
                                        val latMap = snapshot.map { p ->
                                            async { p.id to PingTester.measureTcpMs(p.server, p.port) }
                                        }.awaitAll().toMap()
                                        val merged = profilesRef[0].map { p ->
                                            latMap[p.id]?.let { ms -> p.copy(lastLatencyMs = ms) } ?: p
                                        }
                                        setProfilesAndSave(merged)
                                        toast("Latency test finished")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                            onSelect = { updateSettings { s -> s.copy(activeProfileId = it.id) } },
                            onShare = { shareTarget = it },
                            onEdit = { editTarget = it },
                            onDelete = { p ->
                                val next = profilesRef[0].filterNot { it.id == p.id }
                                setProfilesAndSave(next)
                                if (settingsRef[0].activeProfileId == p.id) {
                                    updateSettings { it.copy(activeProfileId = next.firstOrNull()?.id) }
                                }
                            }
                        )
                        DRoute.ADD_PROFILE -> DesktopAddProfileScreen(
                            onBack = { back() },
                            onPasteClipboard = { if (importText(readClipboard(), "Clipboard")) back() },
                            onPickFile = {
                                pickOvpnFile()?.let { if (importText(it, "Imported")) back() }
                            },
                            onImportText = { if (importText(it, "Pasted")) back() },
                            onOpenSubs = { nav(DRoute.SUBS) }
                        )
                        DRoute.SETTINGS -> DesktopSettingsScreen(
                            settings = settings,
                            subCount = subs.size,
                            onBack = { back() },
                            onOpenMode = { nav(DRoute.CONN_MODE) },
                            onOpenRouting = { nav(DRoute.ROUTING_MODE) },
                            onOpenDns = { nav(DRoute.DNS) },
                            onOpenRules = { nav(DRoute.RULES) },
                            onOpenDataUsage = { nav(DRoute.DATA_USAGE) },
                            onOpenSubs = { nav(DRoute.SUBS) },
                            onOpenRuleSets = { nav(DRoute.RULE_SETS) },
                            onOpenLogs = { nav(DRoute.LOGS) }
                        )
                        DRoute.CONN_MODE -> DesktopConnectionModeScreen(settings, { back() }, ::updateSettings)
                        DRoute.ROUTING_MODE -> DesktopRoutingModeScreen(settings, { back() }) { m -> updateSettings { it.copy(routingMode = m) } }
                        DRoute.DNS -> DesktopDnsScreen(settings, { back() }, ::updateSettings)
                        DRoute.RULES -> DesktopCustomRulesScreen(settings, { back() }, ::updateSettings)
                        DRoute.DATA_USAGE -> DesktopDataUsageScreen(
                            liveTraffic = liveTraffic,
                            snapshot = trafficSnapshot,
                            profiles = profiles,
                            isConnected = vpnState is DesktopVpnState.Connected,
                            onReset = { trafficSnapshot = DesktopStore.resetTraffic(); toast("Data usage cleared") },
                            onBack = { back() }
                        )
                        DRoute.SUBS -> DesktopSubsScreen(
                            subs = subs,
                            isBusy = isBusy,
                            onBack = { back() },
                            onAdd = { name, url ->
                                val item = DesktopSubscription(UUID.randomUUID().toString(), name.ifBlank { "Subscription" }, url.trim())
                                setSubsAndSave(subsRef[0] + item)
                                scope.launch {
                                    isBusy = true
                                    try {
                                        val (fetchedName, items) = DesktopStore.fetchSubscription(item)
                                        val upd = item.copy(name = fetchedName?.ifBlank { item.name } ?: item.name, lastUpdatedAt = System.currentTimeMillis(), profileCount = items.size)
                                        setSubsAndSave(subsRef[0].map { if (it.id == item.id) upd else it })
                                        setProfilesAndSave(items + profilesRef[0].filterNot { it.subscriptionId == item.id })
                                        toast("Synced ${items.size} profiles")
                                    } catch (t: Throwable) {
                                        toast("Sync failed: ${t.message}")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                            onRefresh = { item ->
                                scope.launch {
                                    isBusy = true
                                    try {
                                        val (fetchedName, items) = DesktopStore.fetchSubscription(item)
                                        val upd = item.copy(name = fetchedName?.ifBlank { item.name } ?: item.name, lastUpdatedAt = System.currentTimeMillis(), profileCount = items.size)
                                        setSubsAndSave(subsRef[0].map { if (it.id == item.id) upd else it })
                                        setProfilesAndSave(items + profilesRef[0].filterNot { it.subscriptionId == item.id })
                                        toast("Updated: ${items.size} profiles")
                                    } catch (t: Throwable) {
                                        toast("Sync failed: ${t.message}")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            },
                            onDelete = { item ->
                                setSubsAndSave(subsRef[0].filterNot { it.id == item.id })
                                val nextProfiles = profilesRef[0].filterNot { it.subscriptionId == item.id }
                                setProfilesAndSave(nextProfiles)
                                if (settingsRef[0].activeProfileId != null && nextProfiles.none { it.id == settingsRef[0].activeProfileId }) {
                                    updateSettings { it.copy(activeProfileId = nextProfiles.firstOrNull()?.id) }
                                }
                            }
                        )
                        DRoute.RULE_SETS -> DesktopRuleSetsScreen(isBusy, { back() }) {
                            scope.launch {
                                isBusy = true
                                try {
                                    val res = DesktopStore.updateRuleSets(settings)
                                    toast("Rule sets updated: ${res.values.count { it }}/${res.size}")
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                        DRoute.LOGS -> DesktopLogsScreen(logs, { back() }, ::copyClipboard) { logs = emptyList() }
                    }
                }
            }
        }

        shareTarget?.let { p ->
            val raw = remember(p.ovpnUri) { runCatching { OvpnParser.render(OvpnUriCodec.decode(p.ovpnUri)) }.getOrDefault("") }
            val sb = remember(p.ovpnUri, settings) { runCatching { manager.buildConfig(p, settings) }.getOrDefault("Error") }
            DesktopShareDialog(p, raw, sb, ::copyClipboard) { shareTarget = null }
        }
        editTarget?.let { p ->
            val (u, pw) = remember(p.ovpnUri) {
                runCatching { OvpnUriCodec.decode(p.ovpnUri).let { it.username to it.password } }.getOrDefault("" to "")
            }
            DesktopEditDialog(p, u, pw, onSave = { name, group, user, pass ->
                runCatching {
                    val cfg = OvpnUriCodec.decode(p.ovpnUri)
                    cfg.name = name.ifBlank { p.name }
                    cfg.group = group.ifBlank { "Default" }
                    cfg.username = user
                    cfg.password = pass
                    val upd = p.copy(name = cfg.name, group = cfg.group, ovpnUri = OvpnUriCodec.encode(cfg))
                    setProfilesAndSave(profilesRef[0].map { if (it.id == p.id) upd else it })
                    toast("Saved ${upd.name}")
                }.onFailure { t ->
                    appendLog("Save profile error: ${t.message}")
                    toast("Save failed: ${t.message}")
                }
            }) { editTarget = null }
        }
    }
}
