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
import androidx.compose.runtime.LaunchedEffect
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
import io.openbox.vpn.core.AppThemeMode
import io.openbox.vpn.core.EngineType
import io.openbox.vpn.core.OpenBoxAuthClient
import io.openbox.vpn.core.OvpnParser
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.PingTester
import io.openbox.vpn.core.SidecarProfileCodec
import io.openbox.vpn.core.UpdateChecker
import io.openbox.vpn.core.UpdateInfo
import io.openbox.vpn.core.UpdateState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    HOME, PROFILES, ADD_PROFILE, SETTINGS, CONN_MODE, ENGINE_SETTINGS, ROUTING_MODE, DNS, RULES, DATA_USAGE, SUBS, RULE_SETS, LOGS, UPDATES, ACCOUNT
}

private fun isRunningAsAdmin(): Boolean = runCatching {
    if (!System.getProperty("os.name").orEmpty().lowercase().contains("win")) return true
    val p = ProcessBuilder("net", "session")
        .redirectErrorStream(true)
        .start()
    p.inputStream.use { it.readBytes() }
    p.waitFor() == 0
}.getOrDefault(false)

private fun relaunchAsAdminAndConnect(): Boolean = runCatching {
    val exePath = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() } ?: return false
    val pb = ProcessBuilder(
        "powershell", "-NoProfile", "-Command",
        "Start-Process -FilePath \$env:OB_EXE -WorkingDirectory (Split-Path -Parent \$env:OB_EXE) -ArgumentList '--auto-connect' -Verb RunAs"
    )
    pb.environment()["OB_EXE"] = exePath
    val proc = pb.start()
    proc.waitFor() == 0
}.getOrDefault(false)

