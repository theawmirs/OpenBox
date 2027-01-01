package io.openbox.desktop

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import io.openbox.vpn.core.OvpnParser
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.SidecarProfileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate
import java.util.Base64
import java.util.UUID

/**
 * Thread-safe, UTF-8, crash-safe persistence for desktop profiles, subscriptions,
 * settings, traffic usage, and bundled .srs rule sets under ~/.openbox/.
 * Uses fsync + atomic move + .bak fallback so data is never lost or corrupted on Windows.
 */
object DesktopStore {
    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()

    val homeDir: File = run {
        val base = System.getProperty("user.home")?.takeIf { it.isNotBlank() }
            ?: System.getenv("USERPROFILE")?.takeIf { it.isNotBlank() }
            ?: "."
        File(base, ".openbox").apply { mkdirs() }
    }
    val ruleSetDir: File = File(homeDir, "rule-sets").apply { mkdirs() }

    private val profilesFile = File(homeDir, "profiles.json")
    private val subsFile = File(homeDir, "subscriptions.json")
    private val settingsFile = File(homeDir, "settings.json")
    private val trafficFile = File(homeDir, "traffic_stats.json")

    private val tagToFile = mapOf(
        "geosite-private" to "geosite-private.srs",
        "geosite-ir" to "geosite-ir.srs",
        "geoip-ir" to "geoip-ir.srs",
        "geosite-ads" to "geosite-category-ads-all.srs"
    )

    fun ensureBundledRuleSets(): Map<String, String> = synchronized(lock) {
        ruleSetDir.mkdirs()
        val loader = DesktopStore::class.java.classLoader
        val out = mutableMapOf<String, String>()
        for ((tag, fileName) in tagToFile) {
            val dest = File(ruleSetDir, fileName)
            if (!dest.exists() || dest.length() < 4) {
                loader.getResourceAsStream("rule-sets/$fileName")?.use { input ->
                    writeBytesAtomic(dest, input.readBytes())
                }
            }
            if (dest.exists() && dest.length() > 3) out[tag] = dest.absolutePath
        }
        out
    }

