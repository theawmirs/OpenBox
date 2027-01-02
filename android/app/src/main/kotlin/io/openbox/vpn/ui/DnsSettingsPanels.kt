package io.openbox.vpn.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Save
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import java.io.File
import java.nio.charset.StandardCharsets
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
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
import io.openbox.vpn.core.COTTENDNS_PRESETS
import io.openbox.vpn.core.CottenDnsSettings
import io.openbox.vpn.core.DnsListSource
import io.openbox.vpn.core.DnsScanConfig
import io.openbox.vpn.core.DnsScanMode
import io.openbox.vpn.core.DnsScanResult
import io.openbox.vpn.core.DnsScanTransport
import io.openbox.vpn.core.DnsScanner
import io.openbox.vpn.core.DnsttSettings
import io.openbox.vpn.core.EnginePreset
import io.openbox.vpn.core.EngineSettings
import io.openbox.vpn.core.MASTERDNS_PRESETS
import io.openbox.vpn.core.MasterDnsSettings
import io.openbox.vpn.core.NOIZDNS_PRESETS
import io.openbox.vpn.core.NoizDnsSettings
import io.openbox.vpn.core.ResolverCache
import io.openbox.vpn.core.SLIPSTREAM_PRESETS
import io.openbox.vpn.core.SOAR_PRESETS
import io.openbox.vpn.core.SlipstreamSettings
import io.openbox.vpn.core.SoarSettings
import io.openbox.vpn.core.VAYDNS_PRESETS
import io.openbox.vpn.core.VayDnsSettings
import io.openbox.vpn.ui.theme.OpenBoxColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MasterDnsPanel(
    initial: MasterDnsSettings,
    onSave: (MasterDnsSettings) -> Unit
) {
    var m by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        PresetList(MASTERDNS_PRESETS, isSelected = { p ->
            m.balancingStrategy == p.settings.balancingStrategy &&
                m.packetDuplication == p.settings.packetDuplication &&
                m.rxTxWorkers == p.settings.rxTxWorkers &&
                m.baseEncodeData == p.settings.baseEncodeData
        }) { p ->
            m = p.settings.copy(resolversText = m.resolversText, dataEncryptionMethod = m.dataEncryptionMethod)
            onSave(m)
        }
        SectionLabel("MasterDNS")
        OutlinedTextField(m.resolversText, { m = m.copy(resolversText = it) }, label = { Text("Resolvers (one per line or comma)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Enc (0-5, -1=auto)", m.dataEncryptionMethod, { m = m.copy(dataEncryptionMethod = it) }, colors, Modifier.weight(1f), allowNegative = true)
            DnsIntField("Strategy (0-9)", m.balancingStrategy, { m = m.copy(balancingStrategy = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Dup count", m.packetDuplication, { m = m.copy(packetDuplication = it) }, colors, Modifier.weight(1f))
            DnsIntField("Setup dup", m.setupDuplication, { m = m.copy(setupDuplication = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Up comp (0-3)", m.uploadCompression, { m = m.copy(uploadCompression = it) }, colors, Modifier.weight(1f))
            DnsIntField("Down comp (0-3)", m.downloadCompression, { m = m.copy(downloadCompression = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Comp min bytes", m.compressionMinSize, { m = m.copy(compressionMinSize = it) }, colors, Modifier.weight(1f))
            DnsIntField("Failover resend", m.failoverResendThreshold, { m = m.copy(failoverResendThreshold = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsDoubleField("Failover cd (s)", m.failoverCooldownSec, { m = m.copy(failoverCooldownSec = it) }, colors, Modifier.weight(1f))
            DnsDoubleField("Disable win (s)", m.autoDisableWindowSec, { m = m.copy(autoDisableWindowSec = it) }, colors, Modifier.weight(1f))
        }
        DnsToggleRow("Base-encode payload labels", m.baseEncodeData) { m = m.copy(baseEncodeData = it) }
        DnsToggleRow("Recheck inactive resolvers", m.recheckInactive) { m = m.copy(recheckInactive = it) }
        DnsToggleRow("Auto-save ranked resolvers", m.autoSaveRankedResolvers) { m = m.copy(autoSaveRankedResolvers = it) }
        DnsToggleRow("Auto-disable timeout resolvers", m.autoDisableTimeout) { m = m.copy(autoDisableTimeout = it) }
        DnsToggleRow("Expose local DNS listener", m.localDnsEnabled) { m = m.copy(localDnsEnabled = it) }
        SectionLabel("Workers, MTU, Micro-Burst & ARQ")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("RX/TX workers", m.rxTxWorkers, { m = m.copy(rxTxWorkers = it) }, colors, Modifier.weight(1f))
            DnsIntField("Proc workers", m.tunnelProcessWorkers, { m = m.copy(tunnelProcessWorkers = it) }, colors, Modifier.weight(1f))
            DnsIntField("Init racing", m.sessionInitRacingCount, { m = m.copy(sessionInitRacingCount = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Min up MTU", m.minUploadMtu, { m = m.copy(minUploadMtu = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max up MTU", m.maxUploadMtu, { m = m.copy(maxUploadMtu = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Min down MTU", m.minDownloadMtu, { m = m.copy(minDownloadMtu = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max down MTU", m.maxDownloadMtu, { m = m.copy(maxDownloadMtu = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Max active res", m.maxActiveResolvers, { m = m.copy(maxActiveResolvers = it) }, colors, Modifier.weight(1f))
            DnsDoubleField("Max burst loss", m.maxBurstLossRatio, { m = m.copy(maxBurstLossRatio = it) }, colors, Modifier.weight(1f))
            DnsIntField("ARQ window", m.arqWindowSize, { m = m.copy(arqWindowSize = it) }, colors, Modifier.weight(1f))
        }
        DnsToggleRow("Micro-burst qualification test", m.microBurstEnabled) { m = m.copy(microBurstEnabled = it) }
        SaveBar("Save MasterDNS") { onSave(m) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CottenDnsPanel(
    initial: CottenDnsSettings,
    onSave: (CottenDnsSettings) -> Unit
) {
    var c by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (WhiteDNS Presets)")
        PresetList(COTTENDNS_PRESETS, isSelected = { p ->
            c.tunnelMode == p.settings.tunnelMode &&
                c.configPreset == p.settings.configPreset &&
                c.resolverTransport == p.settings.resolverTransport &&
                c.fecDownloadEnabled == p.settings.fecDownloadEnabled &&
                c.packetDuplication == p.settings.packetDuplication
        }) { p ->
            c = p.settings.copy(
                resolversText = c.resolversText,
                standbyDomainsText = c.standbyDomainsText,
                tlsServerName = c.tlsServerName,
                tlsPin = c.tlsPin,
                discoveryCountry = c.discoveryCountry
            )
            onSave(c)
        }
        SectionLabel("CottonDNS (Legacy & CottenMax)")
        Text("Config preset", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CottenDnsSettings.PRESETS.forEach { pr ->
                FilterChip(c.configPreset == pr, { c = c.copy(configPreset = pr) }, label = { Text(pr) }, colors = dnsChipColors())
            }
        }
        Text("Tunnel mode", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CottenDnsSettings.TUNNEL_MODES.forEach { mode ->
                FilterChip(c.tunnelMode == mode, { c = c.copy(tunnelMode = mode) }, label = { Text(mode) }, colors = dnsChipColors())
            }
        }
        Text("Resolver transport", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CottenDnsSettings.TRANSPORTS.forEach { tr ->
                FilterChip(c.resolverTransport == tr, { c = c.copy(resolverTransport = tr) }, label = { Text(tr.uppercase()) }, colors = dnsChipColors())
            }
        }
        OutlinedTextField(c.resolversText, { c = c.copy(resolversText = it) }, label = { Text("Resolvers (one per line)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.queryTypesText, { c = c.copy(queryTypesText = it) }, label = { Text("Query types (e.g. TXT, NULL, CNAME)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.standbyDomainsText, { c = c.copy(standbyDomainsText = it) }, label = { Text("Standby domains (comma/newline)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("DoT port", c.dotPort, { c = c.copy(dotPort = it) }, colors, Modifier.weight(1f))
            DnsIntField("DoH port", c.dohPort, { c = c.copy(dohPort = it) }, colors, Modifier.weight(1f))
            DnsIntField("DoQ port", c.doqPort, { c = c.copy(doqPort = it) }, colors, Modifier.weight(1f))
        }
        OutlinedTextField(c.dohPath, { c = c.copy(dohPath = it) }, label = { Text("DoH path") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.tlsServerName, { c = c.copy(tlsServerName = it) }, label = { Text("TLS SNI override (optional)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.tlsPin, { c = c.copy(tlsPin = it) }, label = { Text("TLS SPKI pin (optional)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("DNS padding", c.dnsPaddingBlockSize, { c = c.copy(dnsPaddingBlockSize = it) }, colors, Modifier.weight(1f))
            DnsIntField("QNAME label", c.qnameLabelLength, { c = c.copy(qnameLabelLength = it) }, colors, Modifier.weight(1f))
            DnsIntField("Strategy (1-5)", c.balancingStrategy, { c = c.copy(balancingStrategy = it) }, colors, Modifier.weight(1f))
            DnsIntField("Dup count", c.packetDuplication, { c = c.copy(packetDuplication = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Up comp", c.uploadCompression, { c = c.copy(uploadCompression = it) }, colors, Modifier.weight(1f))
            DnsIntField("Down comp", c.downloadCompression, { c = c.copy(downloadCompression = it) }, colors, Modifier.weight(1f))
        }
        SectionLabel("CottenMax tuning")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Hold (ms)", c.cottenMaxHoldMs, { c = c.copy(cottenMaxHoldMs = it) }, colors, Modifier.weight(1f))
            DnsIntField("Safe QNAME", c.cottenMaxSafeQname, { c = c.copy(cottenMaxSafeQname = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max QNAME", c.cottenMaxMaxQname, { c = c.copy(cottenMaxMaxQname = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Max answer", c.cottenMaxMaxAnswer, { c = c.copy(cottenMaxMaxAnswer = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max inflight", c.cottenMaxMaxInflight, { c = c.copy(cottenMaxMaxInflight = it) }, colors, Modifier.weight(1f))
            DnsIntField("Path window", c.cottenMaxMaxPathWindow, { c = c.copy(cottenMaxMaxPathWindow = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Failover (ms)", c.cottenMaxFailoverMs, { c = c.copy(cottenMaxFailoverMs = it) }, colors, Modifier.weight(1f))
            DnsIntField("Idle (ms)", c.cottenMaxSessionIdleMs, { c = c.copy(cottenMaxSessionIdleMs = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("FEC data", c.fecDataShards, { c = c.copy(fecDataShards = it) }, colors, Modifier.weight(1f))
            DnsIntField("FEC parity", c.fecParityShards, { c = c.copy(fecParityShards = it) }, colors, Modifier.weight(1f))
        }
        DnsToggleRow("Download Reed-Solomon FEC", c.fecDownloadEnabled) { c = c.copy(fecDownloadEnabled = it) }
        DnsToggleRow("QNAME loss guard", c.cottenMaxQnameLossGuard) { c = c.copy(cottenMaxQnameLossGuard = it) }
        DnsToggleRow("QNAME label count jitter", c.qnameLabelJitter) { c = c.copy(qnameLabelJitter = it) }
        DnsToggleRow("Adaptive duplication", c.adaptiveDuplication) { c = c.copy(adaptiveDuplication = it) }
        DnsToggleRow("Duplicate across distinct domains", c.duplicationDistinctDomains) { c = c.copy(duplicationDistinctDomains = it) }
        DnsToggleRow("DoH3 -> DoH TLS fallback", c.http3Fallback) { c = c.copy(http3Fallback = it) }
        DnsToggleRow("Insecure TLS skip verify", c.tlsInsecureSkipVerify) { c = c.copy(tlsInsecureSkipVerify = it) }
        DnsToggleRow("Soar resolver discovery", c.discoveryEnabled) { c = c.copy(discoveryEnabled = it) }
        if (c.discoveryEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(c.discoveryCountry, { c = c.copy(discoveryCountry = it) }, label = { Text("Country (e.g. IR)") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
                DnsIntField("Sample ranges", c.discoverySampleRanges, { c = c.copy(discoverySampleRanges = it) }, colors, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DnsIntField("Want", c.discoveryWant, { c = c.copy(discoveryWant = it) }, colors, Modifier.weight(1f))
                DnsIntField("Concurrency", c.discoveryConcurrency, { c = c.copy(discoveryConcurrency = it) }, colors, Modifier.weight(1f))
                DnsIntField("Pace (ms)", c.discoveryPaceMs, { c = c.copy(discoveryPaceMs = it) }, colors, Modifier.weight(1f))
            }
            OutlinedTextField(c.discoveryNetworkId, { c = c.copy(discoveryNetworkId = it) }, label = { Text("Network label (optional)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        }
        SaveBar("Save CottonDNS") { onSave(c) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SoarPanel(
    initial: SoarSettings,
    onSave: (SoarSettings) -> Unit
) {
    var s by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        PresetList(SOAR_PRESETS, isSelected = { p ->
            s.tcpMode == p.settings.tcpMode && s.maxInflight == p.settings.maxInflight && s.discoverEnabled == p.settings.discoverEnabled
        }) { p ->
            s = p.settings.copy(resolversText = s.resolversText)
            onSave(s)
        }
        SectionLabel("Soar (Multi-Resolver)")
        OutlinedTextField(s.resolversText, { s = s.copy(resolversText = it) }, label = { Text("Resolvers (host:port, one per line)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        Text("TCP/53 mode", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SoarSettings.TCP_MODES.forEach { mode ->
                FilterChip(s.tcpMode == mode, { s = s.copy(tcpMode = mode) }, label = { Text(mode) }, colors = dnsChipColors())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Safe QNAME", s.safeQname, { s = s.copy(safeQname = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max QNAME", s.maxQname, { s = s.copy(maxQname = it) }, colors, Modifier.weight(1f))
            DnsIntField("Hold (ms)", s.holdMs, { s = s.copy(holdMs = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Max inflight", s.maxInflight, { s = s.copy(maxInflight = it) }, colors, Modifier.weight(1f))
            DnsIntField("Path window", s.maxPathWindow, { s = s.copy(maxPathWindow = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max answer", s.maxAnswer, { s = s.copy(maxAnswer = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Max streams", s.maxStreams, { s = s.copy(maxStreams = it) }, colors, Modifier.weight(1f))
            DnsIntField("Idle timeout (s)", s.sessionIdleSec, { s = s.copy(sessionIdleSec = it) }, colors, Modifier.weight(1f))
        }
        DnsToggleRow("Authenticated resolver discovery", s.discoverEnabled) { s = s.copy(discoverEnabled = it) }
        if (s.discoverEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(s.discoveryCountry, { s = s.copy(discoveryCountry = it) }, label = { Text("Country (e.g. IR)") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
                DnsIntField("Sample ranges", s.sampleRanges, { s = s.copy(sampleRanges = it) }, colors, Modifier.weight(1f))
            }
        }
        SaveBar("Save Soar") { onSave(s) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsttPanel(
    initial: DnsttSettings,
    onSave: (DnsttSettings) -> Unit
) {
    var d by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("DNSTT")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsttSettings.TRANSPORTS.forEach { tr ->
                FilterChip(d.transport == tr, { d = d.copy(transport = tr) }, label = { Text(tr.uppercase()) }, colors = dnsChipColors())
            }
        }
        OutlinedTextField(d.resolver, { d = d.copy(resolver = it) }, label = { Text("Resolvers (one per line — auto-rotate)") }, minLines = 2, maxLines = 4, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(d.utls, { d = d.copy(utls = it) }, label = { Text("uTLS fingerprint distribution (or 'none')") }, minLines = 2, maxLines = 3, colors = colors, modifier = Modifier.fillMaxWidth())
        SaveBar("Save DNSTT") { onSave(d) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NoizDnsPanel(
    initial: NoizDnsSettings,
    onSave: (NoizDnsSettings) -> Unit
) {
    var n by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        PresetList(NOIZDNS_PRESETS, isSelected = { p ->
            n.enableNoiz == p.settings.enableNoiz && n.stealth == p.settings.stealth && n.maxPayload == p.settings.maxPayload
        }) { p ->
            n = p.settings.copy(transport = n.transport, resolver = n.resolver, utls = n.utls, deviceManufacturer = n.deviceManufacturer)
            onSave(n)
        }
        SectionLabel("NoizDNS (DPI-Resistant)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsttSettings.TRANSPORTS.forEach { tr ->
                FilterChip(n.transport == tr, { n = n.copy(transport = tr) }, label = { Text(tr.uppercase()) }, colors = dnsChipColors())
            }
        }
        OutlinedTextField(n.resolver, { n = n.copy(resolver = it) }, label = { Text("Resolvers (one per line — auto-rotate)") }, minLines = 2, maxLines = 4, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(n.utls, { n = n.copy(utls = it) }, label = { Text("uTLS fingerprint distribution") }, minLines = 2, maxLines = 3, colors = colors, modifier = Modifier.fillMaxWidth())
        DnsToggleRow("Enable NoizDNS encoding (-noiz)", n.enableNoiz) { n = n.copy(enableNoiz = it) }
        DnsToggleRow("Stealth mode (-stealth, 100% CDN prefixes)", n.stealth) { n = n.copy(stealth = it) }
        DnsIntField("Max payload bytes (0 = auto)", n.maxPayload, { n = n.copy(maxPayload = it) }, colors, Modifier.fillMaxWidth())
        OutlinedTextField(n.deviceManufacturer, { n = n.copy(deviceManufacturer = it) }, label = { Text("Device OEM filter (e.g. Xiaomi)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        SaveBar("Save NoizDNS") { onSave(n) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VayDnsPanel(
    initial: VayDnsSettings,
    onSave: (VayDnsSettings) -> Unit
) {
    var v by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        PresetList(VAYDNS_PRESETS, isSelected = { p ->
            v.recordType == p.settings.recordType && v.maxQnameLen == p.settings.maxQnameLen && v.dnsttCompat == p.settings.dnsttCompat && v.udpWorkers == p.settings.udpWorkers
        }) { p ->
            v = p.settings.copy(transport = v.transport, resolver = v.resolver, utls = v.utls)
            onSave(v)
        }
        SectionLabel("VayDNS")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsttSettings.TRANSPORTS.forEach { tr ->
                FilterChip(v.transport == tr, { v = v.copy(transport = tr) }, label = { Text(tr.uppercase()) }, colors = dnsChipColors())
            }
        }
        OutlinedTextField(v.resolver, { v = v.copy(resolver = it) }, label = { Text("Resolvers (one per line — auto-rotate)") }, minLines = 2, maxLines = 4, colors = colors, modifier = Modifier.fillMaxWidth())
        Text("DNS record type", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            VayDnsSettings.RECORD_TYPES.forEach { rt ->
                FilterChip(v.recordType == rt, { v = v.copy(recordType = rt) }, label = { Text(rt.uppercase()) }, colors = dnsChipColors())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Max QNAME", v.maxQnameLen, { v = v.copy(maxQnameLen = it) }, colors, Modifier.weight(1f))
            DnsIntField("Max labels", v.maxNumLabels, { v = v.copy(maxNumLabels = it) }, colors, Modifier.weight(1f))
            DnsDoubleField("RPS (0=∞)", v.rpsLimit, { v = v.copy(rpsLimit = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(v.idleTimeout, { v = v.copy(idleTimeout = it) }, label = { Text("Idle") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
            OutlinedTextField(v.keepAlive, { v = v.copy(keepAlive = it) }, label = { Text("KeepAlive") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
            OutlinedTextField(v.udpTimeout, { v = v.copy(udpTimeout = it) }, label = { Text("UDP t/o") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(v.reconnectMin, { v = v.copy(reconnectMin = it) }, label = { Text("Reconn min") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
            OutlinedTextField(v.reconnectMax, { v = v.copy(reconnectMax = it) }, label = { Text("Reconn max") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
            OutlinedTextField(v.openStreamTimeout, { v = v.copy(openStreamTimeout = it) }, label = { Text("Stream t/o") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Max streams", v.maxStreams, { v = v.copy(maxStreams = it) }, colors, Modifier.weight(1f))
            DnsIntField("UDP workers", v.udpWorkers, { v = v.copy(udpWorkers = it) }, colors, Modifier.weight(1f))
            DnsIntField("ClientID bytes", v.clientIdSize, { v = v.copy(clientIdSize = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Queue size", v.queueSize, { v = v.copy(queueSize = it) }, colors, Modifier.weight(1f))
            DnsIntField("KCP window", v.kcpWindowSize, { v = v.copy(kcpWindowSize = it) }, colors, Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VayDnsSettings.OVERFLOW_MODES.forEach { om ->
                FilterChip(v.queueOverflow == om, { v = v.copy(queueOverflow = om) }, label = { Text("overflow: $om") }, colors = dnsChipColors())
            }
        }
        OutlinedTextField(v.utls, { v = v.copy(utls = it) }, label = { Text("uTLS fingerprint distribution") }, minLines = 2, maxLines = 3, colors = colors, modifier = Modifier.fillMaxWidth())
        DnsToggleRow("DNSTT compatibility mode", v.dnsttCompat) { v = v.copy(dnsttCompat = it) }
        DnsToggleRow("Shared UDP socket", v.udpSharedSocket) { v = v.copy(udpSharedSocket = it) }
        DnsToggleRow("Accept UDP DNS errors", v.udpAcceptErrors) { v = v.copy(udpAcceptErrors = it) }
        SaveBar("Save VayDNS") { onSave(v) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SlipstreamPanel(
    initial: SlipstreamSettings,
    onSave: (SlipstreamSettings) -> Unit
) {
    var sl by remember(initial) { mutableStateOf(initial) }
    val colors = dnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        PresetList(SLIPSTREAM_PRESETS, isSelected = { p ->
            sl.congestionControl == p.settings.congestionControl && sl.authoritativeMode == p.settings.authoritativeMode && sl.keepAliveIntervalMs == p.settings.keepAliveIntervalMs
        }) { p ->
            sl = p.settings.copy(resolversText = sl.resolversText)
            onSave(sl)
        }
        SectionLabel("Slipstream (QUIC over DNS)")
        OutlinedTextField(sl.resolversText, { sl = sl.copy(resolversText = it) }, label = { Text("Resolvers (ip:port, one per line)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        Text("Congestion control", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SlipstreamSettings.CONGESTION_CONTROLS.forEach { cc ->
                FilterChip(sl.congestionControl == cc, { sl = sl.copy(congestionControl = cc) }, label = { Text(cc.uppercase()) }, colors = dnsChipColors())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Keep-alive (ms)", sl.keepAliveIntervalMs, { sl = sl.copy(keepAliveIntervalMs = it) }, colors, Modifier.weight(1f))
            DnsIntField("Idle poll (ms)", sl.idlePollIntervalMs, { sl = sl.copy(idlePollIntervalMs = it) }, colors, Modifier.weight(1f))
        }
        DnsToggleRow("Authoritative resolver mode", sl.authoritativeMode) { sl = sl.copy(authoritativeMode = it) }
        DnsToggleRow("Enable GSO", sl.gso) { sl = sl.copy(gso = it) }
        DnsToggleRow("Debug poll logs", sl.debugPoll) { sl = sl.copy(debugPoll = it) }
        DnsToggleRow("Debug stream logs", sl.debugStreams) { sl = sl.copy(debugStreams = it) }
        SaveBar("Save Slipstream") { onSave(sl) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsScannerPanel(
    currentSettings: EngineSettings,
    onApplyResolvers: (EngineSettings, String) -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var scanJob by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }

    var listSource by remember { mutableStateOf(DnsListSource.DEFAULT) }
    var selectedCountry by remember { mutableStateOf("IR") }
    var selectedOctets by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var sampleCount by remember { mutableIntStateOf(64) }
    var defaultPoolLimit by remember { mutableIntStateOf(300) }
    var customListText by remember { mutableStateOf("") }

    var mode by remember { mutableStateOf(DnsScanMode.BLACKOUT) }
    var transport by remember { mutableStateOf(DnsScanTransport.UDP) }
    var port by remember { mutableIntStateOf(53) }
    var testDomain by remember { mutableStateOf("v.whiteit.me") }
    var timeoutMs by remember { mutableIntStateOf(1800) }
    var retries by remember { mutableIntStateOf(1) }
    var concurrency by remember { mutableIntStateOf(10) }
    var shuffle by remember { mutableStateOf(true) }
    var expandNeighbors by remember { mutableStateOf(false) }
    var minRespBytes by remember { mutableIntStateOf(0) }
    var appendMode by remember { mutableStateOf(true) }
    var networkLabel by remember { mutableStateOf("Default") }

    val context = LocalContext.current
    val cacheFile = remember(context) { File(context.filesDir, "resolver_cache.json") }
    var cacheLabels by remember { mutableStateOf(ResolverCache.labels(cacheFile)) }
    var cachedCount by remember(networkLabel, cacheLabels) { mutableIntStateOf(ResolverCache.loadNetwork(cacheFile, networkLabel).size) }

    var prismPrefilter by remember { mutableStateOf(false) }
    var prismPrefilterMs by remember { mutableIntStateOf(800) }
    var prismTimeoutMs by remember { mutableIntStateOf(2000) }
    var prismProbes by remember { mutableIntStateOf(5) }
    var prismThreshold by remember { mutableIntStateOf(3) }
    var prismMinBytes by remember { mutableIntStateOf(48) }

    var checked by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<DnsScanResult>>(emptyList()) }
    var selectedIps by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showOnlyPassed by remember { mutableStateOf(true) }

    val clipboard = LocalClipboardManager.current
    val colors = dnsFieldColors()
    val displayed = remember(results, showOnlyPassed, minRespBytes) {
        results.filter { r ->
            (!showOnlyPassed || r.passed) && (minRespBytes <= 0 || r.responseBytes >= minRespBytes)
        }
    }

    val importTxtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            val parsed = ResolverCache.parseImportTxt(raw)
            if (parsed.isEmpty()) {
                onMessage("No valid IPs or CIDRs in file")
            } else {
                listSource = DnsListSource.CUSTOM
                customListText = parsed.joinToString("\n")
                onMessage("Imported ${parsed.size} resolver(s) from TXT")
            }
        }.onFailure { onMessage("Import failed: ${it.message}") }
    }

    val exportTxtLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ipsToExport = displayed.map { it.ip }.filter { it in selectedIps }.ifEmpty { displayed.map { it.ip } }
        if (ipsToExport.isEmpty()) { onMessage("Nothing to export"); return@rememberLauncherForActivityResult }
        runCatching {
            val txt = ResolverCache.exportTxt(ipsToExport, port, includePort = (port != 53), networkLabel = networkLabel)
            context.contentResolver.openOutputStream(uri)?.use { it.write(txt.toByteArray(StandardCharsets.UTF_8)) }
            onMessage("Exported ${ipsToExport.size} resolver(s)")
        }.onFailure { onMessage("Export failed: ${it.message}") }
    }

    fun mergeList(existing: String, incoming: List<String>, format: (String) -> String): String {
        val next = incoming.map(format)
        if (!appendMode || existing.isBlank()) return next.joinToString("\n")
        val old = existing.lines().map { it.trim() }.filter { it.isNotEmpty() }
        return (next + old).distinct().joinToString("\n")
    }

    fun applySelected(ips: List<String>, target: String) {
        if (ips.isEmpty()) return
        val fmtHostPort: (String) -> String = { ip ->
            when (transport) {
                DnsScanTransport.DOH -> "https://$ip:$port/dns-query"
                else -> "$ip:$port"
            }
        }
        val updated = when (target) {
            "master" -> currentSettings.copy(masterDns = currentSettings.masterDns.copy(resolversText = mergeList(currentSettings.masterDns.resolversText, ips) { it }))
            "cotton" -> currentSettings.copy(cottenDns = currentSettings.cottenDns.copy(resolversText = mergeList(currentSettings.cottenDns.resolversText, ips) { it }))
            "soar" -> currentSettings.copy(soar = currentSettings.soar.copy(resolversText = mergeList(currentSettings.soar.resolversText, ips) { "$it:$port" }))
            "slip" -> currentSettings.copy(slipstream = currentSettings.slipstream.copy(resolversText = mergeList(currentSettings.slipstream.resolversText, ips) { "$it:$port" }))
            "dnstt" -> currentSettings.copy(dnstt = currentSettings.dnstt.copy(resolver = mergeList(currentSettings.dnstt.resolver, ips, fmtHostPort)))
            "noiz" -> currentSettings.copy(noizDns = currentSettings.noizDns.copy(resolver = mergeList(currentSettings.noizDns.resolver, ips, fmtHostPort)))
            "vay" -> currentSettings.copy(vayDns = currentSettings.vayDns.copy(resolver = mergeList(currentSettings.vayDns.resolver, ips, fmtHostPort)))
            else -> currentSettings.copy(
                masterDns = currentSettings.masterDns.copy(resolversText = mergeList(currentSettings.masterDns.resolversText, ips) { it }),
                cottenDns = currentSettings.cottenDns.copy(resolversText = mergeList(currentSettings.cottenDns.resolversText, ips) { it }),
                soar = currentSettings.soar.copy(resolversText = mergeList(currentSettings.soar.resolversText, ips) { "$it:$port" }),
                dnstt = currentSettings.dnstt.copy(resolver = mergeList(currentSettings.dnstt.resolver, ips, fmtHostPort)),
                noizDns = currentSettings.noizDns.copy(resolver = mergeList(currentSettings.noizDns.resolver, ips, fmtHostPort)),
                vayDns = currentSettings.vayDns.copy(resolver = mergeList(currentSettings.vayDns.resolver, ips, fmtHostPort)),
                slipstream = currentSettings.slipstream.copy(resolversText = mergeList(currentSettings.slipstream.resolversText, ips) { "$it:$port" })
            )
        }
        val verb = if (appendMode) "Merged" else "Applied"
        val dest = if (target == "all") "ALL 7 DNS engines" else target.uppercase()
        onApplyResolvers(updated, "$verb ${ips.size} resolver(s) to $dest")
    }

    fun startScanWith(candidates: List<String>, expand: Boolean = expandNeighbors, radius: Int = 2) {
        if (candidates.isEmpty()) {
            onMessage("No candidate IPs to scan")
            return
        }
        results = emptyList()
        selectedIps = emptySet()
        checked = 0
        total = candidates.size
        scanning = true
        val cfg = DnsScanConfig(
            mode = mode,
            transport = transport,
            port = port,
            testDomain = testDomain,
            timeoutMs = timeoutMs,
            retries = retries,
            concurrency = concurrency,
            shuffle = shuffle,
            expandNeighbors = expand,
            neighborRadius = radius,
            minResponseBytes = minRespBytes,
            prismPrefilter = prismPrefilter,
            prismPrefilterTimeoutMs = prismPrefilterMs,
            prismTimeoutMs = prismTimeoutMs,
            prismProbeCount = prismProbes,
            prismPassThreshold = prismThreshold,
            prismMinResponseBytes = prismMinBytes
        )
        scanJob = scope.launch {
            try {
                val finalList = DnsScanner.scanList(candidates, cfg) { c, t, r ->
                    checked = c
                    total = t
                    if (r.reachable) {
                        results = (results + r).sortedWith(compareByDescending<DnsScanResult> { it.score }.thenBy { it.rttMs })
                    }
                }
                results = finalList
                val passedList = finalList.filter { it.passed }
                selectedIps = passedList.map { it.ip }.toSet()
                if (passedList.isNotEmpty()) {
                    val saved = ResolverCache.saveNetwork(cacheFile, networkLabel, passedList, transport, merge = true)
                    cacheLabels = ResolverCache.labels(cacheFile)
                    cachedCount = saved
                    onMessage("Found ${passedList.size}/${finalList.size} passed • saved to '$networkLabel' ($saved total)")
                } else {
                    onMessage("DNS scan finished: 0/${finalList.size} passed")
                }
            } finally {
                scanning = false
            }
        }
    }

    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("SlipNet-style DNS Tunnel Scanner")
        Text("Scan Mode", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsScanMode.entries.forEach { m ->
                FilterChip(mode == m, { mode = m }, label = { Text(m.label) }, colors = dnsChipColors())
            }
        }
        Text("List Source", style = MaterialTheme.typography.labelMedium, color = OpenBoxColors.TextSecondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsListSource.entries.forEach { src ->
                FilterChip(listSource == src, { listSource = src }, label = { Text(src.label) }, colors = dnsChipColors())
            }
        }
        when (listSource) {
            DnsListSource.COUNTRY -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DnsScanner.COUNTRY_CIDRS.keys.forEach { cc ->
                        FilterChip(selectedCountry == cc, { selectedCountry = cc; selectedOctets = emptySet() }, label = { Text(cc) }, colors = dnsChipColors())
                    }
                }
                val octets = remember(selectedCountry) { DnsScanner.firstOctetsForCountry(selectedCountry) }
                Text("Octet filter (empty = all)", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    octets.forEach { oct ->
                        FilterChip(
                            selected = oct in selectedOctets,
                            onClick = { selectedOctets = if (oct in selectedOctets) selectedOctets - oct else selectedOctets + oct },
                            label = { Text("$oct.*") },
                            colors = dnsChipColors()
                        )
                    }
                }
                DnsIntField("Sample count", sampleCount, { sampleCount = it }, colors, Modifier.fillMaxWidth())
            }
            DnsListSource.CUSTOM -> {
                OutlinedTextField(
                    customListText,
                    { customListText = it },
                    label = { Text("IPs or CIDRs (one per line / comma)") },
                    minLines = 3,
                    maxLines = 6,
                    colors = colors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            DnsListSource.DEFAULT -> {
                val poolSize = DnsScanner.defaultResolvers().size
                Text("Built-in pool: $poolSize unique public resolvers (deduplicated).", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(100, 300, 1000, 0).forEach { lim ->
                        FilterChip(
                            selected = defaultPoolLimit == lim,
                            onClick = { defaultPoolLimit = lim },
                            label = { Text(if (lim == 0) "All ($poolSize)" else "Sample $lim") },
                            colors = dnsChipColors()
                        )
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(testDomain, { testDomain = it }, label = { Text("Test domain") }, singleLine = true, colors = colors, modifier = Modifier.weight(1.6f))
            DnsIntField("Port", port, { port = it }, colors, Modifier.weight(0.7f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DnsIntField("Timeout ms", timeoutMs, { timeoutMs = it }, colors, Modifier.weight(1f))
            DnsIntField("Retries (0-3)", retries, { retries = it.coerceIn(0, 3) }, colors, Modifier.weight(0.9f))
            DnsIntField("Concurrency", concurrency, { concurrency = it }, colors, Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsScanTransport.entries.forEach { tr ->
                FilterChip(
                    selected = transport == tr,
                    onClick = { transport = tr; port = tr.defaultPort },
                    label = { Text(tr.label) },
                    colors = dnsChipColors()
                )
            }
        }
        Text("Min DNS response bytes (filters empty NOERROR)", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 48, 64, 100, 150).forEach { b ->
                FilterChip(
                    selected = minRespBytes == b,
                    onClick = { minRespBytes = b },
                    label = { Text(if (b == 0) "Any" else "≥${b}B") },
                    colors = dnsChipColors()
                )
            }
        }
        SectionLabel("Saved cache by network / operator")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            cacheLabels.forEach { lbl ->
                FilterChip(
                    selected = networkLabel == lbl,
                    onClick = { networkLabel = lbl },
                    label = { Text(lbl) },
                    colors = dnsChipColors()
                )
            }
        }
        OutlinedTextField(networkLabel, { networkLabel = it }, label = { Text("Network label (auto-saves clean IPs)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = {
                val cached = ResolverCache.loadNetwork(cacheFile, networkLabel)
                results = cached
                selectedIps = cached.filter { it.passed }.map { it.ip }.toSet()
                onMessage("Loaded ${cached.size} cached resolver(s) from '$networkLabel'")
            }) { Text("Load saved ($cachedCount)", color = OpenBoxColors.Connected) }
            TextButton(onClick = {
                val cachedIps = ResolverCache.loadNetwork(cacheFile, networkLabel).map { it.ip }
                if (cachedIps.isEmpty()) onMessage("No saved IPs for '$networkLabel'")
                else startScanWith(cachedIps, expand = false)
            }) { Text("Re-verify saved", color = OpenBoxColors.TextPrimary) }
            TextButton(onClick = { importTxtLauncher.launch(arrayOf("text/*", "*/*")) }) { Text("Import .txt", color = OpenBoxColors.TextPrimary) }
            TextButton(onClick = { exportTxtLauncher.launch("openbox-resolvers-$networkLabel.txt") }) { Text("Export .txt", color = OpenBoxColors.TextPrimary) }
            if (cachedCount > 0) {
                TextButton(onClick = {
                    ResolverCache.deleteNetwork(cacheFile, networkLabel)
                    cacheLabels = ResolverCache.labels(cacheFile)
                    cachedCount = 0
                    onMessage("Cleared cache for '$networkLabel'")
                }) { Text("Delete cache", color = OpenBoxColors.Error) }
            }
        }
        DnsToggleRow("Shuffle candidate order", shuffle) { shuffle = it }
        DnsToggleRow("Expand /24 neighbor IPs (±2)", expandNeighbors) { expandNeighbors = it }

        if (mode == DnsScanMode.PRISM) {
            SectionLabel("Prism Verification Options")
            DnsToggleRow("Enable prefilter", prismPrefilter) { prismPrefilter = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DnsIntField("Prefilter ms", prismPrefilterMs, { prismPrefilterMs = it }, colors, Modifier.weight(1f))
                DnsIntField("Prism ms", prismTimeoutMs, { prismTimeoutMs = it }, colors, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DnsIntField("Probes", prismProbes, { prismProbes = it }, colors, Modifier.weight(1f))
                DnsIntField("Pass min", prismThreshold, { prismThreshold = it }, colors, Modifier.weight(1f))
                DnsIntField("Min bytes", prismMinBytes, { prismMinBytes = it }, colors, Modifier.weight(1f))
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    if (scanning) {
                        scanJob?.cancel()
                        scanning = false
                        return@Button
                    }
                    val candidates = when (listSource) {
                        DnsListSource.DEFAULT -> {
                            val pool = DnsScanner.defaultResolvers()
                            val ordered = if (shuffle) pool.shuffled() else pool
                            if (defaultPoolLimit > 0) ordered.take(defaultPoolLimit) else ordered
                        }
                        DnsListSource.COUNTRY -> DnsScanner.generateFromCidrs(
                            DnsScanner.COUNTRY_CIDRS[selectedCountry].orEmpty(),
                            sampleCount,
                            selectedOctets,
                            shuffle
                        )
                        DnsListSource.CUSTOM -> DnsScanner.parseResolverList(customListText)
                    }
                    startScanWith(candidates)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (scanning) OpenBoxColors.Error else OpenBoxColors.Connected,
                    contentColor = OpenBoxColors.Canvas
                ),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Outlined.Radar, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (scanning) "Stop ($checked/$total)" else "Start DNS Scan")
            }
        }

        if (scanning && total > 0) {
            LinearProgressIndicator(
                progress = { (checked.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = OpenBoxColors.Connected,
                trackColor = OpenBoxColors.SurfaceElevated
            )
        }

        if (results.isNotEmpty()) {
            val allVisibleIps = displayed.map { it.ip }
            val chosen = allVisibleIps.filter { it in selectedIps }.ifEmpty { selectedIps.toList() }
            val copyTarget = chosen.ifEmpty { allVisibleIps }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(showOnlyPassed, { showOnlyPassed = !showOnlyPassed }, label = { Text("Passed (${results.count { it.passed }})") }, colors = dnsChipColors())
                FilterChip(appendMode, { appendMode = !appendMode }, label = { Text(if (appendMode) "Append mode" else "Replace mode") }, colors = dnsChipColors())
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TextButton(onClick = {
                    selectedIps = allVisibleIps.toSet()
                }) { Text("Select All (${allVisibleIps.size})", color = OpenBoxColors.Connected) }
                TextButton(onClick = {
                    selectedIps = displayed.filter { it.passed }.take(10).map { it.ip }.toSet()
                }) { Text("Top 10", color = OpenBoxColors.TextPrimary) }
                TextButton(onClick = { selectedIps = emptySet() }) { Text("Clear", color = OpenBoxColors.TextSecondary) }
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(copyTarget.joinToString("\n")))
                    onMessage("Copied ${copyTarget.size} IP(s)")
                }) {
                    Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(14.dp), tint = OpenBoxColors.TextPrimary)
                    Spacer(Modifier.width(4.dp))
                    Text("Copy IPs", color = OpenBoxColors.TextPrimary)
                }
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(copyTarget.joinToString("\n") { "$it:$port" }))
                    onMessage("Copied ${copyTarget.size} IP:port")
                }) { Text("Copy :$port", color = OpenBoxColors.TextPrimary) }
                if (!scanning && copyTarget.isNotEmpty()) {
                    TextButton(onClick = {
                        val seeds = copyTarget.take(25)
                        startScanWith(seeds, expand = true, radius = 5)
                        onMessage("Scanning ±5 neighbors around ${seeds.size} IP(s)…")
                    }) { Text("Scan ±5", color = OpenBoxColors.Connected) }
                }
            }

            if (chosen.isNotEmpty()) {
                Button(
                    onClick = { applySelected(chosen, "all") },
                    colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${if (appendMode) "Append" else "Apply"} ${chosen.size} selected to ALL 7 DNS engines")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton({ applySelected(chosen, "master") }) { Text("→ Master") }
                    TextButton({ applySelected(chosen, "cotton") }) { Text("→ Cotton") }
                    TextButton({ applySelected(chosen, "soar") }) { Text("→ Soar") }
                    TextButton({ applySelected(chosen, "slip") }) { Text("→ Slip") }
                    TextButton({ applySelected(chosen, "dnstt") }) { Text("→ DNSTT") }
                    TextButton({ applySelected(chosen, "noiz") }) { Text("→ Noiz") }
                    TextButton({ applySelected(chosen, "vay") }) { Text("→ Vay") }
                }
            }
            displayed.take(300).forEach { r ->
                val isSel = r.ip in selectedIps
                val badgeColor = if (r.passed) OpenBoxColors.Connected else if (r.reachable) androidx.compose.ui.graphics.Color(0xFFF59E0B) else OpenBoxColors.Error
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSel) OpenBoxColors.ConnectedTint else OpenBoxColors.Surface)
                        .clickable { selectedIps = if (isSel) selectedIps - r.ip else selectedIps + r.ip }
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = isSel, onCheckedChange = { on -> selectedIps = if (on) selectedIps + r.ip else selectedIps - r.ip })
                        Column(Modifier.weight(1f)) {
                            Text("${r.ip}:${r.port}", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = OpenBoxColors.TextPrimary)
                            Text(r.note.ifBlank { if (r.reachable) "OK" else "Timeout" }, style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextSecondary)
                        }
                        Row(Modifier.clip(RoundedCornerShape(99.dp)).background(badgeColor.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(6.dp).clip(CircleShape).background(badgeColor))
                            Spacer(Modifier.width(5.dp))
                            Text(if (r.rttMs < 0) "—" else "${r.rttMs}ms • ${r.score}", style = MaterialTheme.typography.labelSmall, color = badgeColor, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (r.passed) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton({ onApplyResolvers(currentSettings.copy(masterDns = currentSettings.masterDns.copy(resolversText = r.ip)), "Applied to MasterDNS") }) { Text("Master") }
                            TextButton({ onApplyResolvers(currentSettings.copy(cottenDns = currentSettings.cottenDns.copy(resolversText = r.ip)), "Applied to CottonDNS") }) { Text("Cotton") }
                            TextButton({ onApplyResolvers(currentSettings.copy(soar = currentSettings.soar.copy(resolversText = "${r.ip}:${r.port}")), "Applied to Soar") }) { Text("Soar") }
                            TextButton({ onApplyResolvers(currentSettings.copy(dnstt = currentSettings.dnstt.copy(resolver = "${r.ip}:${r.port}")), "Applied to DNSTT") }) { Text("DNSTT") }
                            TextButton({ onApplyResolvers(currentSettings.copy(noizDns = currentSettings.noizDns.copy(resolver = "${r.ip}:${r.port}")), "Applied to NoizDNS") }) { Text("Noiz") }
                            TextButton({ onApplyResolvers(currentSettings.copy(vayDns = currentSettings.vayDns.copy(resolver = "${r.ip}:${r.port}")), "Applied to VayDNS") }) { Text("Vay") }
                            TextButton({ onApplyResolvers(currentSettings.copy(slipstream = currentSettings.slipstream.copy(resolversText = "${r.ip}:${r.port}")), "Applied to Slipstream") }) { Text("Slip") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> PresetList(
    presets: List<EnginePreset<T>>,
    isSelected: (EnginePreset<T>) -> Boolean,
    onSelect: (EnginePreset<T>) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { preset ->
            val match = isSelected(preset)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (match) OpenBoxColors.ConnectedTint else OpenBoxColors.Surface)
                    .clickable { onSelect(preset) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(preset.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (match) OpenBoxColors.Connected else OpenBoxColors.TextPrimary)
                    Text(preset.description, style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.TextSecondary)
                }
                if (match) Text("Active", style = MaterialTheme.typography.labelSmall, color = OpenBoxColors.Connected, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun dnsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = OpenBoxColors.Connected,
    unfocusedBorderColor = OpenBoxColors.Hairline,
    focusedTextColor = OpenBoxColors.TextPrimary,
    unfocusedTextColor = OpenBoxColors.TextPrimary,
    focusedLabelColor = OpenBoxColors.Connected,
    unfocusedLabelColor = OpenBoxColors.TextSecondary,
    cursorColor = OpenBoxColors.Connected
)

@Composable
private fun dnsChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = OpenBoxColors.ConnectedTint,
    selectedLabelColor = OpenBoxColors.Connected
)

@Composable
private fun DnsToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OpenBoxColors.TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SaveBar(text: String, onClick: () -> Unit) {
    Spacer(Modifier.height(4.dp))
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas),
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Outlined.Save, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun DnsIntField(
    label: String,
    value: Int,
    onValueChange: (Int) -> Unit,
    colors: androidx.compose.material3.TextFieldColors,
    modifier: Modifier = Modifier,
    allowNegative: Boolean = false
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val ok = if (allowNegative) raw.matches(Regex("-?\\d{0,7}")) else raw.all(Char::isDigit) && raw.length <= 7
            if (ok) {
                text = raw
                raw.toIntOrNull()?.let(onValueChange)
            }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = colors,
        modifier = modifier
    )
}

@Composable
private fun DnsDoubleField(
    label: String,
    value: Double,
    onValueChange: (Double) -> Unit,
    colors: androidx.compose.material3.TextFieldColors,
    modifier: Modifier = Modifier
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            if (raw.matches(Regex("\\d*\\.?\\d{0,3}"))) {
                text = raw
                raw.toDoubleOrNull()?.let(onValueChange)
            }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        colors = colors,
        modifier = modifier
    )
}
