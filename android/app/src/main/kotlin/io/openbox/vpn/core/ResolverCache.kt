package io.openbox.vpn.core

import com.google.gson.GsonBuilder
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Pure-Kotlin per-network DNS resolver cache & TXT import/export helper.
 * Shared verbatim by Android (filesDir/resolver_cache.json) and Desktop (~/.openbox/resolver_cache.json).
 * All data classes have full default values for stripped jlink Gson compatibility.
 */
data class CachedResolverEntry(
    val ip: String = "",
    val port: Int = 53,
    val transport: String = "udp",
    val rttMs: Int = -1,
    val score: Int = 0,
    val responseBytes: Int = 0,
    val note: String = "",
    val savedAtMs: Long = 0L
) {
    fun toScanResult(): DnsScanResult = DnsScanResult(
        ip = ip,
        port = port,
        rttMs = rttMs,
        reachable = true,
        responseBytes = responseBytes,
        score = score,
        note = if (note.isBlank()) "Cached ($transport)" else note
    )
}

data class ResolverCacheFile(
    val version: Int = 1,
    val networks: Map<String, List<CachedResolverEntry>> = emptyMap()
)

object ResolverCache {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val lock = Any()

    val PRESET_LABELS = listOf("Default", "Irancell", "Hamrah", "Rightel", "Wi-Fi")

    fun loadAll(file: File): ResolverCacheFile = synchronized(lock) {
        val bak = File(file.parentFile, "${file.name}.bak")
        for (cand in listOf(file, bak)) {
            if (!cand.exists() || cand.length() == 0L) continue
            val parsed = runCatching {
                gson.fromJson(cand.readText(StandardCharsets.UTF_8).trimStart('\uFEFF'), ResolverCacheFile::class.java)
            }.getOrNull()
            if (parsed != null) return parsed
        }
        ResolverCacheFile()
    }

    fun labels(file: File): List<String> {
        val stored = loadAll(file).networks.keys.filter { it.isNotBlank() }.sorted()
        return (PRESET_LABELS + stored).distinct()
    }

    fun loadNetwork(file: File, label: String): List<DnsScanResult> {
        val key = label.trim().ifBlank { "Default" }
        return loadAll(file).networks[key].orEmpty()
            .filter { it.ip.isNotBlank() }
            .map { it.toScanResult() }
            .sortedWith(compareByDescending<DnsScanResult> { it.score }.thenBy { if (it.rttMs < 0) Int.MAX_VALUE else it.rttMs })
    }

    fun saveNetwork(
        file: File,
        label: String,
        results: List<DnsScanResult>,
        transport: DnsScanTransport,
        merge: Boolean = true,
        maxEntries: Int = 300
    ): Int = synchronized(lock) {
        val key = label.trim().ifBlank { "Default" }
        val now = System.currentTimeMillis()
        val incoming = results.filter { it.reachable && it.ip.isNotBlank() }.map { r ->
            CachedResolverEntry(
                ip = r.ip,
                port = r.port,
                transport = transport.id,
                rttMs = r.rttMs,
                score = r.score,
                responseBytes = r.responseBytes,
                note = r.note,
                savedAtMs = now
            )
        }
        if (incoming.isEmpty()) return 0
        val current = loadAll(file)
        val mergedMap = LinkedHashMap<String, CachedResolverEntry>()
        if (merge) {
            current.networks[key].orEmpty().forEach { e ->
                if (e.ip.isNotBlank()) mergedMap["${e.ip}:${e.port}:${e.transport}"] = e
            }
        }
        incoming.forEach { e ->
            mergedMap["${e.ip}:${e.port}:${e.transport}"] = e
        }
        val finalList = mergedMap.values
            .sortedWith(compareByDescending<CachedResolverEntry> { it.score }.thenByDescending { it.savedAtMs })
            .take(maxEntries)
        val nextNetworks = current.networks.toMutableMap().apply { put(key, finalList) }
        writeAtomic(file, gson.toJson(ResolverCacheFile(version = 1, networks = nextNetworks)))
        finalList.size
    }

    fun deleteNetwork(file: File, label: String) = synchronized(lock) {
        val key = label.trim().ifBlank { "Default" }
        val current = loadAll(file)
        if (!current.networks.containsKey(key)) return
        val nextNetworks = current.networks.toMutableMap().apply { remove(key) }
        writeAtomic(file, gson.toJson(ResolverCacheFile(version = 1, networks = nextNetworks)))
    }

    fun exportTxt(ips: List<String>, port: Int, includePort: Boolean, networkLabel: String): String = buildString {
        appendLine("# OpenBox DNS Resolvers ($networkLabel)")
        ips.distinct().forEach { ip ->
            appendLine(if (includePort) "$ip:$port" else ip)
        }
    }

    fun parseImportTxt(raw: String): List<String> = DnsScanner.parseResolverList(raw, maxExpandPerCidr = 256)

    private fun writeAtomic(dest: File, text: String) {
        dest.parentFile?.mkdirs()
        val bak = File(dest.parentFile, "${dest.name}.bak")
        val tmp = File.createTempFile(dest.name, ".tmp", dest.parentFile)
        try {
            FileOutputStream(tmp).use { fos ->
                fos.write(text.toByteArray(StandardCharsets.UTF_8))
                fos.flush()
                fos.fd.sync()
            }
            if (dest.exists() && dest.length() > 0L) {
                runCatching { Files.copy(dest.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING) }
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
