package io.openbox.vpn.core

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class UpdateInfo(
    val version: String,
    val versionCode: Int? = null,
    val notes: String = "",
    val downloadUrl: String,
    val sha256: String? = null,
    val fileName: String
)

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data class UpToDate(val checkedAtMs: Long = System.currentTimeMillis()) : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateState() {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class ReadyToInstall(val info: UpdateInfo, val filePath: String) : UpdateState()
    data class Error(val message: String) : UpdateState()
}

/**
 * Shared pure-Kotlin update manifest checker and streaming in-app downloader.
 * Supports both per-platform manifests ("android"/"windows") and flat manifests.
 */
object UpdateChecker {
    const val DEFAULT_MANIFEST_URL = "http://31.57.63.145/openbox-updates/latest.json"

    fun compareVersions(a: String, b: String): Int {
        val pa = normalizeVersionParts(a)
        val pb = normalizeVersionParts(b)
        val max = maxOf(pa.size, pb.size)
        for (i in 0 until max) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun normalizeVersionParts(raw: String): List<Int> {
        val clean = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-').substringBefore('+')
        return clean.split('.').map { it.trim().toIntOrNull() ?: 0 }
    }

    suspend fun checkAndroidUpdate(
        manifestUrl: String,
        currentVersion: String,
        currentVersionCode: Int,
        supportedAbis: List<String>
    ): UpdateInfo? = withContext(Dispatchers.IO) {
        val root = fetchManifestJson(manifestUrl)
        val androidObj = root.getObj("android")
        val version = (androidObj?.getStr("version") ?: root.getStr("version")).orEmpty().trim()
        require(version.isNotBlank()) { "Manifest missing version" }
        val versionCode = androidObj?.getInt("version_code") ?: root.getInt("version_code")
        val notes = (androidObj?.getStr("notes") ?: root.getStr("notes")).orEmpty().trim()

        val isNewer = if (versionCode != null && currentVersionCode > 0) {
            versionCode > currentVersionCode || compareVersions(version, currentVersion) > 0
        } else {
            compareVersions(version, currentVersion) > 0
        }
        if (!isNewer) return@withContext null

        val apks = androidObj?.getObj("apks") ?: root.getObj("apks")
        val shaMap = androidObj?.getObj("sha256")
        var pickedAbi: String? = null
        var downloadUrl: String? = null

        if (apks != null) {
            for (abi in supportedAbis + listOf("arm64-v8a", "armeabi-v7a", "x86_64", "universal")) {
                val candidate = apks.getStr(abi)?.trim()
                if (!candidate.isNullOrBlank()) {
                    pickedAbi = abi
                    downloadUrl = candidate
                    break
                }
            }
        }
        if (downloadUrl.isNullOrBlank()) {
            downloadUrl = (androidObj?.getStr("url") ?: root.getStr("android_url") ?: root.getStr("url"))?.trim()
        }
        require(!downloadUrl.isNullOrBlank()) { "No APK download URL found in manifest" }

        val sha = when {
            pickedAbi != null && shaMap != null -> shaMap.getStr(pickedAbi)?.trim()?.takeIf { it.isNotEmpty() }
            else -> androidObj?.getStr("sha256")?.trim()?.takeIf { it.isNotEmpty() }
        }
        val fileName = guessFileName(downloadUrl, "OpenBox-$version.apk")
        UpdateInfo(version, versionCode, notes, downloadUrl, sha, fileName)
    }

    suspend fun checkWindowsUpdate(
        manifestUrl: String,
        currentVersion: String
    ): UpdateInfo? = withContext(Dispatchers.IO) {
        val root = fetchManifestJson(manifestUrl)
        val winObj = root.getObj("windows")
        val version = (winObj?.getStr("version") ?: root.getStr("version")).orEmpty().trim()
        require(version.isNotBlank()) { "Manifest missing version" }
        if (compareVersions(version, currentVersion) <= 0) return@withContext null

        val notes = (winObj?.getStr("notes") ?: root.getStr("notes")).orEmpty().trim()
        val downloadUrl = (winObj?.getStr("url") ?: root.getStr("windows_url") ?: root.getStr("url"))?.trim()
        require(!downloadUrl.isNullOrBlank()) { "No Windows download URL found in manifest" }

        val sha = winObj?.getStr("sha256")?.trim()?.takeIf { it.isNotEmpty() }
        val ext = when {
            downloadUrl.lowercase().substringBefore('?').endsWith(".msi") -> ".msi"
            downloadUrl.lowercase().substringBefore('?').endsWith(".exe") -> ".exe"
            else -> ".zip"
        }
        val fileName = guessFileName(downloadUrl, "OpenBox-$version-windows$ext")
        UpdateInfo(version, null, notes, downloadUrl, sha, fileName)
    }

    suspend fun downloadToFile(
        info: UpdateInfo,
        destDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        destDir.mkdirs()
        val safeName = info.fileName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val destFile = File(destDir, safeName)
        val partFile = File(destDir, "$safeName.part")

        var conn: HttpURLConnection? = null
        try {
            conn = openWithRedirects(info.downloadUrl, connectTimeoutMs = 12_000, readTimeoutMs = 30_000)
            val code = conn.responseCode
            check(code in 200..299) { "Download failed (HTTP $code)" }
            val total = conn.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            var lastReportMs = 0L

            BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                FileOutputStream(partFile).use { output ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        digest.update(buf, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        if (now - lastReportMs >= 100L || (total > 0L && downloaded >= total)) {
                            lastReportMs = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                    output.fd.sync()
                }
            }

            if (!info.sha256.isNullOrBlank()) {
                val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                check(actualHex.equals(info.sha256.trim(), ignoreCase = true)) {
                    "Checksum mismatch! Download may be corrupted."
                }
            }

            if (destFile.exists()) destFile.delete()
            check(partFile.renameTo(destFile)) { "Failed to finalize downloaded file" }
            onProgress(downloaded, if (total > 0L) total else downloaded)
            destFile
        } catch (e: CancellationException) {
            runCatching { partFile.delete() }
            throw e
        } catch (t: Throwable) {
            runCatching { partFile.delete() }
            throw t
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchManifestJson(rawUrl: String): JsonObject {
        val clean = rawUrl.trim()
        require(clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
            "Update URL must start with http:// or https://"
        }
        val conn = openWithRedirects(clean, connectTimeoutMs = 8_000, readTimeoutMs = 12_000)
        return try {
            val code = conn.responseCode
            check(code in 200..299) { "Server returned HTTP $code" }
            val body = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }.trim()
            JsonParser.parseString(body).asJsonObject
        } finally {
            conn.disconnect()
        }
    }

    private fun openWithRedirects(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        maxRedirects: Int = 5
    ): HttpURLConnection {
        var current = startUrl
        repeat(maxRedirects + 1) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("User-Agent", "OpenBox-Updater/1.0")
                setRequestProperty("Cache-Control", "no-cache")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                check(!loc.isNullOrBlank()) { "Redirect missing Location header" }
                current = URL(URL(current), loc).toString()
            } else {
                return conn
            }
        }
        error("Too many redirects")
    }

    private fun guessFileName(url: String, fallback: String): String {
        val raw = url.substringBefore('?').substringBefore('#').substringAfterLast('/').trim()
        return if (raw.isNotBlank() && raw.contains('.')) raw else fallback
    }

    private fun JsonObject.getObj(key: String): JsonObject? =
        if (has(key) && get(key).isJsonObject) getAsJsonObject(key) else null

    private fun JsonObject.getStr(key: String): String? =
        if (has(key) && get(key).isJsonPrimitive) get(key).asString else null

    private fun JsonObject.getInt(key: String): Int? =
        runCatching { if (has(key) && get(key).isJsonPrimitive) get(key).asInt else null }.getOrNull()
}
