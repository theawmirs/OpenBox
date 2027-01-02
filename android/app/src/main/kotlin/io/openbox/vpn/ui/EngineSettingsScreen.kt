package io.openbox.vpn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Save
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.openbox.vpn.core.EngineSettings
import io.openbox.vpn.core.FrontScanResult
import io.openbox.vpn.core.GoogleFrontScanner
import io.openbox.vpn.core.SKIRK_PRESETS
import io.openbox.vpn.core.SkirkSettings
import io.openbox.vpn.ui.theme.OpenBoxColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EngineSettingsScreen(
    settings: EngineSettings,
    onBack: () -> Unit,
    onSave: (EngineSettings) -> Unit,
    onMessage: (String) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Skirk", "Goose", "Flow", "MasterDNS", "CottonDNS", "Soar", "DNSTT", "NoizDNS", "VayDNS", "Slipstream", "DNS Scanner", "GFE Scanner")

    var sk by remember(settings.skirk) { mutableStateOf(settings.skirk) }
    var g by remember(settings.goose) { mutableStateOf(settings.goose) }
    var fl by remember(settings.flow) { mutableStateOf(settings.flow) }

    // Scanner state
    val scope = rememberCoroutineScope()
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var scanSni by remember { mutableStateOf("www.google.com") }
    var extraIps by remember { mutableStateOf("") }
    var samplePerSubnet by remember { mutableStateOf("2") }
    var scanChecked by remember { mutableIntStateOf(0) }
    var scanTotal by remember { mutableIntStateOf(0) }
    var scanResults by remember { mutableStateOf<List<FrontScanResult>>(emptyList()) }
    var selectedGfeIps by remember { mutableStateOf<Set<String>>(emptySet()) }
    val clipboard = LocalClipboardManager.current

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = OpenBoxColors.Connected,
        unfocusedBorderColor = OpenBoxColors.Hairline,
        focusedTextColor = OpenBoxColors.TextPrimary,
        unfocusedTextColor = OpenBoxColors.TextPrimary,
        focusedLabelColor = OpenBoxColors.Connected,
        unfocusedLabelColor = OpenBoxColors.TextSecondary,
        cursorColor = OpenBoxColors.Connected
    )

    Column(Modifier.fillMaxSize().background(OpenBoxColors.Canvas)) {
        SubScreenHeader(
            title = "Engine settings",
            onBack = {
                scanJob?.cancel()
                onBack()
            }
        )

        ScrollableTabRow(
            selectedTabIndex = tab,
            containerColor = OpenBoxColors.Canvas,
            contentColor = OpenBoxColors.Connected,
            edgePadding = 16.dp
        ) {
            tabs.forEachIndexed { idx, label ->
                Tab(
                    selected = tab == idx,
                    onClick = { tab = idx },
                    text = {
                        Text(
                            label,
                            color = if (tab == idx) OpenBoxColors.Connected else OpenBoxColors.TextSecondary,
                            fontWeight = if (tab == idx) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                )
            }
        }
        CalmHairline()

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp)
        ) {
            when (tab) {
                0 -> {
                    SectionLabel("Templates (Presets)")
                    Column(
                        Modifier.padding(horizontal = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SKIRK_PRESETS.forEach { preset ->
                            val isMatch = sk.pollIntervalMs == preset.settings.pollIntervalMs &&
                                sk.burstPoll == preset.settings.burstPoll &&
                                sk.uploadConcurrency == preset.settings.uploadConcurrency &&
                                sk.downloadConcurrency == preset.settings.downloadConcurrency
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isMatch) OpenBoxColors.ConnectedTint else OpenBoxColors.Surface)
                                    .clickable {
                                        sk = preset.settings.copy(
                                            googleIp = sk.googleIp,
                                            upstreamProxy = sk.upstreamProxy,
                                            clientId = sk.clientId
                                        )
                                        onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                                        onMessage("Applied preset: ${preset.label}")
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        preset.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isMatch) OpenBoxColors.Connected else OpenBoxColors.TextPrimary
                                    )
                                    Text(preset.description, style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextSecondary)
                                }
                                if (isMatch) Text("Active", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.Connected)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp)); CalmHairline(); Spacer(Modifier.height(6.dp))
                    SectionLabel("Route mode & transport")
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SkirkSettings.ROUTE_MODES.forEach { mode ->
                                FilterChip(
                                    selected = sk.routeMode == mode,
                                    onClick = { sk = sk.copy(routeMode = mode) },
                                    label = { Text(mode, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = OpenBoxColors.ConnectedTint,
                                        selectedLabelColor = OpenBoxColors.Connected
                                    )
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SkirkSettings.TRANSPORTS.forEach { tr ->
                                FilterChip(
                                    selected = sk.transport == tr,
                                    onClick = { sk = sk.copy(transport = tr) },
                                    label = { Text(tr) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = OpenBoxColors.ConnectedTint,
                                        selectedLabelColor = OpenBoxColors.Connected
                                    )
                                )
                            }
                        }
                        OutlinedTextField(
                            value = sk.googleIp,
                            onValueChange = { sk = sk.copy(googleIp = it) },
                            label = { Text("Google Edge IP") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntField("Poll ms", sk.pollIntervalMs, { sk = sk.copy(pollIntervalMs = it) }, fieldColors, Modifier.weight(1f))
                            IntField("Upload conc", sk.uploadConcurrency, { sk = sk.copy(uploadConcurrency = it) }, fieldColors, Modifier.weight(1f))
                            IntField("Download conc", sk.downloadConcurrency, { sk = sk.copy(downloadConcurrency = it) }, fieldColors, Modifier.weight(1f))
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    CalmSwitchRow(
                        title = "Burst poll",
                        subtitle = "Poll faster right after uploads for lower latency",
                        checked = sk.burstPoll,
                        onCheckedChange = { sk = sk.copy(burstPoll = it) }
                    )
                    if (sk.burstPoll) {
                        Row(Modifier.padding(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntField("Burst ms", sk.burstPollMs, { sk = sk.copy(burstPollMs = it) }, fieldColors, Modifier.weight(1f))
                            IntField("Window ms", sk.burstPollWindowMs, { sk = sk.copy(burstPollWindowMs = it) }, fieldColors, Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntField("Global conc (0=auto)", sk.concurrency, { sk = sk.copy(concurrency = it) }, fieldColors, Modifier.weight(1f))
                            IntField("Chunk bytes (0=def)", sk.chunkSize, { sk = sk.copy(chunkSize = it) }, fieldColors, Modifier.weight(1f))
                        }
                        OutlinedTextField(
                            value = sk.upstreamProxy,
                            onValueChange = { sk = sk.copy(upstreamProxy = it) },
                            label = { Text("Upstream proxy (optional)") },
                            placeholder = { Text("socks5h://127.0.0.1:11093") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = sk.clientId,
                            onValueChange = { sk = sk.copy(clientId = it) },
                            label = { Text("Client ID (optional)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    CalmSwitchRow(
                        title = "Observe logs",
                        subtitle = "Verbose mux observability logging",
                        checked = sk.observe,
                        onCheckedChange = { sk = sk.copy(observe = it) }
                    )
                    Box(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
                        PrimaryPillButton("Save Skirk settings", icon = Icons.Outlined.Save, onClick = {
                            onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                            onMessage("Skirk settings saved")
                        })
                    }
                }

                1 -> {
                    SectionLabel("GooseRelayVPN settings")
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = g.googleHost,
                            onValueChange = { g = g.copy(googleHost = it) },
                            label = { Text("Google Host IP (override)") },
                            placeholder = { Text("216.239.38.120") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = g.sniHostsText,
                            onValueChange = { g = g.copy(sniHostsText = it) },
                            label = { Text("SNI Hosts (comma or newline)") },
                            placeholder = { Text("www.google.com, mail.google.com") },
                            minLines = 2,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntField("Coalesce ms (0=off)", g.coalesceStepMs, { g = g.copy(coalesceStepMs = it) }, fieldColors, Modifier.weight(1f))
                            IntField("Idle slots (1-3)", g.idleSlotsPerBucket, { g = g.copy(idleSlotsPerBucket = it.coerceIn(0, 3)) }, fieldColors, Modifier.weight(1f))
                        }
                        OutlinedTextField(
                            value = g.scriptKeysText,
                            onValueChange = { g = g.copy(scriptKeysText = it) },
                            label = { Text("Script keys override (optional)") },
                            minLines = 2,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = g.relayUrlsText,
                            onValueChange = { g = g.copy(relayUrlsText = it) },
                            label = { Text("Direct relay URLs (disables fronting)") },
                            minLines = 2,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    CalmSwitchRow(
                        title = "Debug timing",
                        subtitle = "Log per-session TTFB and per-poll RTT",
                        checked = g.debugTiming,
                        onCheckedChange = { g = g.copy(debugTiming = it) }
                    )
                    Box(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
                        PrimaryPillButton("Save GooseRelay settings", icon = Icons.Outlined.Save, onClick = {
                            onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                            onMessage("GooseRelay settings saved")
                        })
                    }
                }

                2 -> {
                    SectionLabel("FlowDriver settings")
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            IntField("Refresh rate ms", fl.refreshRateMs, { fl = fl.copy(refreshRateMs = it) }, fieldColors, Modifier.weight(1f))
                            IntField("Flush rate ms", fl.flushRateMs, { fl = fl.copy(flushRateMs = it) }, fieldColors, Modifier.weight(1f))
                        }
                        OutlinedTextField(
                            value = fl.targetIp,
                            onValueChange = { fl = fl.copy(targetIp = it) },
                            label = { Text("Target IP:Port (override)") },
                            placeholder = { Text("216.239.38.120:443") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = fl.sni,
                            onValueChange = { fl = fl.copy(sni = it) },
                            label = { Text("SNI (override)") },
                            placeholder = { Text("google.com") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = fl.hostHeader,
                            onValueChange = { fl = fl.copy(hostHeader = it) },
                            label = { Text("Host Header (override)") },
                            placeholder = { Text("www.googleapis.com") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = fl.googleFolderId,
                            onValueChange = { fl = fl.copy(googleFolderId = it) },
                            label = { Text("Google Folder ID (optional)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = fl.clientId,
                            onValueChange = { fl = fl.copy(clientId = it) },
                            label = { Text("Client ID (optional)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    CalmSwitchRow(
                        title = "Insecure skip verify",
                        subtitle = "Skip TLS certificate verification if needed",
                        checked = fl.insecureSkipVerify,
                        onCheckedChange = { fl = fl.copy(insecureSkipVerify = it) }
                    )
                    Box(Modifier.padding(horizontal = 24.dp, vertical = 10.dp)) {
                        PrimaryPillButton("Save FlowDriver settings", icon = Icons.Outlined.Save, onClick = {
                            onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                            onMessage("FlowDriver settings saved")
                        })
                    }
                }

                3 -> MasterDnsPanel(settings.masterDns) { onSave(settings.copy(masterDns = it)); onMessage("Saved MasterDNS settings") }
                4 -> CottenDnsPanel(settings.cottenDns) { onSave(settings.copy(cottenDns = it)); onMessage("Saved CottonDNS settings") }
                5 -> SoarPanel(settings.soar) { onSave(settings.copy(soar = it)); onMessage("Saved Soar settings") }
                6 -> DnsttPanel(settings.dnstt) { onSave(settings.copy(dnstt = it)); onMessage("Saved DNSTT settings") }
                7 -> NoizDnsPanel(settings.noizDns) { onSave(settings.copy(noizDns = it)); onMessage("Saved NoizDNS settings") }
                8 -> VayDnsPanel(settings.vayDns) { onSave(settings.copy(vayDns = it)); onMessage("Saved VayDNS settings") }
                9 -> SlipstreamPanel(settings.slipstream) { onSave(settings.copy(slipstream = it)); onMessage("Saved Slipstream settings") }
                10 -> DnsScannerPanel(
                    currentSettings = settings,
                    onApplyResolvers = { next, msg -> onSave(next); onMessage(msg) },
                    onMessage = onMessage
                )
                11 -> {
                    SectionLabel("Google Domain-Fronting IP Scanner")
                    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Tests TCP :443 → TLS SNI → HTTP GET /generate_204 (3 at a time).",
                            style = MaterialTheme.typography.bodySmall,
                            color = OpenBoxColors.TextSecondary
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GoogleFrontScanner.DEFAULT_FRONT_DOMAINS.forEach { d ->
                                FilterChip(
                                    selected = scanSni == d,
                                    onClick = { scanSni = d },
                                    label = { Text(d, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = OpenBoxColors.ConnectedTint,
                                        selectedLabelColor = OpenBoxColors.Connected
                                    )
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = scanSni,
                                onValueChange = { scanSni = it },
                                label = { Text("Front SNI") },
                                singleLine = true,
                                colors = fieldColors,
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = samplePerSubnet,
                                onValueChange = { if (it.all(Char::isDigit)) samplePerSubnet = it },
                                label = { Text("Per subnet") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = extraIps,
                            onValueChange = { extraIps = it },
                            label = { Text("Extra IPs (optional, comma separated)") },
                            singleLine = true,
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        PrimaryPillButton(
                            text = if (scanning) "Stop scan ($scanChecked/$scanTotal)" else "Scan clean Google IPs",
                            icon = Icons.Outlined.Radar,
                            onClick = {
                                if (scanning) {
                                    scanJob?.cancel()
                                    scanning = false
                                } else {
                                    val cands = GoogleFrontScanner.buildCandidates(
                                        samplePerSubnet = samplePerSubnet.toIntOrNull()?.coerceIn(0, 10) ?: 2,
                                        extraIpsText = extraIps
                                    )
                                    scanTotal = cands.size
                                    scanChecked = 0
                                    scanResults = emptyList()
                                    scanning = true
                                    scanJob = scope.launch {
                                        try {
                                            GoogleFrontScanner.scan(
                                                candidates = cands,
                                                sni = scanSni.trim().ifBlank { "www.google.com" },
                                                batchSize = 3
                                            ) { done, tot, found ->
                                                scanChecked = done
                                                scanTotal = tot
                                                scanResults = found
                                            }
                                            onMessage("Found ${scanResults.size} clean IP(s)")
                                        } finally {
                                            scanning = false
                                        }
                                    }
                                }
                            }
                        )
                        if (scanning && scanTotal > 0) {
                            LinearProgressIndicator(
                                progress = { (scanChecked.toFloat() / scanTotal.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                                color = OpenBoxColors.Connected,
                                trackColor = OpenBoxColors.SurfaceElevated
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        if (scanResults.isNotEmpty()) {
                            val allGfe = scanResults.map { it.ip }
                            val chosenGfe = allGfe.filter { it in selectedGfeIps }.ifEmpty { allGfe }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(onClick = { selectedGfeIps = allGfe.toSet() }) { Text("Select All (${allGfe.size})", color = OpenBoxColors.Connected) }
                                TextButton(onClick = { selectedGfeIps = emptySet() }) { Text("Clear", color = OpenBoxColors.TextSecondary) }
                                TextButton(onClick = {
                                    clipboard.setText(AnnotatedString(chosenGfe.joinToString("\n")))
                                    onMessage("Copied ${chosenGfe.size} Google IP(s)")
                                }) {
                                    Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(14.dp), tint = OpenBoxColors.TextPrimary)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy IPs", color = OpenBoxColors.TextPrimary)
                                }
                            }
                            scanResults.forEach { res ->
                                val isGfeSel = res.ip in selectedGfeIps
                                val c = OpenBoxColors.latencyColor(res.rttMs)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isGfeSel) OpenBoxColors.ConnectedTint else OpenBoxColors.Surface)
                                        .clickable { selectedGfeIps = if (isGfeSel) selectedGfeIps - res.ip else selectedGfeIps + res.ip }
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(res.ip, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = OpenBoxColors.TextPrimary, modifier = Modifier.weight(1f))
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(c.copy(alpha = 0.14f))
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Box(Modifier.size(6.dp).clip(CircleShape).background(c))
                                            Spacer(Modifier.width(5.dp))
                                            Text("${res.rttMs} ms • ${res.httpStatus}", style = MaterialTheme.typography.labelSmall, color = c, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Button(
                                            onClick = {
                                                sk = sk.copy(googleIp = res.ip)
                                                g = g.copy(googleHost = res.ip)
                                                fl = fl.copy(targetIp = "${res.ip}:443")
                                                onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                                                onMessage("Applied ${res.ip} to all engines")
                                            },
                                            colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas)
                                        ) { Text("Apply All", style = MaterialTheme.typography.labelSmall) }
                                        TextButton(onClick = {
                                            sk = sk.copy(googleIp = res.ip)
                                            onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                                            onMessage("Applied to Skirk")
                                        }) { Text("Skirk", color = OpenBoxColors.TextPrimary) }
                                        TextButton(onClick = {
                                            g = g.copy(googleHost = res.ip)
                                            onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                                            onMessage("Applied to Goose")
                                        }) { Text("Goose", color = OpenBoxColors.TextPrimary) }
                                        TextButton(onClick = {
                                            fl = fl.copy(targetIp = "${res.ip}:443")
                                            onSave(settings.copy(skirk = sk, goose = g, flow = fl))
                                            onMessage("Applied to Flow")
                                        }) { Text("Flow", color = OpenBoxColors.TextPrimary) }
                                    }
                                }
                            }
                        } else if (!scanning) {
                            Text("No results yet. Tap Scan clean Google IPs.", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    colors: androidx.compose.material3.TextFieldColors,
    modifier: Modifier = Modifier
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            if (raw.all(Char::isDigit) && raw.length <= 7) {
                text = raw
                onValueChange(raw.toIntOrNull() ?: 0)
            }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = colors,
        modifier = modifier
    )
}