fun main(args: Array<String>) = application {
    val autoConnectOnLaunch = remember { args.any { it == "--auto-connect" } }
    val windowState = rememberWindowState(size = DpSize(430.dp, 820.dp))
    val traySupported = remember { runCatching { SystemTray.isSupported() }.getOrDefault(false) }
    var isWindowVisible by remember { mutableStateOf(true) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var isTunnelActive by remember { mutableStateOf(false) }
    var themeMode by remember { mutableStateOf(DesktopStore.loadSettings().themeMode) }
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
        OpenBoxDesktopTheme(themeMode = themeMode) {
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
                        autoConnectOnLaunch = autoConnectOnLaunch,
                        onTunnelActiveChanged = { isTunnelActive = it },
                        onThemeModeChanged = { themeMode = it },
                        onRegisterShutdown = { shutdownRef[0] = it },
                        onRequestExit = { exitCompletely() }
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
                    "v$DESKTOP_APP_VERSION",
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
    autoConnectOnLaunch: Boolean,
    onTunnelActiveChanged: (Boolean) -> Unit,
    onThemeModeChanged: (AppThemeMode) -> Unit,
    onRegisterShutdown: (() -> Unit) -> Unit,
    onRequestExit: () -> Unit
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
    var pingingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateDownloadJob by remember { mutableStateOf<Job?>(null) }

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
        onThemeModeChanged(next.themeMode)
        runCatching { DesktopStore.saveSettings(next) }
            .onFailure { toast("Failed to save settings: ${it.message}") }
    }

    fun checkForUpdates(manual: Boolean) {
        if (updateState is UpdateState.Checking || updateState is UpdateState.Downloading) return
        scope.launch {
            updateState = UpdateState.Checking
            try {
                val info = UpdateChecker.checkWindowsUpdate(
                    manifestUrl = settingsRef[0].updateManifestUrl,
                    currentVersion = DESKTOP_APP_VERSION
                )
                if (info != null) {
                    updateState = UpdateState.Available(info)
                    showUpdateDialog = true
                } else {
                    updateState = UpdateState.UpToDate()
                    if (manual) toast("You're on the latest version ($DESKTOP_APP_VERSION)")
                }
            } catch (t: Throwable) {
                appendLog("Update check failed: ${t.message}")
                if (manual) {
                    updateState = UpdateState.Error(t.message ?: "Failed to check for updates")
                } else {
                    updateState = UpdateState.Idle
                }
            }
        }
    }

    fun startUpdateDownload(info: UpdateInfo) {
        if (updateState is UpdateState.Downloading) return
        showUpdateDialog = true
        updateDownloadJob?.cancel()
        updateDownloadJob = scope.launch {
            updateState = UpdateState.Downloading(info, 0L, -1L)
            try {
                val dir = File(DesktopStore.homeDir, "updates")
                val file = UpdateChecker.downloadToFile(info, dir) { done, total ->
                    SwingUtilities.invokeLater {
                        updateState = UpdateState.Downloading(info, done, total)
                    }
                }
                updateState = UpdateState.ReadyToInstall(info, file.absolutePath)
                toast("Downloaded OpenBox v${info.version}")
            } catch (_: CancellationException) {
                updateState = UpdateState.Available(info)
                toast("Download canceled")
            } catch (t: Throwable) {
                appendLog("Update download failed: ${t.message}")
                updateState = UpdateState.Error(t.message ?: "Download failed")
            }
        }
    }

    fun openUpdateFolder(filePath: String) {
        runCatching {
            val f = File(filePath)
            val target = if (f.exists()) f.parentFile else File(DesktopStore.homeDir, "updates")
            if (target != null) java.awt.Desktop.getDesktop().open(target)
        }.onFailure { toast("Cannot open folder: ${it.message}") }
    }

    fun installDownloadedUpdate(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            updateState = UpdateState.Error("Downloaded update file not found")
            return
        }
        val lower = file.name.lowercase()
        when {
            lower.endsWith(".msi") -> {
                runCatching {
                    ProcessBuilder("msiexec", "/i", file.absolutePath).start()
                    onRequestExit()
                }.onFailure { toast("Failed to launch installer: ${it.message}") }
            }
            lower.endsWith(".exe") -> {
                runCatching {
                    ProcessBuilder(file.absolutePath).start()
                    onRequestExit()
                }.onFailure { toast("Failed to launch installer: ${it.message}") }
            }
            lower.endsWith(".zip") -> {
                val appExePath = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }
                if (appExePath == null) {
                    openUpdateFolder(filePath)
                    toast("Update downloaded. Extract it to replace OpenBox.")
                    return
                }
                val appExe = File(appExePath)
                val appDir = appExe.parentFile ?: run {
                    openUpdateFolder(filePath)
                    return
                }
                runCatching {
                    val scriptFile = File(DesktopStore.homeDir, "updates/apply-update.ps1")
                    scriptFile.parentFile?.mkdirs()
                    scriptFile.writeText(
                        """
                        param([int]${'$'}TargetPid)
                        ${'$'}ErrorActionPreference = 'Stop'
                        ${'$'}zip = ${'$'}env:OB_UPD_ZIP
                        ${'$'}dest = ${'$'}env:OB_UPD_DEST
                        ${'$'}exe = ${'$'}env:OB_UPD_EXE
                        for (${'$'}i = 0; ${'$'}i -lt 60; ${'$'}i++) {
                            if (-not (Get-Process -Id ${'$'}TargetPid -ErrorAction SilentlyContinue)) { break }
                            Start-Sleep -Milliseconds 500
                        }
                        ${'$'}tmp = Join-Path (Split-Path -Parent ${'$'}zip) ('extract_' + [guid]::NewGuid().ToString('N'))
                        Expand-Archive -LiteralPath ${'$'}zip -DestinationPath ${'$'}tmp -Force
                        ${'$'}foundExe = Get-ChildItem -Path ${'$'}tmp -Recurse -Filter 'OpenBox.exe' | Select-Object -First 1
                        ${'$'}src = if (${'$'}foundExe) { ${'$'}foundExe.DirectoryName } else { ${'$'}tmp }
                        Copy-Item -Path (Join-Path ${'$'}src '*') -Destination ${'$'}dest -Recurse -Force
                        Remove-Item -LiteralPath ${'$'}tmp -Recurse -Force -ErrorAction SilentlyContinue
                        Start-Process -FilePath ${'$'}exe -WorkingDirectory ${'$'}dest
                        """.trimIndent(),
                        Charsets.UTF_8
                    )
                    val pid = ProcessHandle.current().pid().toString()
                    val pb = ProcessBuilder(
                        "powershell", "-NoProfile", "-ExecutionPolicy", "Bypass",
                        "-File", scriptFile.absolutePath, "-TargetPid", pid
                    )
                    pb.environment()["OB_UPD_ZIP"] = file.absolutePath
                    pb.environment()["OB_UPD_DEST"] = appDir.absolutePath
                    pb.environment()["OB_UPD_EXE"] = appExe.absolutePath
                    pb.start()
                    onRequestExit()
                }.onFailure {
                    appendLog("Auto-apply failed: ${it.message}")
                    openUpdateFolder(filePath)
                    toast("Downloaded to folder. Close OpenBox and extract manually.")
                }
            }
            else -> openUpdateFolder(filePath)
        }
    }

    fun logoutAccount(notifyExpired: Boolean = false) {
        val token = settingsRef[0].authToken
        scope.launch {
            isBusy = true
            try {
                if (token.isNotBlank() && !notifyExpired) {
                    OpenBoxAuthClient.logout(token)
                }
                val remaining = profilesRef[0].filterNot { it.isSystem }
                setProfilesAndSave(remaining)
                val activeId = settingsRef[0].activeProfileId
                val nextActive = if (activeId != null && remaining.any { it.id == activeId }) activeId else remaining.firstOrNull()?.id
                updateSettings { it.copy(authUsername = "", authToken = "", activeProfileId = nextActive) }
                toast(
                    if (notifyExpired) "Session expired. OpenBox profiles removed."
                    else "Logged out. OpenBox profiles removed."
                )
            } finally {
                isBusy = false
            }
        }
    }

    fun syncOpenBoxProfiles(silent: Boolean = false) {
        val token = settingsRef[0].authToken
        if (token.isBlank()) return
        scope.launch {
            if (!silent) isBusy = true
            try {
                val remote = OpenBoxAuthClient.fetchSystemProfiles(token)
                val mapped = remote.mapNotNull { entry ->
                    val uri = entry.uri.trim()
                    if (!SidecarProfileCodec.isSidecarInput(uri)) return@mapNotNull null
                    val sc = runCatching { SidecarProfileCodec.parse(uri, entry.name) }.getOrNull() ?: return@mapNotNull null
                    val finalUri = SidecarProfileCodec.updateMeta(sc.canonicalUri, entry.name, OpenBoxAuthClient.SYSTEM_GROUP_NAME)
                    DesktopProfile(
                        id = UUID.nameUUIDFromBytes("openbox-sys:${entry.name}:${sc.server}".toByteArray()).toString(),
                        name = entry.name,
                        group = OpenBoxAuthClient.SYSTEM_GROUP_NAME,
                        server = sc.server,
                        port = sc.port,
                        proto = sc.proto,
                        ovpnUri = finalUri,
                        subscriptionId = OpenBoxAuthClient.SYSTEM_SUBSCRIPTION_ID
                    )
                }
                val custom = profilesRef[0].filterNot { it.isSystem }
                setProfilesAndSave(mapped + custom)
                appendLog("Synced OpenBox system subscription: ${mapped.size} profile(s)")
                if (!silent) toast("OpenBox synced: ${mapped.size} profiles")
            } catch (_: SecurityException) {
                logoutAccount(notifyExpired = true)
            } catch (t: Throwable) {
                appendLog("OpenBox sync failed: ${t.message}")
                if (!silent) toast("Sync failed: ${t.message}")
            } finally {
                if (!silent) isBusy = false
            }
        }
    }

    fun loginAccount(username: String, password: String) {
        if (isBusy) return
        scope.launch {
            isBusy = true
            try {
                val res = OpenBoxAuthClient.login(username, password)
                updateSettings { it.copy(authUsername = res.username, authToken = res.token) }
                isBusy = false
                appendLog("Signed in as ${res.username}")
                toast("Signed in as ${res.username}")
                syncOpenBoxProfiles(silent = false)
            } catch (t: Throwable) {
                appendLog("Login failed: ${t.message}")
                toast(t.message ?: "Login failed")
                isBusy = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (settingsRef[0].autoUpdateEnabled) {
            checkForUpdates(manual = false)
        }
        if (settingsRef[0].isLoggedIn) {
            syncOpenBoxProfiles(silent = true)
        }
    }

    val manager = remember {
        SingBoxProcessManager(
            onLog = { line -> javax.swing.SwingUtilities.invokeLater { appendLog(line) } },
            onState = { st ->
                javax.swing.SwingUtilities.invokeLater {
                    vpnState = st
                    onTunnelActiveChanged(st is DesktopVpnState.Connected || st is DesktopVpnState.Connecting)
                    if (st is DesktopVpnState.Connected && st.profileId.isNotBlank()) {
                        updateSettings { it.copy(activeProfileId = st.profileId) }
                    }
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
            if (SidecarProfileCodec.isSidecarInput(trimmed)) {
                val parsed = SidecarProfileCodec.parse(trimmed, fallbackName)
                val p = DesktopProfile(
                    id = UUID.randomUUID().toString(),
                    name = parsed.name,
                    group = parsed.group,
                    server = parsed.server,
                    port = parsed.port,
                    proto = parsed.proto,
                    ovpnUri = parsed.canonicalUri
                )
                setProfilesAndSave(listOf(p) + profilesRef[0])
                updateSettings { it.copy(activeProfileId = p.id) }
                toast("Imported ${parsed.engine.label}: ${p.name}")
                return true
            }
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

    fun pickOvpnFile(): Pair<String, String>? {
        val dlg = FileDialog(null as Frame?, "Select profile (.ovpn, .skirk, .json)", FileDialog.LOAD).apply {
            file = "*.*"
            isVisible = true
        }
        val dir = dlg.directory ?: return null
        val fn = dlg.file ?: return null
        val base = fn.substringBeforeLast('.').ifBlank { "Imported" }
        return base to File(dir, fn).readText(Charsets.UTF_8)
    }

    val activeProfile = profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()

    LaunchedEffect(autoConnectOnLaunch) {
        if (autoConnectOnLaunch && activeProfile != null && vpnState is DesktopVpnState.Disconnected) {
            appendLog("Relaunched as Administrator — auto-connecting to ${activeProfile.name}…")
            manager.start(activeProfile, settingsRef[0])
        }
    }

    OpenBoxDesktopTheme(themeMode = settings.themeMode) {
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
                                    updateSettings { it.copy(activeProfileId = activeProfile.id) }
                                    if (settings.connectionMode == DesktopConnectionMode.TUN) {
                                        scope.launch(Dispatchers.IO) {
                                            val admin = isRunningAsAdmin()
                                            if (!admin) {
                                                withContext(Dispatchers.Main) {
                                                    appendLog("TUN mode requires Administrator — requesting elevation…")
                                                }
                                                val launched = relaunchAsAdminAndConnect()
                                                withContext(Dispatchers.Main) {
                                                    if (launched) {
                                                        onRequestExit()
                                                    } else {
                                                        toast("Administrator permission required for TUN mode (or run OpenBox.exe as Admin).")
                                                    }
                                                }
                                            } else {
                                                withContext(Dispatchers.Main) {
                                                    manager.start(activeProfile, settingsRef[0])
                                                }
                                            }
                                        }
                                    } else {
                                        manager.start(activeProfile, settings)
                                    }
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
                            sortMode = settings.profileSortMode,
                            pingingIds = pingingIds,
                            isBusy = isBusy,
                            onBack = { back() },
                            onAdd = { nav(DRoute.ADD_PROFILE) },
                            onPingAll = {
                                if (!isBusy) {
                                    scope.launch {
                                        isBusy = true
                                        try {
                                            // Ping 2 profiles at a time with real protocol handshake (OpenVPN reset / TLS+204).
                                            val snapshot = profilesRef[0]
                                            val engSettings = settingsRef[0].engineSettings
                                            for (batch in snapshot.chunked(2)) {
                                                val latMap = batch.map { p ->
                                                    async {
                                                        p.id to PingTester.measureProfileHandshakeMs(
                                                            storedUri = p.ovpnUri,
                                                            host = p.server,
                                                            port = p.port,
                                                            proto = p.proto,
                                                            engineSettings = engSettings
                                                        )
                                                    }
                                                }.awaitAll().toMap()
                                                val merged = profilesRef[0].map { p ->
                                                    latMap[p.id]?.let { ms -> p.copy(lastLatencyMs = ms) } ?: p
                                                }
                                                setProfilesAndSave(merged)
                                            }
                                            toast("Handshake test finished")
                                        } finally {
                                            isBusy = false
                                        }
                                    }
                                }
                            },
                            onPingOne = { p ->
                                if (p.id !in pingingIds) {
                                    scope.launch {
                                        pingingIds = pingingIds + p.id
                                        try {
                                            val ms = PingTester.measureProfileHandshakeMs(
                                                storedUri = p.ovpnUri,
                                                host = p.server,
                                                port = p.port,
                                                proto = p.proto,
                                                engineSettings = settingsRef[0].engineSettings
                                            )
                                            val merged = profilesRef[0].map { if (it.id == p.id) it.copy(lastLatencyMs = ms) else it }
                                            setProfilesAndSave(merged)
                                            toast("${p.name}: ${if (ms < 0) "timeout" else "$ms ms"}")
                                        } finally {
                                            pingingIds = pingingIds - p.id
                                        }
                                    }
                                }
                            },
                            onSortModeChange = { mode -> updateSettings { it.copy(profileSortMode = mode) } },
                            onSelect = { updateSettings { s -> s.copy(activeProfileId = it.id) } },
                            onShare = { if (!it.isSystem) shareTarget = it },
                            onEdit = { if (!it.isSystem) editTarget = it },
                            onDelete = { p ->
                                if (p.isSystem) {
                                    toast("OpenBox system profiles cannot be deleted. Log out to remove them.")
                                } else {
                                    val next = profilesRef[0].filterNot { it.id == p.id }
                                    setProfilesAndSave(next)
                                    if (settingsRef[0].activeProfileId == p.id) {
                                        updateSettings { it.copy(activeProfileId = next.firstOrNull()?.id) }
                                    }
                                }
                            },
                            onDeleteAll = {
                                val kept = profilesRef[0].filter { it.isSystem }
                                setProfilesAndSave(kept)
                                val activeId = settingsRef[0].activeProfileId
                                if (activeId == null || kept.none { it.id == activeId }) {
                                    updateSettings { it.copy(activeProfileId = kept.firstOrNull()?.id) }
                                }
                                toast(if (kept.isNotEmpty()) "Removed custom profiles (OpenBox profiles kept)" else "Removed all profiles")
                            }
                        )
                        DRoute.ADD_PROFILE -> DesktopAddProfileScreen(
                            onBack = { back() },
                            onPasteClipboard = { if (importText(readClipboard(), "Clipboard")) back() },
                            onPickFile = {
                                pickOvpnFile()?.let { (name, text) -> if (importText(text, name)) back() }
                            },
                            onImportText = { if (importText(it, "Pasted")) back() },
                            onOpenSubs = { nav(DRoute.SUBS) }
                        )
                        DRoute.SETTINGS -> DesktopSettingsScreen(
                            settings = settings,
                            subCount = subs.size,
                            updateState = updateState,
                            onBack = { back() },
                            onThemeModeChange = { mode -> updateSettings { it.copy(themeMode = mode) } },
                            onOpenMode = { nav(DRoute.CONN_MODE) },
                            onOpenEngineSettings = { nav(DRoute.ENGINE_SETTINGS) },
                            onOpenRouting = { nav(DRoute.ROUTING_MODE) },
                            onOpenDns = { nav(DRoute.DNS) },
                            onOpenRules = { nav(DRoute.RULES) },
                            onOpenDataUsage = { nav(DRoute.DATA_USAGE) },
                            onOpenSubs = { nav(DRoute.SUBS) },
                            onOpenRuleSets = { nav(DRoute.RULE_SETS) },
                            onOpenLogs = { nav(DRoute.LOGS) },
                            onOpenUpdates = { nav(DRoute.UPDATES) },
                            onOpenAccount = { nav(DRoute.ACCOUNT) },
                            systemProfileCount = profiles.count { it.isSystem }
                        )
                        DRoute.ACCOUNT -> DesktopAccountScreen(
                            settings = settings,
                            systemProfileCount = profiles.count { it.isSystem },
                            isBusy = isBusy,
                            onBack = { back() },
                            onLogin = { u, p -> loginAccount(u, p) },
                            onSync = { syncOpenBoxProfiles(silent = false) },
                            onLogout = { logoutAccount() }
                        )
                        DRoute.CONN_MODE -> DesktopConnectionModeScreen(settings, { back() }, ::updateSettings)
                        DRoute.ENGINE_SETTINGS -> DesktopEngineSettingsScreen(
                            settings = settings.engineSettings,
                            onBack = { back() },
                            onSave = { eng -> updateSettings { it.copy(engineSettings = eng) } },
                            onMessage = ::toast
                        )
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
                        DRoute.UPDATES -> DesktopUpdatesScreen(
                            settings = settings,
                            updateState = updateState,
                            onBack = { back() },
                            onToggleAutoUpdate = { enabled -> updateSettings { it.copy(autoUpdateEnabled = enabled) } },
                            onCheckNow = { checkForUpdates(manual = true) },
                            onDownload = { startUpdateDownload(it) },
                            onCancelDownload = { updateDownloadJob?.cancel(); updateDownloadJob = null },
                            onInstall = { installDownloadedUpdate(it) },
                            onOpenFolder = { openUpdateFolder(it) }
                        )
                    }
                }
            }
        }

        shareTarget?.let { p ->
            val engine = remember(p.ovpnUri) { SidecarProfileCodec.detectEngine(p.ovpnUri) }
            val raw = remember(p.ovpnUri) {
                if (engine == EngineType.OPENVPN) {
                    runCatching { OvpnParser.render(OvpnUriCodec.decode(p.ovpnUri)) }.getOrDefault("")
                } else {
                    p.ovpnUri
                }
            }
            val sb = remember(p.ovpnUri, settings) { runCatching { manager.buildConfig(p, settings) }.getOrDefault("Error") }
            DesktopShareDialog(p, raw, sb, ::copyClipboard) { shareTarget = null }
        }
        editTarget?.let { p ->
            val engine = remember(p.ovpnUri) { SidecarProfileCodec.detectEngine(p.ovpnUri) }
            val (u, pw) = remember(p.ovpnUri) {
                if (engine == EngineType.OPENVPN) {
                    runCatching { OvpnUriCodec.decode(p.ovpnUri).let { it.username to it.password } }.getOrDefault("" to "")
                } else {
                    "" to ""
                }
            }
            DesktopEditDialog(p, u, pw, onSave = { name, group, user, pass ->
                runCatching {
                    if (engine == EngineType.OPENVPN) {
                        val cfg = OvpnUriCodec.decode(p.ovpnUri)
                        cfg.name = name.ifBlank { p.name }
                        cfg.group = group.ifBlank { "Default" }
                        cfg.username = user
                        cfg.password = pass
                        val upd = p.copy(name = cfg.name, group = cfg.group, ovpnUri = OvpnUriCodec.encode(cfg))
                        setProfilesAndSave(profilesRef[0].map { if (it.id == p.id) upd else it })
                        toast("Saved ${upd.name}")
                    } else {
                        val nextName = name.ifBlank { p.name }
                        val nextGroup = group.ifBlank { p.group }
                        val nextUri = SidecarProfileCodec.updateMeta(p.ovpnUri, nextName, nextGroup)
                        val upd = p.copy(name = nextName, group = nextGroup, ovpnUri = nextUri)
                        setProfilesAndSave(profilesRef[0].map { if (it.id == p.id) upd else it })
                        toast("Saved ${upd.name}")
                    }
                }.onFailure { t ->
                    appendLog("Save profile error: ${t.message}")
                    toast("Save failed: ${t.message}")
                }
            }) { editTarget = null }
        }
        if (showUpdateDialog) {
            DesktopUpdateDialog(
                state = updateState,
                onDownload = { startUpdateDownload(it) },
                onCancelDownload = { updateDownloadJob?.cancel(); updateDownloadJob = null },
                onInstall = { installDownloadedUpdate(it) },
                onDismiss = { showUpdateDialog = false }
            )
        }
    }
}
