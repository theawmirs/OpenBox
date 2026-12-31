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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.data.VpnConnectionState
import io.openbox.vpn.ui.AppTab
import io.openbox.vpn.ui.ImportSheet
import io.openbox.vpn.ui.LogsScreen
import io.openbox.vpn.ui.OpenBoxBottomNav
import io.openbox.vpn.ui.OpenBoxViewModel
import io.openbox.vpn.ui.ProfileEditDialog
import io.openbox.vpn.ui.ProfilesScreen
import io.openbox.vpn.ui.RoutingScreen
import io.openbox.vpn.ui.ShareDialog
import io.openbox.vpn.ui.SplitTunnelScreen
import io.openbox.vpn.ui.SubscriptionsScreen
import io.openbox.vpn.ui.theme.OpenBoxTheme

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
                val logs by viewModel.logs.collectAsState()
                val apps by viewModel.installedApps.collectAsState()
                val isBusy by viewModel.isBusy.collectAsState()

                var activeTab by remember { mutableStateOf(AppTab.PROFILES) }
                var showImportSheet by remember { mutableStateOf(false) }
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
                ) { /* optional notification permission */ }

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
                            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        }.getOrNull()?.let { text ->
                            val fallbackName = uri.lastPathSegment
                                ?.substringAfterLast('/')
                                ?.removeSuffix(".ovpn")
                                ?.ifBlank { "Imported" } ?: "Imported"
                            viewModel.importText(text, fallbackName)
                        }
                    }
                }

                val toggleConnect = {
                    val running = vpnState is VpnConnectionState.Connected || vpnState is VpnConnectionState.Connecting
                    if (running) {
                        viewModel.disconnect()
                    } else {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        val prepare = VpnService.prepare(this)
                        if (prepare != null) {
                            vpnPermission.launch(prepare)
                        } else {
                            viewModel.connectActiveProfile()
                        }
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbar) },
                    bottomBar = {
                        OpenBoxBottomNav(activeTab = activeTab, onSelect = { activeTab = it })
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        when (activeTab) {
                            AppTab.PROFILES -> ProfilesScreen(
                                profiles = profiles,
                                settings = settings,
                                vpnState = vpnState,
                                isBusy = isBusy,
                                onSelect = { viewModel.selectProfile(it.id) },
                                onToggleConnect = toggleConnect,
                                onOpenImport = { showImportSheet = true },
                                onOpenLogs = { activeTab = AppTab.LOGS },
                                onPingAll = { viewModel.pingAll() },
                                onShare = { shareTarget = it },
                                onEdit = { editTarget = it },
                                onDelete = { viewModel.deleteProfile(it.id) }
                            )
                            AppTab.ROUTING -> RoutingScreen(
                                settings = settings,
                                isBusy = isBusy,
                                onUpdateRuleSets = { viewModel.updateRuleSets() },
                                onUpdate = { viewModel.updateSettings(it) }
                            )
                            AppTab.APPS -> SplitTunnelScreen(
                                apps = apps,
                                settings = settings,
                                onEnsureLoaded = { viewModel.loadInstalledAppsIfNeeded() },
                                onUpdate = { viewModel.updateSettings(it) }
                            )
                            AppTab.SUBS -> SubscriptionsScreen(
                                subscriptions = subscriptions,
                                isBusy = isBusy,
                                onAdd = { name, url -> viewModel.addSubscription(name, url) },
                                onRefresh = { viewModel.refreshSubscription(it) },
                                onDelete = { viewModel.deleteSubscription(it.id) }
                            )
                            AppTab.LOGS -> LogsScreen(
                                logs = logs,
                                onCopyAll = { copyToClipboard("OpenBox logs", it) },
                                onClear = { viewModel.clearLogs() }
                            )
                        }
                    }
                }

                if (showImportSheet) {
                    ImportSheet(
                        onDismiss = { showImportSheet = false },
                        onImportClipboard = {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
                            viewModel.importText(text, "Clipboard")
                        },
                        onPickOvpnFile = { openOvpnFile.launch(arrayOf("*/*")) },
                        onImportManualText = { viewModel.importText(it, "Pasted") },
                        onGoSubscriptions = { activeTab = AppTab.SUBS }
                    )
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
