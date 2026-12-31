package io.openbox.vpn

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.data.VpnConnectionState
import io.openbox.vpn.ui.AddProfileScreen
import io.openbox.vpn.ui.ConnectionModeScreen
import io.openbox.vpn.ui.CustomRulesScreen
import io.openbox.vpn.ui.DataUsageScreen
import io.openbox.vpn.ui.DnsPrivacyScreen
import io.openbox.vpn.ui.HomeScreen
import io.openbox.vpn.ui.LogsScreen
import io.openbox.vpn.ui.OpenBoxViewModel
import io.openbox.vpn.ui.ProfileEditDialog
import io.openbox.vpn.ui.ProfilesScreen
import io.openbox.vpn.ui.RoutingModeScreen
import io.openbox.vpn.ui.RuleSetsScreen
import io.openbox.vpn.ui.SettingsScreen
import io.openbox.vpn.ui.ShareDialog
import io.openbox.vpn.ui.SplitTunnelScreen
import io.openbox.vpn.ui.SubscriptionsScreen
import io.openbox.vpn.ui.theme.OpenBoxColors
import io.openbox.vpn.ui.theme.OpenBoxTheme

private enum class Route {
    HOME,
    PROFILES,
    ADD_PROFILE,
    SETTINGS,
    CONNECTION_MODE,
    ROUTING_MODE,
    VPN_APPS,
    DNS_PRIVACY,
    CUSTOM_RULES,
    SUBSCRIPTIONS,
    DATA_USAGE,
    RULE_SETS,
    LOGS
}

class MainActivity : ComponentActivity() {
    private val viewModel: OpenBoxViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            OpenBoxTheme {
                val profiles by viewModel.profiles.collectAsState()
                val subscriptions by viewModel.subscriptions.collectAsState()
                val settings by viewModel.settings.collectAsState()
                val vpnState by viewModel.vpnState.collectAsState()
                val liveTraffic by viewModel.liveTraffic.collectAsState()
                val trafficSnapshot by viewModel.trafficSnapshot.collectAsState()
                val logs by viewModel.logs.collectAsState()
                val apps by viewModel.installedApps.collectAsState()
                val isBusy by viewModel.isBusy.collectAsState()

                val backStack = remember { mutableStateListOf(Route.HOME) }
                val currentRoute = backStack.last()

                fun navigate(route: Route) {
                    if (backStack.last() != route) backStack.add(route)
                }

                fun goBack() {
                    if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
                }

                BackHandler(enabled = backStack.size > 1) { goBack() }

                var shareTarget by remember { mutableStateOf<OpenBoxProfile?>(null) }
                var editTarget by remember { mutableStateOf<OpenBoxProfile?>(null) }
                val snackbar = remember { SnackbarHostState() }

                LaunchedEffect(Unit) {
                    viewModel.messages.collect { snackbar.showSnackbar(it) }
                }
                LaunchedEffect(Unit) {
                    viewModel.promptEditProfile.collect { editTarget = it }
                }

                val notifPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission()
                ) { /* optional */ }

                val vpnPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { res ->
                    if (res.resultCode == RESULT_OK) {
                        viewModel.connectActiveProfile()
                    } else {
                        viewModel.appendLog("VPN permission denied by user.")
                    }
                }

