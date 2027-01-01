package io.openbox.vpn.ui

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.openbox.vpn.BuildConfig
import io.openbox.vpn.OpenBoxApp
import io.openbox.vpn.core.ConnectionMode
import io.openbox.vpn.core.EngineType
import io.openbox.vpn.core.OpenBoxAuthClient
import io.openbox.vpn.core.OvpnParser
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.PingTester
import io.openbox.vpn.core.SidecarProfileCodec
import io.openbox.vpn.core.SingBoxConfigBuilder
import io.openbox.vpn.core.UpdateChecker
import io.openbox.vpn.core.UpdateInfo
import io.openbox.vpn.core.UpdateState
import io.openbox.vpn.data.AppSettings
import io.openbox.vpn.data.LiveTrafficState
import io.openbox.vpn.data.OpenBoxProfile
import io.openbox.vpn.data.RuleSetManager
import io.openbox.vpn.data.SubscriptionFetcher
import io.openbox.vpn.data.SubscriptionItem
import io.openbox.vpn.data.TrafficSnapshot
import io.openbox.vpn.data.TrafficStatsStore
import io.openbox.vpn.data.VpnConnectionState
import io.openbox.vpn.service.OpenBoxVpnService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class InstalledAppItem(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
    val icon: Drawable?
)

class OpenBoxViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as OpenBoxApp
    private val store = app.profileStore
    private val settingsRepo = app.settingsRepository

    private val _profiles = MutableStateFlow<List<OpenBoxProfile>>(emptyList())
    val profiles: StateFlow<List<OpenBoxProfile>> = _profiles.asStateFlow()

    private val _subscriptions = MutableStateFlow<List<SubscriptionItem>>(emptyList())
    val subscriptions: StateFlow<List<SubscriptionItem>> = _subscriptions.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _vpnState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val vpnState: StateFlow<VpnConnectionState> = _vpnState.asStateFlow()

    private val _liveTraffic = MutableStateFlow(LiveTrafficState())
    val liveTraffic: StateFlow<LiveTrafficState> = _liveTraffic.asStateFlow()

    private val _trafficSnapshot = MutableStateFlow(TrafficSnapshot())
    val trafficSnapshot: StateFlow<TrafficSnapshot> = _trafficSnapshot.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _pingingIds = MutableStateFlow<Set<String>>(emptySet())
    val pingingIds: StateFlow<Set<String>> = _pingingIds.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private var updateDownloadJob: Job? = null

    private val profileDbMutex = Mutex()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _promptEditProfile = MutableSharedFlow<OpenBoxProfile>(extraBufferCapacity = 4)
    val promptEditProfile: SharedFlow<OpenBoxProfile> = _promptEditProfile.asSharedFlow()

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                OpenBoxVpnService.ACTION_STATE_CHANGED -> {
                    val state = intent.getStringExtra(OpenBoxVpnService.EXTRA_STATE)
                    val id = intent.getStringExtra(OpenBoxVpnService.EXTRA_PROFILE_ID).orEmpty()
                    val name = intent.getStringExtra(OpenBoxVpnService.EXTRA_PROFILE_NAME).orEmpty()
                    val since = intent.getLongExtra(OpenBoxVpnService.EXTRA_SINCE_MS, 0L)
                    val error = intent.getStringExtra(OpenBoxVpnService.EXTRA_ERROR).orEmpty()
                    _vpnState.value = when (state) {
                        OpenBoxVpnService.STATE_CONNECTING -> VpnConnectionState.Connecting(name)
                        OpenBoxVpnService.STATE_CONNECTED -> {
                            if (id.isNotBlank()) selectProfile(id)
                            VpnConnectionState.Connected(id, name, since)
                        }
                        OpenBoxVpnService.STATE_ERROR -> {
                            refreshTrafficSnapshot()
                            VpnConnectionState.Error(error.ifBlank { "VPN error" })
                        }
                        else -> {
                            refreshTrafficSnapshot()
                            VpnConnectionState.Disconnected
                        }
                    }
                }
                OpenBoxVpnService.ACTION_TRAFFIC -> {
                    _liveTraffic.value = LiveTrafficState(
                        upSpeedBps = intent.getLongExtra(OpenBoxVpnService.EXTRA_UP_SPEED, 0L),
                        downSpeedBps = intent.getLongExtra(OpenBoxVpnService.EXTRA_DOWN_SPEED, 0L),
                        sessionUpBytes = intent.getLongExtra(OpenBoxVpnService.EXTRA_UP_TOTAL, 0L),
                        sessionDownBytes = intent.getLongExtra(OpenBoxVpnService.EXTRA_DOWN_TOTAL, 0L),
                        exitIp = intent.getStringExtra(OpenBoxVpnService.EXTRA_EXIT_IP).orEmpty(),
                        endpointAddr = intent.getStringExtra(OpenBoxVpnService.EXTRA_ENDPOINT_ADDR).orEmpty()
                    )
                }
                OpenBoxVpnService.ACTION_LOG -> {
                    val line = intent.getStringExtra(OpenBoxVpnService.EXTRA_LOG_LINE).orEmpty()
                    if (line.isNotEmpty()) appendLog(line)
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(OpenBoxVpnService.ACTION_STATE_CHANGED)
            addAction(OpenBoxVpnService.ACTION_TRAFFIC)
            addAction(OpenBoxVpnService.ACTION_LOG)
        }
        ContextCompat.registerReceiver(app, statusReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        viewModelScope.launch(Dispatchers.IO) {
            RuleSetManager.ensureBundled(app)
            _trafficSnapshot.value = TrafficStatsStore.read(app)
        }
        viewModelScope.launch {
            settingsRepo.settingsFlow.collect { _settings.value = it }
        }
        reloadData()
        queryServiceStatus()
        viewModelScope.launch {
            val saved = settingsRepo.settingsFlow.first()
            if (saved.autoUpdateEnabled) {
                checkForUpdates(manual = false)
            }
            if (saved.isLoggedIn) {
                syncOpenBoxProfiles(silent = true)
            }
        }
    }

    override fun onCleared() {
        runCatching { app.unregisterReceiver(statusReceiver) }
        super.onCleared()
    }

    fun reloadData() {
        viewModelScope.launch(Dispatchers.IO) {
            val loadedProfiles = store.getAllProfiles()
            val loadedSubs = store.getAllSubscriptions()
            val persistedActiveId = settingsRepo.settingsFlow.first().activeProfileId
            _profiles.value = loadedProfiles
            _subscriptions.value = loadedSubs
            if (loadedProfiles.isNotEmpty() &&
                (persistedActiveId == null || loadedProfiles.none { it.id == persistedActiveId })
            ) {
                selectProfile(loadedProfiles.first().id)
            }
        }
    }

    fun selectProfile(id: String) {
        viewModelScope.launch {
            settingsRepo.update { it.copy(activeProfileId = id) }
        }
    }

    fun importText(raw: String, fallbackName: String = "Imported"): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            _messages.tryEmit("Input is empty")
            return false
        }
        return try {
            if (SidecarProfileCodec.isSidecarInput(trimmed)) {
                val parsed = SidecarProfileCodec.parse(trimmed, fallbackName)
                val profile = OpenBoxProfile(
                    id = UUID.randomUUID().toString(),
                    name = parsed.name,
                    group = parsed.group,
                    server = parsed.server,
                    port = parsed.port,
                    proto = parsed.proto,
                    ovpnUri = parsed.canonicalUri
                )
                viewModelScope.launch {
                    profileDbMutex.withLock {
                        withContext(Dispatchers.IO) {
                            store.upsertProfile(profile)
                            _profiles.value = store.getAllProfiles()
                        }
                        settingsRepo.update { it.copy(activeProfileId = profile.id) }
                    }
                }
                appendLog("Imported ${parsed.engine.label} profile: ${profile.name}")
                _messages.tryEmit("Imported ${parsed.engine.label}: ${profile.name}")
                return true
            }
            val cfg = if (OvpnUriCodec.isOvpnUri(trimmed)) {
                OvpnUriCodec.decode(trimmed)
            } else {
                OvpnParser.parse(trimmed).also {
                    if (it.name.isBlank()) it.name = fallbackName
                }
            }
            if (cfg.remotes.isEmpty()) {
                _messages.tryEmit("No remote server found in config")
                return false
            }
            if (cfg.name.isBlank()) cfg.name = cfg.primaryRemote()
            val canonicalUri = OvpnUriCodec.encode(cfg)
            val first = cfg.remotes.first()
            val profile = OpenBoxProfile(
                id = UUID.randomUUID().toString(),
                name = cfg.name,
                group = cfg.group.ifBlank { "Default" },
                server = first.host,
                port = first.port,
                proto = first.proto,
                ovpnUri = canonicalUri
            )
            val needsCreds = cfg.authUserPass && (cfg.username.isBlank() || cfg.password.isBlank())
            viewModelScope.launch {
                profileDbMutex.withLock {
                    withContext(Dispatchers.IO) {
                        store.upsertProfile(profile)
                        _profiles.value = store.getAllProfiles()
                    }
                    settingsRepo.update { it.copy(activeProfileId = profile.id) }
                }
                if (needsCreds) {
                    _promptEditProfile.tryEmit(profile)
                }
            }
            appendLog("Imported profile: ${profile.name} (${profile.server}:${profile.port})")
            _messages.tryEmit("Imported: ${profile.name}")
            true
        } catch (t: Throwable) {
            appendLog("Import failed: ${t.message}")
            _messages.tryEmit("Import failed: ${t.message}")
            false
        }
    }

    fun updateProfileMeta(
        profile: OpenBoxProfile,
        newName: String,
        newGroup: String,
        newUser: String,
        newPass: String
    ) {
        if (profile.isSystem) {
            _messages.tryEmit("OpenBox system profiles cannot be edited")
            return
        }
        viewModelScope.launch {
            try {
                profileDbMutex.withLock {
                    val updated = withContext(Dispatchers.IO) {
                        val engine = SidecarProfileCodec.detectEngine(profile.ovpnUri)
                        val next = if (engine == EngineType.OPENVPN) {
                            val cfg = OvpnUriCodec.decode(profile.ovpnUri)
                            cfg.name = newName.trim().ifBlank { profile.name }
                            cfg.group = newGroup.trim().ifBlank { "Default" }
                            cfg.username = newUser
                            cfg.password = newPass
                            profile.copy(
                                name = cfg.name,
                                group = cfg.group,
                                ovpnUri = OvpnUriCodec.encode(cfg)
                            )
                        } else {
                            val nn = newName.trim().ifBlank { profile.name }
                            val ng = newGroup.trim().ifBlank { profile.group }
                            profile.copy(
                                name = nn,
                                group = ng,
                                ovpnUri = SidecarProfileCodec.updateMeta(profile.ovpnUri, nn, ng)
                            )
                        }
                        store.upsertProfile(next)
                        _profiles.value = store.getAllProfiles()
                        next
                    }
                    _messages.tryEmit("Saved ${updated.name}")
                }
            } catch (t: Throwable) {
                _messages.tryEmit("Save failed: ${t.message}")
            }
        }
    }

    fun deleteProfile(id: String) {
        val target = _profiles.value.firstOrNull { it.id == id }
        if (target?.isSystem == true) {
            _messages.tryEmit("OpenBox system profiles cannot be deleted. Log out to remove them.")
            return
        }
        viewModelScope.launch {
            profileDbMutex.withLock {
                val all = withContext(Dispatchers.IO) {
                    store.deleteProfile(id)
                    store.getAllProfiles().also { _profiles.value = it }
                }
                if (_settings.value.activeProfileId == id) {
                    settingsRepo.update { it.copy(activeProfileId = all.firstOrNull()?.id) }
                }
            }
        }
    }

    fun deleteAllProfiles() {
        viewModelScope.launch {
            profileDbMutex.withLock {
                val remaining = withContext(Dispatchers.IO) {
                    store.deleteNonSystemProfiles(OpenBoxAuthClient.SYSTEM_SUBSCRIPTION_ID)
                    store.getAllProfiles().also { _profiles.value = it }
                }
                val activeId = _settings.value.activeProfileId
                if (activeId == null || remaining.none { it.id == activeId }) {
                    settingsRepo.update { it.copy(activeProfileId = remaining.firstOrNull()?.id) }
                }
            }
            val msg = if (_settings.value.isLoggedIn) {
                "Removed custom profiles (OpenBox profiles kept)"
            } else {
                "Removed all profiles"
            }
            _messages.tryEmit(msg)
        }
    }

    fun loginAccount(username: String, password: String) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val res = OpenBoxAuthClient.login(username, password)
                settingsRepo.update { it.copy(authUsername = res.username, authToken = res.token) }
                _isBusy.value = false
                appendLog("Signed in as ${res.username}")
                _messages.tryEmit("Signed in as ${res.username}")
                syncOpenBoxProfiles(silent = false)
            } catch (t: Throwable) {
                appendLog("Login failed: ${t.message}")
                _messages.tryEmit(t.message ?: "Login failed")
                _isBusy.value = false
            }
        }
    }

    fun syncOpenBoxProfiles(silent: Boolean = false) {
        val token = _settings.value.authToken
        if (token.isBlank()) return
        viewModelScope.launch {
            if (!silent) _isBusy.value = true
            try {
                val remote = OpenBoxAuthClient.fetchSystemProfiles(token)
                val mapped = remote.mapNotNull { entry ->
                    val uri = entry.uri.trim()
                    if (!SidecarProfileCodec.isSidecarInput(uri)) return@mapNotNull null
                    val sc = runCatching { SidecarProfileCodec.parse(uri, entry.name) }.getOrNull() ?: return@mapNotNull null
                    val finalUri = SidecarProfileCodec.updateMeta(sc.canonicalUri, entry.name, OpenBoxAuthClient.SYSTEM_GROUP_NAME)
                    OpenBoxProfile(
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
                profileDbMutex.withLock {
                    withContext(Dispatchers.IO) {
                        store.replaceProfilesForSubscription(OpenBoxAuthClient.SYSTEM_SUBSCRIPTION_ID, mapped)
                        _profiles.value = store.getAllProfiles()
                    }
                }
                appendLog("Synced OpenBox system subscription: ${mapped.size} profile(s)")
                if (!silent) _messages.tryEmit("OpenBox synced: ${mapped.size} profiles")
            } catch (_: SecurityException) {
                logoutAccount(notifyExpired = true)
            } catch (t: Throwable) {
                appendLog("OpenBox sync failed: ${t.message}")
                if (!silent) _messages.tryEmit("Sync failed: ${t.message}")
            } finally {
                if (!silent) _isBusy.value = false
            }
        }
    }

    fun logoutAccount(notifyExpired: Boolean = false) {
        val token = _settings.value.authToken
        viewModelScope.launch {
            _isBusy.value = true
            try {
                if (token.isNotBlank() && !notifyExpired) {
                    OpenBoxAuthClient.logout(token)
                }
                profileDbMutex.withLock {
                    val remaining = withContext(Dispatchers.IO) {
                        store.deleteProfilesForSubscription(OpenBoxAuthClient.SYSTEM_SUBSCRIPTION_ID)
                        store.getAllProfiles().also { _profiles.value = it }
                    }
                    val activeId = _settings.value.activeProfileId
                    val nextActive = if (activeId != null && remaining.any { it.id == activeId }) activeId else remaining.firstOrNull()?.id
                    settingsRepo.update { it.copy(authUsername = "", authToken = "", activeProfileId = nextActive) }
                }
                _messages.tryEmit(
                    if (notifyExpired) "Session expired. OpenBox profiles removed."
                    else "Logged out. OpenBox profiles removed."
                )
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun pingProfile(profile: OpenBoxProfile) {
        if (profile.id in _pingingIds.value) return
        val engSettings = _settings.value.engineSettings
        viewModelScope.launch {
            _pingingIds.value = _pingingIds.value + profile.id
            try {
                val ms = PingTester.measureProfileHandshakeMs(
                    storedUri = profile.ovpnUri,
                    host = profile.server,
                    port = profile.port,
                    proto = profile.proto,
                    engineSettings = engSettings
                )
                withContext(Dispatchers.IO) { store.updateLatency(profile.id, ms) }
                _profiles.value = withContext(Dispatchers.IO) { store.getAllProfiles() }
                val label = if (ms < 0) "timeout" else "$ms ms"
                _messages.tryEmit("${profile.name}: $label")
            } finally {
                _pingingIds.value = _pingingIds.value - profile.id
            }
        }
    }

    fun pingAll() {
        val current = _profiles.value
        if (current.isEmpty() || _isBusy.value) return
        val engSettings = _settings.value.engineSettings
        viewModelScope.launch {
            _isBusy.value = true
            try {
                // Ping 2 profiles at a time with real protocol handshake (OpenVPN reset / TLS+204).
                for (batch in current.chunked(2)) {
                    val results = batch.map { p ->
                        async {
                            p.id to PingTester.measureProfileHandshakeMs(
                                storedUri = p.ovpnUri,
                                host = p.server,
                                port = p.port,
                                proto = p.proto,
                                engineSettings = engSettings
                            )
                        }
                    }.awaitAll()
                    withContext(Dispatchers.IO) {
                        for ((id, ms) in results) {
                            store.updateLatency(id, ms)
                        }
                    }
                    _profiles.value = withContext(Dispatchers.IO) { store.getAllProfiles() }
                }
                _messages.tryEmit("Handshake test finished")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun addSubscription(name: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) {
            _messages.tryEmit("Subscription URL is empty")
            return
        }
        val item = SubscriptionItem(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Subscription" },
            url = cleanUrl
        )
        viewModelScope.launch {
            profileDbMutex.withLock {
                withContext(Dispatchers.IO) {
                    store.upsertSubscription(item)
                    _subscriptions.value = store.getAllSubscriptions()
                }
            }
            refreshSubscription(item)
        }
    }

    fun deleteSubscription(id: String) {
        viewModelScope.launch {
            profileDbMutex.withLock {
                withContext(Dispatchers.IO) {
                    store.deleteSubscription(id)
                    _subscriptions.value = store.getAllSubscriptions()
                    _profiles.value = store.getAllProfiles()
                }
            }
        }
    }

    fun refreshSubscription(item: SubscriptionItem) {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                val result = SubscriptionFetcher.fetch(item)
                val updated = item.copy(
                    name = result.name?.takeIf { it.isNotBlank() } ?: item.name,
                    lastUpdatedAt = System.currentTimeMillis(),
                    profileCount = result.profiles.size
                )
                profileDbMutex.withLock {
                    withContext(Dispatchers.IO) {
                        store.replaceProfilesForSubscription(item.id, result.profiles)
                        store.upsertSubscription(updated)
                        _subscriptions.value = store.getAllSubscriptions()
                        _profiles.value = store.getAllProfiles()
                    }
                }
                appendLog("Updated subscription '${updated.name}': ${result.profiles.size} profile(s)")
                _messages.tryEmit("Updated ${updated.name}: ${result.profiles.size} profiles")
            } catch (t: Throwable) {
                appendLog("Subscription error (${item.name}): ${t.message}")
                _messages.tryEmit("Subscription failed: ${t.message}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            settingsRepo.update(transform)
        }
    }

    fun loadInstalledAppsIfNeeded() {
        if (_installedApps.value.isNotEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val pm = app.packageManager
            val apps = pm.getInstalledApplications(0)
                .filter { it.packageName != app.packageName }
                .map { info ->
                    InstalledAppItem(
                        packageName = info.packageName,
                        label = pm.getApplicationLabel(info).toString(),
                        isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                        icon = runCatching { pm.getApplicationIcon(info) }.getOrNull()
                    )
                }
                .sortedBy { it.label.lowercase() }
            _installedApps.value = apps
        }
    }

    fun buildActiveSingBoxJson(
        profile: OpenBoxProfile,
        includeFileLog: Boolean = false,
        probeHttpPort: Int = 0,
        sidecarPort: Int = 0
    ): String {
        RuleSetManager.ensureBundled(app)
        val engine = SidecarProfileCodec.detectEngine(profile.ovpnUri)
        val localPaths = RuleSetManager.localPaths(app)
        val base = _settings.value.toRoutingOptions(localPaths)
        val opts = if (includeFileLog) {
            val logPath = File(app.filesDir, OpenBoxVpnService.LOG_FILE_NAME).absolutePath
            base.copy(logOutputPath = logPath, logLevel = "info", probeHttpPort = probeHttpPort)
        } else {
            base.copy(probeHttpPort = probeHttpPort)
        }
        return if (engine == EngineType.OPENVPN) {
            val cfg = OvpnUriCodec.decode(profile.ovpnUri)
            SingBoxConfigBuilder.build(cfg, opts)
        } else {
            val port = if (sidecarPort in 1..65535) sidecarPort else 10901
            SingBoxConfigBuilder.buildForSocksUpstream(port, engine.supportsUdp, opts)
        }
    }

    fun updateRuleSets() {
        viewModelScope.launch {
            _isBusy.value = true
            try {
                RuleSetManager.ensureBundled(app)
                val res = RuleSetManager.updateAll(app, _settings.value)
                val okCount = res.values.count { it }
                appendLog("Rule sets update: $okCount/${res.size} succeeded ($res)")
                _messages.tryEmit("Rule sets updated: $okCount/${res.size}")
            } finally {
                _isBusy.value = false
            }
        }
    }

    fun exportRawOvpn(profile: OpenBoxProfile): String {
        if (profile.isSystem) return ""
        val engine = SidecarProfileCodec.detectEngine(profile.ovpnUri)
        return if (engine == EngineType.OPENVPN) {
            OvpnParser.render(OvpnUriCodec.decode(profile.ovpnUri))
        } else {
            profile.ovpnUri
        }
    }

    fun readCredentials(profile: OpenBoxProfile): Pair<String, String> = runCatching {
        if (SidecarProfileCodec.detectEngine(profile.ovpnUri) != EngineType.OPENVPN) {
            return@runCatching "" to ""
        }
        val cfg = OvpnUriCodec.decode(profile.ovpnUri)
        cfg.username to cfg.password
    }.getOrDefault("" to "")

    fun connectActiveProfile() {
        val activeId = _settings.value.activeProfileId
        val profile = _profiles.value.firstOrNull { it.id == activeId }
            ?: _profiles.value.firstOrNull()
        if (profile == null) {
            _messages.tryEmit("Import a profile first")
            return
        }
        selectProfile(profile.id)
        val engine = SidecarProfileCodec.detectEngine(profile.ovpnUri)
        _vpnState.value = VpnConnectionState.Connecting(profile.name)
        viewModelScope.launch {
            try {
                val (probePort, sidecarPort, isProxyOnly, localProxyPort) = withContext(Dispatchers.IO) {
                    val pp = runCatching {
                        java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
                    }.getOrDefault(0)
                    val isSidecar = engine != EngineType.OPENVPN
                    val sp = if (isSidecar) {
                        runCatching {
                            java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { it.localPort }
                        }.getOrDefault(10901)
                    } else {
                        0
                    }
                    if (isSidecar) {
                        val workDir = File(app.filesDir, "sidecar/${engine.id}").apply { mkdirs() }
                        if (engine == EngineType.FLOW_DRIVER) {
                            val parsedFlow = runCatching { SidecarProfileCodec.parseEnvelope(profile.ovpnUri) }.getOrNull()
                            val existingToken = File(workDir, "flow_credentials.json.token")
                            if (parsedFlow != null && parsedFlow.tokenJson.isBlank() && !existingToken.exists()) {
                                error("FlowDriver OAuth token missing. Re-sync your subscription.")
                            }
                        }
                        val spec = SidecarProfileCodec.prepareLaunchSpec(
                            profile.ovpnUri,
                            workDir,
                            sp,
                            extraEnv = mapOf("TMPDIR" to app.cacheDir.absolutePath),
                            engineSettings = _settings.value.engineSettings
                        )
                        val specJson = com.google.gson.Gson().toJson(spec)
                        File(app.filesDir, OpenBoxVpnService.SIDECAR_SPEC_FILE_NAME).writeText(specJson, Charsets.UTF_8)
                    }
                    val proxyOnly = _settings.value.connectionMode == ConnectionMode.PROXY
                    val proxyPort = _settings.value.proxyPort.coerceIn(1024, 65535)
                    val json = buildActiveSingBoxJson(profile, includeFileLog = true, probeHttpPort = pp, sidecarPort = sp)
                    File(app.filesDir, OpenBoxVpnService.CONFIG_FILE_NAME).writeText(json, Charsets.UTF_8)
                    listOf(pp, sp, if (proxyOnly) 1 else 0, proxyPort)
                }
                val isSidecar = engine != EngineType.OPENVPN
                val proxyOnly = isProxyOnly == 1
                val modeLabel = if (proxyOnly) "proxy :$localProxyPort" else "tunnel"
                appendLog("Starting ${engine.label} $modeLabel for ${profile.name}...")
                val intent = Intent(app, OpenBoxVpnService::class.java).apply {
                    action = OpenBoxVpnService.ACTION_START
                    putExtra(OpenBoxVpnService.EXTRA_PROFILE_ID, profile.id)
                    putExtra(OpenBoxVpnService.EXTRA_PROFILE_NAME, profile.name)
                    putExtra(OpenBoxVpnService.EXTRA_PROBE_PORT, probePort)
                    putExtra(OpenBoxVpnService.EXTRA_PROXY_MODE, proxyOnly)
                    putExtra(OpenBoxVpnService.EXTRA_PROXY_PORT, localProxyPort)
                    if (isSidecar) {
                        putExtra(OpenBoxVpnService.EXTRA_SIDECAR_ENGINE, engine.id)
                        putExtra(OpenBoxVpnService.EXTRA_SIDECAR_PORT, sidecarPort)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    app.startForegroundService(intent)
                } else {
                    app.startService(intent)
                }
            } catch (t: Throwable) {
                _vpnState.value = VpnConnectionState.Error(t.message ?: "Config error")
                appendLog("Failed to build config: ${t.message}")
                _messages.tryEmit("Config error: ${t.message}")
            }
        }
    }

    fun disconnect() {
        val intent = Intent(app, OpenBoxVpnService::class.java).apply {
            action = OpenBoxVpnService.ACTION_STOP
        }
        app.startService(intent)
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun checkForUpdates(manual: Boolean = true) {
        if (_updateState.value is UpdateState.Checking || _updateState.value is UpdateState.Downloading) return
        viewModelScope.launch {
            _updateState.value = UpdateState.Checking
            try {
                val url = settingsRepo.settingsFlow.first().updateManifestUrl
                val info = UpdateChecker.checkAndroidUpdate(
                    manifestUrl = url,
                    currentVersion = BuildConfig.VERSION_NAME,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    supportedAbis = Build.SUPPORTED_ABIS.toList()
                )
                if (info != null) {
                    _updateState.value = UpdateState.Available(info)
                    _showUpdateDialog.value = true
                } else {
                    _updateState.value = UpdateState.UpToDate()
                    if (manual) _messages.tryEmit("You're on the latest version (${BuildConfig.VERSION_NAME})")
                }
            } catch (t: Throwable) {
                appendLog("Update check failed: ${t.message}")
                if (manual) {
                    _updateState.value = UpdateState.Error(t.message ?: "Failed to check for updates")
                } else {
                    _updateState.value = UpdateState.Idle
                }
            }
        }
    }

    fun startUpdateDownload(info: UpdateInfo) {
        if (_updateState.value is UpdateState.Downloading) return
        _showUpdateDialog.value = true
        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            _updateState.value = UpdateState.Downloading(info, 0L, -1L)
            try {
                val dir = File(app.cacheDir, "updates")
                val file = UpdateChecker.downloadToFile(info, dir) { done, total ->
                    _updateState.value = UpdateState.Downloading(info, done, total)
                }
                _updateState.value = UpdateState.ReadyToInstall(info, file.absolutePath)
                installDownloadedUpdate(file.absolutePath)
            } catch (_: CancellationException) {
                _updateState.value = UpdateState.Available(info)
                _messages.tryEmit("Download canceled")
            } catch (t: Throwable) {
                appendLog("Update download failed: ${t.message}")
                _updateState.value = UpdateState.Error(t.message ?: "Download failed")
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
    }

    fun dismissUpdateDialog() {
        _showUpdateDialog.value = false
    }

    fun openUpdateDialog() {
        _showUpdateDialog.value = true
    }

    fun installDownloadedUpdate(filePath: String) {
        val file = File(filePath)
        if (!file.exists()) {
            _updateState.value = UpdateState.Error("Downloaded APK not found")
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !app.packageManager.canRequestPackageInstalls()) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${app.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { app.startActivity(intent) }
            _messages.tryEmit("Allow installing unknown apps for OpenBox, then tap Install")
            return
        }
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            app.startActivity(intent)
        } catch (t: Throwable) {
            appendLog("Install launch failed: ${t.message}")
            _messages.tryEmit("Unable to launch installer: ${t.message}")
        }
    }

    fun refreshTrafficSnapshot() {
        viewModelScope.launch(Dispatchers.IO) {
            _trafficSnapshot.value = TrafficStatsStore.read(app)
        }
    }

    fun resetTrafficStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _trafficSnapshot.value = TrafficStatsStore.reset(app)
            _messages.tryEmit("Data usage cleared")
        }
    }

    fun appendLog(line: String) {
        val next = (_logs.value + line).takeLast(300)
        _logs.value = next
    }

    private fun queryServiceStatus() {
        val intent = Intent(app, OpenBoxVpnService::class.java).apply {
            action = OpenBoxVpnService.ACTION_QUERY_STATUS
        }
        runCatching { app.startService(intent) }
    }
}