    suspend fun updateRuleSets(settings: DesktopSettings): Map<String, Boolean> = withContext(Dispatchers.IO) {
        val urls = mapOf(
            "geosite-private" to settings.geoSitePrivateUrl,
            "geosite-ir" to settings.geoSiteIrUrl,
            "geoip-ir" to settings.geoIpIrUrl,
            "geosite-ads" to settings.geoSiteAdsUrl
        )
        urls.mapValues { (tag, urlStr) ->
            val fileName = tagToFile[tag] ?: return@mapValues false
            val dest = File(ruleSetDir, fileName)
            runCatching {
                val conn = (URL(urlStr.trim()).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 15_000
                }
                try {
                    check(conn.responseCode in 200..299)
                    val data = conn.inputStream.use { it.readBytes() }
                    check(data.size > 4 && data[0] == 'S'.code.toByte() && data[1] == 'R'.code.toByte() && data[2] == 'S'.code.toByte())
                    synchronized(lock) { writeBytesAtomic(dest, data) }
                    true
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(false)
        }
    }

    fun loadProfiles(): List<DesktopProfile> = synchronized(lock) {
        val type = object : TypeToken<List<DesktopProfile>>() {}.type
        readJsonWithBackup(profilesFile) { text ->
            gson.fromJson<List<DesktopProfile>>(text, type)?.filterNotNull() ?: emptyList()
        } ?: emptyList()
    }

    fun saveProfiles(list: List<DesktopProfile>) = synchronized(lock) {
        writeTextAtomic(profilesFile, gson.toJson(list))
    }

    fun loadSubscriptions(): List<DesktopSubscription> = synchronized(lock) {
        val type = object : TypeToken<List<DesktopSubscription>>() {}.type
        readJsonWithBackup(subsFile) { text ->
            gson.fromJson<List<DesktopSubscription>>(text, type)?.filterNotNull() ?: emptyList()
        } ?: emptyList()
    }

    fun saveSubscriptions(list: List<DesktopSubscription>) = synchronized(lock) {
        writeTextAtomic(subsFile, gson.toJson(list))
    }

    fun loadSettings(): DesktopSettings = synchronized(lock) {
        val parsed = readJsonWithBackup(settingsFile) { text ->
            gson.fromJson(text, DesktopSettings::class.java)
        } ?: DesktopSettings()
        parsed.copy(proxyPort = parsed.proxyPort.coerceIn(1024, 65535))
    }

    fun saveSettings(settings: DesktopSettings) = synchronized(lock) {
        writeTextAtomic(settingsFile, gson.toJson(settings.copy(proxyPort = settings.proxyPort.coerceIn(1024, 65535))))
    }

    fun loadTraffic(): TrafficSnapshot = synchronized(lock) {
        val parsed = readJsonWithBackup(trafficFile) { text ->
            gson.fromJson(text, TrafficSnapshot::class.java)
        } ?: return TrafficSnapshot()
        val today = LocalDate.now().toString()
        if (parsed.todayDate != today) parsed.copy(todayDate = today, today = TrafficCounters()) else parsed
    }

    fun addTrafficDelta(profileId: String, deltaUp: Long, deltaDown: Long): TrafficSnapshot = synchronized(lock) {
        if (deltaUp <= 0L && deltaDown <= 0L) return loadTraffic()
        val cur = loadTraffic()
        val prev = cur.byProfile[profileId] ?: TrafficCounters()
        val nextMap = cur.byProfile.toMutableMap().apply {
            if (profileId.isNotBlank()) {
                put(profileId, TrafficCounters(prev.upBytes + deltaUp, prev.downBytes + deltaDown))
            }
        }
        val next = TrafficSnapshot(
            todayDate = LocalDate.now().toString(),
            today = TrafficCounters(cur.today.upBytes + deltaUp, cur.today.downBytes + deltaDown),
            allTime = TrafficCounters(cur.allTime.upBytes + deltaUp, cur.allTime.downBytes + deltaDown),
            byProfile = nextMap
        )
        writeTextAtomic(trafficFile, gson.toJson(next))
        next
    }

    fun resetTraffic(): TrafficSnapshot = synchronized(lock) {
        val empty = TrafficSnapshot(todayDate = LocalDate.now().toString())
        writeTextAtomic(trafficFile, gson.toJson(empty))
        empty
    }

    private data class SubJsonDto(val version: Int = 1, val name: String? = null, val profiles: List<SubProfileDto> = emptyList())
    private data class SubProfileDto(val name: String? = null, val group: String? = null, val uri: String? = null, val ovpn: String? = null)

    suspend fun fetchSubscription(sub: DesktopSubscription): Pair<String?, List<DesktopProfile>> = withContext(Dispatchers.IO) {
        val conn = (URL(sub.url.trim()).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "OpenBox-Desktop/0.3")
        }
        val body = try {
            check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
            conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }.trim()
        } finally {
            conn.disconnect()
        }

        if (body.startsWith("{")) {
            val dto = gson.fromJson(body, SubJsonDto::class.java)
            val list = dto.profiles.mapNotNull { entry ->
                val rawUri = entry.uri?.trim()
                if (!rawUri.isNullOrBlank() && SidecarProfileCodec.isSidecarInput(rawUri)) {
                    val sc = runCatching { SidecarProfileCodec.parse(rawUri, entry.name.orEmpty().ifBlank { "Imported" }) }.getOrNull()
                        ?: return@mapNotNull null
                    val finalName = entry.name?.takeIf { it.isNotBlank() } ?: sc.name
                    val finalGroup = entry.group?.takeIf { it.isNotBlank() } ?: sc.group.ifBlank { dto.name ?: sub.name }
                    val finalUri = SidecarProfileCodec.updateMeta(sc.canonicalUri, finalName, finalGroup)
                    return@mapNotNull DesktopProfile(
                        id = UUID.randomUUID().toString(),
                        name = finalName,
                        group = finalGroup,
                        server = sc.server,
                        port = sc.port,
                        proto = sc.proto,
                        ovpnUri = finalUri,
                        subscriptionId = sub.id
                    )
                }
                val cfg = when {
                    !rawUri.isNullOrBlank() -> OvpnUriCodec.decode(rawUri)
                    !entry.ovpn.isNullOrBlank() -> OvpnParser.parse(entry.ovpn)
                    else -> return@mapNotNull null
                }
                if (!entry.name.isNullOrBlank()) cfg.name = entry.name.trim()
                if (!entry.group.isNullOrBlank()) cfg.group = entry.group.trim()
                if (cfg.group.isBlank()) cfg.group = dto.name ?: sub.name
                val r = cfg.remotes.firstOrNull()
                DesktopProfile(
                    id = UUID.randomUUID().toString(),
                    name = cfg.name.ifBlank { cfg.primaryRemote() },
                    group = cfg.group,
                    server = r?.host ?: "",
                    port = r?.port ?: 1194,
                    proto = r?.proto ?: cfg.proto,
                    ovpnUri = OvpnUriCodec.encode(cfg),
                    subscriptionId = sub.id
                )
            }
            dto.name to list
        } else {
            val text = if (
                body.contains("ovpn://", ignoreCase = true) ||
                SidecarProfileCodec.ALL_PREFIXES.any { body.contains(it, ignoreCase = true) }
            ) body else {
                String(Base64.getDecoder().decode(body.replace(Regex("""\s+"""), "")), StandardCharsets.UTF_8)
            }
            val list = text.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && (OvpnUriCodec.isOvpnUri(it) || SidecarProfileCodec.isSidecarInput(it)) }
                .map { uri ->
                    if (SidecarProfileCodec.isSidecarInput(uri)) {
                        val sc = SidecarProfileCodec.parse(uri, sub.name)
                        DesktopProfile(
                            id = UUID.randomUUID().toString(),
                            name = sc.name,
                            group = sc.group.ifBlank { sub.name },
                            server = sc.server,
                            port = sc.port,
                            proto = sc.proto,
                            ovpnUri = sc.canonicalUri,
                            subscriptionId = sub.id
                        )
                    } else {
                        val cfg = OvpnUriCodec.decode(uri)
                        if (cfg.group.isBlank()) cfg.group = sub.name
                        val r = cfg.remotes.firstOrNull()
                        DesktopProfile(
                            id = UUID.randomUUID().toString(),
                            name = cfg.name.ifBlank { cfg.primaryRemote() },
                            group = cfg.group,
                            server = r?.host ?: "",
                            port = r?.port ?: 1194,
                            proto = r?.proto ?: cfg.proto,
                            ovpnUri = OvpnUriCodec.encode(cfg),
                            subscriptionId = sub.id
                        )
                    }
                }
            null to list
        }
    }

    private fun <T> readJsonWithBackup(file: File, parse: (String) -> T): T? {
        val bak = File(file.parentFile, "${file.name}.bak")
        for (candidate in listOf(file, bak)) {
            if (!candidate.exists() || candidate.length() == 0L) continue
            for (attempt in 0..1) {
                val res = runCatching {
                    val text = candidate.readText(StandardCharsets.UTF_8).trimStart('\uFEFF')
                    parse(text)
                }
                if (res.isSuccess) return res.getOrNull()
                if (attempt == 0) runCatching { Thread.sleep(40L) }
                else System.err.println("OpenBox DesktopStore failed reading ${candidate.name}: ${res.exceptionOrNull()?.message}")
            }
        }
        return null
    }

    private fun writeTextAtomic(dest: File, text: String) {
        writeBytesAtomic(dest, text.toByteArray(StandardCharsets.UTF_8))
    }

    private fun writeBytesAtomic(dest: File, bytes: ByteArray) {
        dest.parentFile?.mkdirs()
        val bak = File(dest.parentFile, "${dest.name}.bak")
        val tmp = File.createTempFile(dest.name, ".tmp", dest.parentFile)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                fos.fd.sync()
            }
            if (dest.exists() && dest.length() > 0L) {
                runCatching {
                    Files.copy(dest.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            try {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }
}