                val openOvpnFile = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) {
                        runCatching {
                            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        }.getOrNull()?.let { text ->
                            val fallbackName = uri.lastPathSegment
                                ?.substringAfterLast('/')
                                ?.removeSuffix(".ovpn")
                                ?.ifBlank { "Imported" } ?: "Imported"
                            if (viewModel.importText(text, fallbackName) && currentRoute == Route.ADD_PROFILE) {
                                goBack()
                            }
                        }
                    }
                }

                val activeProfile = remember(profiles, settings.activeProfileId) {
                    profiles.firstOrNull { it.id == settings.activeProfileId } ?: profiles.firstOrNull()
                }

                val toggleConnect = {
                    val running = vpnState is VpnConnectionState.Connected || vpnState is VpnConnectionState.Connecting
                    if (running) {
                        viewModel.disconnect()
                    } else if (activeProfile == null) {
                        navigate(Route.ADD_PROFILE)
                    } else {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (settings.connectionMode == ConnectionMode.PROXY) {
                            viewModel.connectActiveProfile()
                        } else {
                            val prepare = VpnService.prepare(this)
                            if (prepare != null) {
                                vpnPermission.launch(prepare)
                            } else {
                                viewModel.connectActiveProfile()
                            }
                        }
                    }
                }

                Scaffold(
                    containerColor = OpenBoxColors.Canvas,
                    snackbarHost = { SnackbarHost(snackbar) }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(OpenBoxColors.Canvas)
                            .padding(innerPadding)
                    ) {
                        AnimatedContent(
                            targetState = currentRoute,
                            transitionSpec = {
                                if (targetState == Route.HOME) {
                                    (fadeIn() + slideInHorizontally { -it / 8 }) togetherWith
                                        (fadeOut() + slideOutHorizontally { it / 8 })
                                } else {
                                    (fadeIn() + slideInHorizontally { it / 8 }) togetherWith
                                        (fadeOut() + slideOutHorizontally { -it / 8 })
                                }
                            },
                            label = "nav"
                        ) { route ->
                            when (route) {
                                Route.HOME -> HomeScreen(
                                    activeProfile = activeProfile,
                                    settings = settings,
                                    vpnState = vpnState,
                                    liveTraffic = liveTraffic,
                                    trafficSnapshot = trafficSnapshot,
                                    onToggleConnect = toggleConnect,
                                    onOpenProfiles = { navigate(Route.PROFILES) },
                                    onOpenRouting = { navigate(Route.ROUTING_MODE) },
                                    onOpenDataUsage = { navigate(Route.DATA_USAGE) },
                                    onOpenSettings = { navigate(Route.SETTINGS) },
                                    onOpenLogs = { navigate(Route.LOGS) },
                                    onCopyProxy = { addr -> copyToClipboard("SOCKS5/HTTP proxy", addr) }
                                )
                                Route.PROFILES -> ProfilesScreen(
                                    profiles = profiles,
                                    activeProfileId = activeProfile?.id,
                                    isBusy = isBusy,
                                    onBack = { goBack() },
                                    onAddProfile = { navigate(Route.ADD_PROFILE) },
                                    onPingAll = { viewModel.pingAll() },
                                    onSelect = { viewModel.selectProfile(it.id) },
                                    onShare = { shareTarget = it },
                                    onEdit = { editTarget = it },
                                    onDelete = { viewModel.deleteProfile(it.id) }
                                )
                                Route.ADD_PROFILE -> AddProfileScreen(
                                    onBack = { goBack() },
                                    onPasteClipboard = {
                                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this@MainActivity)?.toString().orEmpty()
                                        if (viewModel.importText(text, "Clipboard")) goBack()
                                    },
                                    onPickFile = { openOvpnFile.launch(arrayOf("*/*")) },
                                    onImportText = {
                                        if (viewModel.importText(it, "Pasted")) goBack()
                                    },
                                    onOpenSubscriptions = { navigate(Route.SUBSCRIPTIONS) }
                                )
                                Route.SETTINGS -> SettingsScreen(
                                    settings = settings,
                                    subscriptionCount = subscriptions.size,
                                    onBack = { goBack() },
                                    onOpenConnectionMode = { navigate(Route.CONNECTION_MODE) },
                                    onOpenRoutingMode = { navigate(Route.ROUTING_MODE) },
                                    onOpenVpnApps = { navigate(Route.VPN_APPS) },
                                    onOpenDnsPrivacy = { navigate(Route.DNS_PRIVACY) },
                                    onOpenCustomRules = { navigate(Route.CUSTOM_RULES) },
                                    onOpenSubscriptions = { navigate(Route.SUBSCRIPTIONS) },
                                    onOpenDataUsage = { navigate(Route.DATA_USAGE) },
                                    onOpenRuleSets = { navigate(Route.RULE_SETS) },
                                    onOpenLogs = { navigate(Route.LOGS) }
                                )
                                Route.CONNECTION_MODE -> ConnectionModeScreen(
                                    settings = settings,
                                    onBack = { goBack() },
                                    onUpdate = { viewModel.updateSettings(it) }
                                )
                                Route.ROUTING_MODE -> RoutingModeScreen(
                                    settings = settings,
                                    onBack = { goBack() },
                                    onSelect = { mode -> viewModel.updateSettings { it.copy(routingMode = mode) } }
                                )
                                Route.VPN_APPS -> SplitTunnelScreen(
                                    apps = apps,
                                    settings = settings,
                                    onEnsureLoaded = { viewModel.loadInstalledAppsIfNeeded() },
                                    onBack = { goBack() },
                                    onSave = { mode, pkgs ->
                                        viewModel.updateSettings {
                                            it.copy(splitTunnelMode = mode, splitTunnelPackages = pkgs)
                                        }
                                    }
                                )
                                Route.DNS_PRIVACY -> DnsPrivacyScreen(
                                    settings = settings,
                                    onBack = { goBack() },
                                    onUpdate = { viewModel.updateSettings(it) }
                                )
                                Route.CUSTOM_RULES -> CustomRulesScreen(
                                    settings = settings,
                                    onBack = { goBack() },
                                    onUpdate = { viewModel.updateSettings(it) }
                                )
                                Route.SUBSCRIPTIONS -> SubscriptionsScreen(
                                    subscriptions = subscriptions,
                                    isBusy = isBusy,
                                    onBack = { goBack() },
                                    onAdd = { name, url -> viewModel.addSubscription(name, url) },
                                    onRefresh = { viewModel.refreshSubscription(it) },
                                    onDelete = { viewModel.deleteSubscription(it.id) }
                                )
                                Route.DATA_USAGE -> DataUsageScreen(
                                    liveTraffic = liveTraffic,
                                    snapshot = trafficSnapshot,
                                    profiles = profiles,
                                    isConnected = vpnState is VpnConnectionState.Connected,
                                    onRefresh = { viewModel.refreshTrafficSnapshot() },
                                    onReset = { viewModel.resetTrafficStats() },
                                    onBack = { goBack() }
                                )
                                Route.RULE_SETS -> RuleSetsScreen(
                                    settings = settings,
                                    isBusy = isBusy,
                                    onBack = { goBack() },
                                    onUpdateRuleSets = { viewModel.updateRuleSets() },
                                    onUpdate = { viewModel.updateSettings(it) }
                                )
                                Route.LOGS -> LogsScreen(
                                    logs = logs,
                                    onBack = { goBack() },
                                    onCopyAll = { copyToClipboard("OpenBox logs", it) },
                                    onClear = { viewModel.clearLogs() }
                                )
                            }
                        }
                    }
                }

                shareTarget?.let { p ->
                    val rawOvpn = remember(p.ovpnUri) { runCatching { viewModel.exportRawOvpn(p) }.getOrDefault("") }
                    val json = remember(p.ovpnUri, settings) {
                        runCatching { viewModel.buildActiveSingBoxJson(p) }.getOrDefault("Failed to build config")
                    }
                    ShareDialog(
                        profile = p,
                        rawOvpn = rawOvpn,
                        singBoxJson = json,
                        onCopy = { label, value -> copyToClipboard(label, value) },
                        onDismiss = { shareTarget = null }
                    )
                }

                editTarget?.let { p ->
                    val (u, pw) = remember(p.ovpnUri) { viewModel.readCredentials(p) }
                    ProfileEditDialog(
                        profile = p,
                        initialUser = u,
                        initialPass = pw,
                        onSave = { name, group, user, pass ->
                            viewModel.updateProfileMeta(p, name, group, user, pass)
                        },
                        onDismiss = { editTarget = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme.equals("ovpn", ignoreCase = true)) {
            viewModel.importText(data.toString(), "Link")
        }
    }

    private fun copyToClipboard(label: String, value: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        viewModel.appendLog("Copied $label to clipboard.")
    }
}
