package io.openbox.desktop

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Save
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
import io.openbox.vpn.core.SLIPSTREAM_PRESETS
import io.openbox.vpn.core.SOAR_PRESETS
import io.openbox.vpn.core.SlipstreamSettings
import io.openbox.vpn.core.SoarSettings
import io.openbox.vpn.core.VAYDNS_PRESETS
import io.openbox.vpn.core.VayDnsSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun DesktopMasterDnsPanel(initial: MasterDnsSettings, onSave: (MasterDnsSettings) -> Unit) {
    var m by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        DPresetList(MASTERDNS_PRESETS, isSelected = { p ->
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
            DDnsIntField("Enc (0-5, -1=auto)", m.dataEncryptionMethod, { m = m.copy(dataEncryptionMethod = it) }, colors, Modifier.weight(1f), allowNegative = true)
            DDnsIntField("Strategy (0-9)", m.balancingStrategy, { m = m.copy(balancingStrategy = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Dup count", m.packetDuplication, { m = m.copy(packetDuplication = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Setup dup", m.setupDuplication, { m = m.copy(setupDuplication = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Up comp (0-3)", m.uploadCompression, { m = m.copy(uploadCompression = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Down comp (0-3)", m.downloadCompression, { m = m.copy(downloadCompression = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Comp min bytes", m.compressionMinSize, { m = m.copy(compressionMinSize = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Failover resend", m.failoverResendThreshold, { m = m.copy(failoverResendThreshold = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsDoubleField("Failover cd (s)", m.failoverCooldownSec, { m = m.copy(failoverCooldownSec = it) }, colors, Modifier.weight(1f))
            DDnsDoubleField("Disable win (s)", m.autoDisableWindowSec, { m = m.copy(autoDisableWindowSec = it) }, colors, Modifier.weight(1f))
        }
        DDnsToggleRow("Base-encode payload labels", m.baseEncodeData) { m = m.copy(baseEncodeData = it) }
        DDnsToggleRow("Recheck inactive resolvers", m.recheckInactive) { m = m.copy(recheckInactive = it) }
        DDnsToggleRow("Auto-save ranked resolvers", m.autoSaveRankedResolvers) { m = m.copy(autoSaveRankedResolvers = it) }
        DDnsToggleRow("Auto-disable timeout resolvers", m.autoDisableTimeout) { m = m.copy(autoDisableTimeout = it) }
        DDnsToggleRow("Expose local DNS listener", m.localDnsEnabled) { m = m.copy(localDnsEnabled = it) }
        SectionLabel("Workers, MTU, Micro-Burst & ARQ")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("RX/TX workers", m.rxTxWorkers, { m = m.copy(rxTxWorkers = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Proc workers", m.tunnelProcessWorkers, { m = m.copy(tunnelProcessWorkers = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Init racing", m.sessionInitRacingCount, { m = m.copy(sessionInitRacingCount = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Min up MTU", m.minUploadMtu, { m = m.copy(minUploadMtu = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Max up MTU", m.maxUploadMtu, { m = m.copy(maxUploadMtu = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Min down MTU", m.minDownloadMtu, { m = m.copy(minDownloadMtu = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Max down MTU", m.maxDownloadMtu, { m = m.copy(maxDownloadMtu = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Max active res", m.maxActiveResolvers, { m = m.copy(maxActiveResolvers = it) }, colors, Modifier.weight(1f))
            DDnsDoubleField("Burst loss", m.maxBurstLossRatio, { m = m.copy(maxBurstLossRatio = it) }, colors, Modifier.weight(1f))
            DDnsIntField("ARQ win", m.arqWindowSize, { m = m.copy(arqWindowSize = it) }, colors, Modifier.weight(1f))
        }
        DDnsToggleRow("Micro-burst qualification test", m.microBurstEnabled) { m = m.copy(microBurstEnabled = it) }
        DSaveBar("Save MasterDNS") { onSave(m) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopCottenDnsPanel(initial: CottenDnsSettings, onSave: (CottenDnsSettings) -> Unit) {
    var c by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (WhiteDNS Presets)")
        DPresetList(COTTENDNS_PRESETS, isSelected = { p ->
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
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CottenDnsSettings.PRESETS.forEach { pr ->
                FilterChip(c.configPreset == pr, { c = c.copy(configPreset = pr) }, label = { Text(pr) }, colors = dDnsChipColors())
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CottenDnsSettings.TUNNEL_MODES.forEach { mode ->
                FilterChip(c.tunnelMode == mode, { c = c.copy(tunnelMode = mode) }, label = { Text(mode) }, colors = dDnsChipColors())
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CottenDnsSettings.TRANSPORTS.forEach { tr ->
                FilterChip(c.resolverTransport == tr, { c = c.copy(resolverTransport = tr) }, label = { Text(tr.uppercase()) }, colors = dDnsChipColors())
            }
        }
        OutlinedTextField(c.resolversText, { c = c.copy(resolversText = it) }, label = { Text("Resolvers (one per line)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.queryTypesText, { c = c.copy(queryTypesText = it) }, label = { Text("Query types (e.g. TXT, NULL, CNAME)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.standbyDomainsText, { c = c.copy(standbyDomainsText = it) }, label = { Text("Standby domains") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("DoT port", c.dotPort, { c = c.copy(dotPort = it) }, colors, Modifier.weight(1f))
            DDnsIntField("DoH port", c.dohPort, { c = c.copy(dohPort = it) }, colors, Modifier.weight(1f))
            DDnsIntField("DoQ port", c.doqPort, { c = c.copy(doqPort = it) }, colors, Modifier.weight(1f))
        }
        OutlinedTextField(c.dohPath, { c = c.copy(dohPath = it) }, label = { Text("DoH path") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.tlsServerName, { c = c.copy(tlsServerName = it) }, label = { Text("TLS SNI override") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(c.tlsPin, { c = c.copy(tlsPin = it) }, label = { Text("TLS SPKI pin (optional)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Padding", c.dnsPaddingBlockSize, { c = c.copy(dnsPaddingBlockSize = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Label", c.qnameLabelLength, { c = c.copy(qnameLabelLength = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Strategy (1-5)", c.balancingStrategy, { c = c.copy(balancingStrategy = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Dup", c.packetDuplication, { c = c.copy(packetDuplication = it) }, colors, Modifier.weight(1f))
        }
        SectionLabel("CottenMax tuning")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Hold (ms)", c.cottenMaxHoldMs, { c = c.copy(cottenMaxHoldMs = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Safe QNAME", c.cottenMaxSafeQname, { c = c.copy(cottenMaxSafeQname = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Max QNAME", c.cottenMaxMaxQname, { c = c.copy(cottenMaxMaxQname = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Max answer", c.cottenMaxMaxAnswer, { c = c.copy(cottenMaxMaxAnswer = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Inflight", c.cottenMaxMaxInflight, { c = c.copy(cottenMaxMaxInflight = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Window", c.cottenMaxMaxPathWindow, { c = c.copy(cottenMaxMaxPathWindow = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Failover (ms)", c.cottenMaxFailoverMs, { c = c.copy(cottenMaxFailoverMs = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Idle (ms)", c.cottenMaxSessionIdleMs, { c = c.copy(cottenMaxSessionIdleMs = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("FEC data", c.fecDataShards, { c = c.copy(fecDataShards = it) }, colors, Modifier.weight(1f))
            DDnsIntField("FEC parity", c.fecParityShards, { c = c.copy(fecParityShards = it) }, colors, Modifier.weight(1f))
        }
        DDnsToggleRow("Download Reed-Solomon FEC", c.fecDownloadEnabled) { c = c.copy(fecDownloadEnabled = it) }
        DDnsToggleRow("QNAME loss guard", c.cottenMaxQnameLossGuard) { c = c.copy(cottenMaxQnameLossGuard = it) }
        DDnsToggleRow("QNAME label count jitter", c.qnameLabelJitter) { c = c.copy(qnameLabelJitter = it) }
        DDnsToggleRow("Adaptive duplication", c.adaptiveDuplication) { c = c.copy(adaptiveDuplication = it) }
        DDnsToggleRow("Duplicate across distinct domains", c.duplicationDistinctDomains) { c = c.copy(duplicationDistinctDomains = it) }
        DDnsToggleRow("DoH3 -> DoH TLS fallback", c.http3Fallback) { c = c.copy(http3Fallback = it) }
        DDnsToggleRow("Insecure TLS skip verify", c.tlsInsecureSkipVerify) { c = c.copy(tlsInsecureSkipVerify = it) }
        DDnsToggleRow("Soar resolver discovery", c.discoveryEnabled) { c = c.copy(discoveryEnabled = it) }
        if (c.discoveryEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(c.discoveryCountry, { c = c.copy(discoveryCountry = it) }, label = { Text("Country") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
                DDnsIntField("Sample ranges", c.discoverySampleRanges, { c = c.copy(discoverySampleRanges = it) }, colors, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DDnsIntField("Want", c.discoveryWant, { c = c.copy(discoveryWant = it) }, colors, Modifier.weight(1f))
                DDnsIntField("Concurrency", c.discoveryConcurrency, { c = c.copy(discoveryConcurrency = it) }, colors, Modifier.weight(1f))
                DDnsIntField("Pace (ms)", c.discoveryPaceMs, { c = c.copy(discoveryPaceMs = it) }, colors, Modifier.weight(1f))
            }
            OutlinedTextField(c.discoveryNetworkId, { c = c.copy(discoveryNetworkId = it) }, label = { Text("Network label (optional)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        }
        DSaveBar("Save CottonDNS") { onSave(c) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopSoarPanel(initial: SoarSettings, onSave: (SoarSettings) -> Unit) {
    var s by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        DPresetList(SOAR_PRESETS, isSelected = { p ->
            s.tcpMode == p.settings.tcpMode && s.maxInflight == p.settings.maxInflight && s.discoverEnabled == p.settings.discoverEnabled
        }) { p ->
            s = p.settings.copy(resolversText = s.resolversText)
            onSave(s)
        }
        SectionLabel("Soar (Multi-Resolver)")
        OutlinedTextField(s.resolversText, { s = s.copy(resolversText = it) }, label = { Text("Resolvers (host:port, one per line)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SoarSettings.TCP_MODES.forEach { mode ->
                FilterChip(s.tcpMode == mode, { s = s.copy(tcpMode = mode) }, label = { Text(mode) }, colors = dDnsChipColors())
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Safe QNAME", s.safeQname, { s = s.copy(safeQname = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Max QNAME", s.maxQname, { s = s.copy(maxQname = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Hold (ms)", s.holdMs, { s = s.copy(holdMs = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Inflight", s.maxInflight, { s = s.copy(maxInflight = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Path win", s.maxPathWindow, { s = s.copy(maxPathWindow = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Max answer", s.maxAnswer, { s = s.copy(maxAnswer = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Max streams", s.maxStreams, { s = s.copy(maxStreams = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Idle (s)", s.sessionIdleSec, { s = s.copy(sessionIdleSec = it) }, colors, Modifier.weight(1f))
        }
        DDnsToggleRow("Authenticated resolver discovery", s.discoverEnabled) { s = s.copy(discoverEnabled = it) }
        if (s.discoverEnabled) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(s.discoveryCountry, { s = s.copy(discoveryCountry = it) }, label = { Text("Country") }, singleLine = true, colors = colors, modifier = Modifier.weight(1f))
                DDnsIntField("Sample ranges", s.sampleRanges, { s = s.copy(sampleRanges = it) }, colors, Modifier.weight(1f))
            }
        }
        DSaveBar("Save Soar") { onSave(s) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopDnsttPanel(initial: DnsttSettings, onSave: (DnsttSettings) -> Unit) {
    var d by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("DNSTT")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsttSettings.TRANSPORTS.forEach { tr -> FilterChip(d.transport == tr, { d = d.copy(transport = tr) }, label = { Text(tr.uppercase()) }, colors = dDnsChipColors()) }
        }
        OutlinedTextField(d.resolver, { d = d.copy(resolver = it) }, label = { Text("Resolver (ip:port or DoH URL)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(d.utls, { d = d.copy(utls = it) }, label = { Text("uTLS fingerprint distribution (or 'none')") }, minLines = 2, maxLines = 3, colors = colors, modifier = Modifier.fillMaxWidth())
        DSaveBar("Save DNSTT") { onSave(d) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopNoizDnsPanel(initial: NoizDnsSettings, onSave: (NoizDnsSettings) -> Unit) {
    var n by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        DPresetList(NOIZDNS_PRESETS, isSelected = { p ->
            n.enableNoiz == p.settings.enableNoiz && n.stealth == p.settings.stealth && n.maxPayload == p.settings.maxPayload
        }) { p ->
            n = p.settings.copy(transport = n.transport, resolver = n.resolver, utls = n.utls, deviceManufacturer = n.deviceManufacturer)
            onSave(n)
        }
        SectionLabel("NoizDNS (DPI-Resistant)")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsttSettings.TRANSPORTS.forEach { tr -> FilterChip(n.transport == tr, { n = n.copy(transport = tr) }, label = { Text(tr.uppercase()) }, colors = dDnsChipColors()) }
        }
        OutlinedTextField(n.resolver, { n = n.copy(resolver = it) }, label = { Text("Resolver (ip:port or DoH URL)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(n.utls, { n = n.copy(utls = it) }, label = { Text("uTLS fingerprint distribution") }, minLines = 2, maxLines = 3, colors = colors, modifier = Modifier.fillMaxWidth())
        DDnsToggleRow("Enable NoizDNS encoding (-noiz)", n.enableNoiz) { n = n.copy(enableNoiz = it) }
        DDnsToggleRow("Stealth mode (-stealth)", n.stealth) { n = n.copy(stealth = it) }
        DDnsIntField("Max payload bytes (0 = auto)", n.maxPayload, { n = n.copy(maxPayload = it) }, colors, Modifier.fillMaxWidth())
        OutlinedTextField(n.deviceManufacturer, { n = n.copy(deviceManufacturer = it) }, label = { Text("Device OEM filter") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        DSaveBar("Save NoizDNS") { onSave(n) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopVayDnsPanel(initial: VayDnsSettings, onSave: (VayDnsSettings) -> Unit) {
    var v by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        DPresetList(VAYDNS_PRESETS, isSelected = { p ->
            v.recordType == p.settings.recordType && v.maxQnameLen == p.settings.maxQnameLen && v.dnsttCompat == p.settings.dnsttCompat && v.udpWorkers == p.settings.udpWorkers
        }) { p ->
            v = p.settings.copy(transport = v.transport, resolver = v.resolver, utls = v.utls)
            onSave(v)
        }
        SectionLabel("VayDNS")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsttSettings.TRANSPORTS.forEach { tr -> FilterChip(v.transport == tr, { v = v.copy(transport = tr) }, label = { Text(tr.uppercase()) }, colors = dDnsChipColors()) }
        }
        OutlinedTextField(v.resolver, { v = v.copy(resolver = it) }, label = { Text("Resolver (ip:port or DoH URL)") }, singleLine = true, colors = colors, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            VayDnsSettings.RECORD_TYPES.forEach { rt -> FilterChip(v.recordType == rt, { v = v.copy(recordType = rt) }, label = { Text(rt.uppercase()) }, colors = dDnsChipColors()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Max QNAME", v.maxQnameLen, { v = v.copy(maxQnameLen = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Max labels", v.maxNumLabels, { v = v.copy(maxNumLabels = it) }, colors, Modifier.weight(1f))
            DDnsDoubleField("RPS (0=∞)", v.rpsLimit, { v = v.copy(rpsLimit = it) }, colors, Modifier.weight(1f))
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
            DDnsIntField("Max streams", v.maxStreams, { v = v.copy(maxStreams = it) }, colors, Modifier.weight(1f))
            DDnsIntField("UDP workers", v.udpWorkers, { v = v.copy(udpWorkers = it) }, colors, Modifier.weight(1f))
            DDnsIntField("ClientID", v.clientIdSize, { v = v.copy(clientIdSize = it) }, colors, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Queue size", v.queueSize, { v = v.copy(queueSize = it) }, colors, Modifier.weight(1f))
            DDnsIntField("KCP window", v.kcpWindowSize, { v = v.copy(kcpWindowSize = it) }, colors, Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            VayDnsSettings.OVERFLOW_MODES.forEach { om -> FilterChip(v.queueOverflow == om, { v = v.copy(queueOverflow = om) }, label = { Text("overflow: $om") }, colors = dDnsChipColors()) }
        }
        OutlinedTextField(v.utls, { v = v.copy(utls = it) }, label = { Text("uTLS fingerprint distribution") }, minLines = 2, maxLines = 3, colors = colors, modifier = Modifier.fillMaxWidth())
        DDnsToggleRow("DNSTT compatibility mode", v.dnsttCompat) { v = v.copy(dnsttCompat = it) }
        DDnsToggleRow("Shared UDP socket", v.udpSharedSocket) { v = v.copy(udpSharedSocket = it) }
        DDnsToggleRow("Accept UDP DNS errors", v.udpAcceptErrors) { v = v.copy(udpAcceptErrors = it) }
        DSaveBar("Save VayDNS") { onSave(v) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopSlipstreamPanel(initial: SlipstreamSettings, onSave: (SlipstreamSettings) -> Unit) {
    var sl by remember(initial) { mutableStateOf(initial) }
    val colors = dDnsFieldColors()
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("Templates (Presets)")
        DPresetList(SLIPSTREAM_PRESETS, isSelected = { p ->
            sl.congestionControl == p.settings.congestionControl && sl.authoritativeMode == p.settings.authoritativeMode && sl.keepAliveIntervalMs == p.settings.keepAliveIntervalMs
        }) { p ->
            sl = p.settings.copy(resolversText = sl.resolversText)
            onSave(sl)
        }
        SectionLabel("Slipstream (QUIC over DNS)")
        OutlinedTextField(sl.resolversText, { sl = sl.copy(resolversText = it) }, label = { Text("Resolvers (ip:port, one per line)") }, minLines = 2, maxLines = 5, colors = colors, modifier = Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SlipstreamSettings.CONGESTION_CONTROLS.forEach { cc -> FilterChip(sl.congestionControl == cc, { sl = sl.copy(congestionControl = cc) }, label = { Text(cc.uppercase()) }, colors = dDnsChipColors()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Keep-alive (ms)", sl.keepAliveIntervalMs, { sl = sl.copy(keepAliveIntervalMs = it) }, colors, Modifier.weight(1f))
            DDnsIntField("Idle poll (ms)", sl.idlePollIntervalMs, { sl = sl.copy(idlePollIntervalMs = it) }, colors, Modifier.weight(1f))
        }
        DDnsToggleRow("Authoritative resolver mode", sl.authoritativeMode) { sl = sl.copy(authoritativeMode = it) }
        DDnsToggleRow("Enable GSO", sl.gso) { sl = sl.copy(gso = it) }
        DDnsToggleRow("Debug poll logs", sl.debugPoll) { sl = sl.copy(debugPoll = it) }
        DDnsToggleRow("Debug stream logs", sl.debugStreams) { sl = sl.copy(debugStreams = it) }
        DSaveBar("Save Slipstream") { onSave(sl) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopDnsScannerPanel(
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
    var customListText by remember { mutableStateOf("") }

    var mode by remember { mutableStateOf(DnsScanMode.FULL) }
    var transport by remember { mutableStateOf(DnsScanTransport.UDP) }
    var port by remember { mutableIntStateOf(53) }
    var testDomain by remember { mutableStateOf("v.whiteit.me") }
    var timeoutMs by remember { mutableIntStateOf(1500) }
    var concurrency by remember { mutableIntStateOf(8) }
    var shuffle by remember { mutableStateOf(true) }
    var expandNeighbors by remember { mutableStateOf(false) }

    var prismPrefilter by remember { mutableStateOf(true) }
    var prismPrefilterMs by remember { mutableIntStateOf(800) }
    var prismTimeoutMs by remember { mutableIntStateOf(1800) }
    var prismProbes by remember { mutableIntStateOf(5) }
    var prismThreshold by remember { mutableIntStateOf(4) }
    var prismMinBytes by remember { mutableIntStateOf(64) }

    var checked by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<DnsScanResult>>(emptyList()) }
    var selectedIps by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showOnlyPassed by remember { mutableStateOf(true) }

    val colors = dDnsFieldColors()
    val displayed = remember(results, showOnlyPassed) { if (showOnlyPassed) results.filter { it.passed } else results }

    fun applySelectedToAll(ips: List<String>) {
        if (ips.isEmpty()) return
        val lines = ips.joinToString("\n")
        val withPorts = ips.joinToString("\n") { "$it:$port" }
        val first = "${ips.first()}:$port"
        onApplyResolvers(
            currentSettings.copy(
                masterDns = currentSettings.masterDns.copy(resolversText = lines),
                cottenDns = currentSettings.cottenDns.copy(resolversText = lines),
                soar = currentSettings.soar.copy(resolversText = withPorts),
                dnstt = currentSettings.dnstt.copy(resolver = first),
                noizDns = currentSettings.noizDns.copy(resolver = first),
                vayDns = currentSettings.vayDns.copy(resolver = first),
                slipstream = currentSettings.slipstream.copy(resolversText = withPorts)
            ),
            "Applied ${ips.size} resolver(s) to all 7 DNS engines"
        )
    }

    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionLabel("SlipNet-style DNS Tunnel Scanner")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsScanMode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, label = { Text(m.label) }, colors = dDnsChipColors()) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsListSource.entries.forEach { src -> FilterChip(listSource == src, { listSource = src }, label = { Text(src.label) }, colors = dDnsChipColors()) }
        }
        when (listSource) {
            DnsListSource.COUNTRY -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DnsScanner.COUNTRY_CIDRS.keys.forEach { cc -> FilterChip(selectedCountry == cc, { selectedCountry = cc; selectedOctets = emptySet() }, label = { Text(cc) }, colors = dDnsChipColors()) }
                }
                val octets = remember(selectedCountry) { DnsScanner.firstOctetsForCountry(selectedCountry) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    octets.forEach { oct ->
                        FilterChip(oct in selectedOctets, { selectedOctets = if (oct in selectedOctets) selectedOctets - oct else selectedOctets + oct }, label = { Text("$oct.*") }, colors = dDnsChipColors())
                    }
                }
                DDnsIntField("Sample count", sampleCount, { sampleCount = it }, colors, Modifier.fillMaxWidth())
            }
            DnsListSource.CUSTOM -> {
                OutlinedTextField(customListText, { customListText = it }, label = { Text("IPs or CIDRs") }, minLines = 3, maxLines = 6, colors = colors, modifier = Modifier.fillMaxWidth())
            }
            DnsListSource.DEFAULT -> {
                Text("Built-in pool: ${DnsScanner.DEFAULT_RESOLVERS.size} resolvers.", style = MaterialTheme.typography.bodySmall, color = OpenBoxColors.TextMuted)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(testDomain, { testDomain = it }, label = { Text("Test domain") }, singleLine = true, colors = colors, modifier = Modifier.weight(1.6f))
            DDnsIntField("Port", port, { port = it }, colors, Modifier.weight(0.7f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DDnsIntField("Timeout ms", timeoutMs, { timeoutMs = it }, colors, Modifier.weight(1f))
            DDnsIntField("Concurrency", concurrency, { concurrency = it }, colors, Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DnsScanTransport.entries.forEach { tr -> FilterChip(transport == tr, { transport = tr }, label = { Text(tr.label) }, colors = dDnsChipColors()) }
        }
        DDnsToggleRow("Shuffle candidate order", shuffle) { shuffle = it }
        DDnsToggleRow("Expand /24 neighbor IPs (±2)", expandNeighbors) { expandNeighbors = it }
        if (mode == DnsScanMode.PRISM) {
            SectionLabel("Prism Verification Options")
            DDnsToggleRow("Enable prefilter", prismPrefilter) { prismPrefilter = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DDnsIntField("Prefilter ms", prismPrefilterMs, { prismPrefilterMs = it }, colors, Modifier.weight(1f))
                DDnsIntField("Prism ms", prismTimeoutMs, { prismTimeoutMs = it }, colors, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DDnsIntField("Probes", prismProbes, { prismProbes = it }, colors, Modifier.weight(1f))
                DDnsIntField("Pass min", prismThreshold, { prismThreshold = it }, colors, Modifier.weight(1f))
                DDnsIntField("Min bytes", prismMinBytes, { prismMinBytes = it }, colors, Modifier.weight(1f))
            }
        }
        Button(
            onClick = {
                if (scanning) { scanJob?.cancel(); scanning = false; return@Button }
                val candidates = when (listSource) {
                    DnsListSource.DEFAULT -> DnsScanner.DEFAULT_RESOLVERS
                    DnsListSource.COUNTRY -> DnsScanner.generateFromCidrs(DnsScanner.COUNTRY_CIDRS[selectedCountry].orEmpty(), sampleCount, selectedOctets, shuffle)
                    DnsListSource.CUSTOM -> DnsScanner.parseResolverList(customListText)
                }
                if (candidates.isEmpty()) { onMessage("No candidate IPs to scan"); return@Button }
                results = emptyList(); selectedIps = emptySet(); checked = 0; total = candidates.size; scanning = true
                val cfg = DnsScanConfig(mode, transport, port, testDomain, timeoutMs, concurrency, shuffle, expandNeighbors, prismPrefilter, prismPrefilterMs, prismTimeoutMs, prismProbes, prismThreshold, prismMinBytes)
                scanJob = scope.launch {
                    try {
                        val finalList = DnsScanner.scanList(candidates, cfg) { c, t, r ->
                            checked = c; total = t
                            if (r.reachable) results = (results + r).sortedWith(compareByDescending<DnsScanResult> { it.score }.thenBy { it.rttMs })
                        }
                        results = finalList
                        selectedIps = finalList.filter { it.passed }.take(5).map { it.ip }.toSet()
                        onMessage("DNS scan finished: ${finalList.count { it.passed }}/${finalList.size} passed")
                    } finally { scanning = false }
                }
            },
            colors = ButtonDefaults.buttonColors(if (scanning) OpenBoxColors.Error else OpenBoxColors.Connected, OpenBoxColors.Canvas),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.Radar, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (scanning) "Stop ($checked/$total)" else "Start DNS Scan")
        }
        if (scanning && total > 0) {
            LinearProgressIndicator(progress = { (checked.toFloat() / total.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = OpenBoxColors.Connected, trackColor = OpenBoxColors.SurfaceElevated)
        }
        if (results.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FilterChip(showOnlyPassed, { showOnlyPassed = !showOnlyPassed }, label = { Text("Passed only (${results.count { it.passed }})") }, colors = dDnsChipColors())
                TextButton(onClick = {
                    val top = displayed.filter { it.passed }.take(8).map { it.ip }.toSet()
                    selectedIps = if (selectedIps == top) emptySet() else top
                }) { Text(if (selectedIps.isEmpty()) "Select top" else "Clear", color = OpenBoxColors.Connected) }
            }
            if (selectedIps.isNotEmpty()) {
                val chosen = displayed.map { it.ip }.filter { it in selectedIps }.ifEmpty { selectedIps.toList() }
                Button(onClick = { applySelectedToAll(chosen) }, colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas), modifier = Modifier.fillMaxWidth()) {
                    Text("Apply ${chosen.size} selected to ALL 7 DNS engines")
                }
            }
            displayed.take(60).forEach { r ->
                val isSel = r.ip in selectedIps
                val badgeColor = if (r.passed) OpenBoxColors.Connected else if (r.reachable) androidx.compose.ui.graphics.Color(0xFFF59E0B) else OpenBoxColors.Error
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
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
private fun <T> DPresetList(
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
private fun dDnsFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = OpenBoxColors.Connected,
    unfocusedBorderColor = OpenBoxColors.Hairline,
    focusedTextColor = OpenBoxColors.TextPrimary,
    unfocusedTextColor = OpenBoxColors.TextPrimary,
    focusedLabelColor = OpenBoxColors.Connected,
    unfocusedLabelColor = OpenBoxColors.TextSecondary,
    cursorColor = OpenBoxColors.Connected
)

@Composable
private fun dDnsChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = OpenBoxColors.ConnectedTint,
    selectedLabelColor = OpenBoxColors.Connected
)

@Composable
private fun DDnsToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = OpenBoxColors.TextPrimary, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun DSaveBar(text: String, onClick: () -> Unit) {
    Spacer(Modifier.height(4.dp))
    Button(onClick = onClick, colors = ButtonDefaults.buttonColors(OpenBoxColors.Connected, OpenBoxColors.Canvas), modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Save, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text)
    }
}

@Composable
private fun DDnsIntField(label: String, value: Int, onValueChange: (Int) -> Unit, colors: androidx.compose.material3.TextFieldColors, modifier: Modifier = Modifier, allowNegative: Boolean = false) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val ok = if (allowNegative) raw.matches(Regex("-?\\d{0,7}")) else raw.all(Char::isDigit) && raw.length <= 7
            if (ok) { text = raw; raw.toIntOrNull()?.let(onValueChange) }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        colors = colors,
        modifier = modifier
    )
}

@Composable
private fun DDnsDoubleField(label: String, value: Double, onValueChange: (Double) -> Unit, colors: androidx.compose.material3.TextFieldColors, modifier: Modifier = Modifier) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            if (raw.matches(Regex("\\d*\\.?\\d{0,3}"))) { text = raw; raw.toDoubleOrNull()?.let(onValueChange) }
        },
        label = { Text(label, maxLines = 1) },
        singleLine = true,
        colors = colors,
        modifier = modifier
    )
}
