package io.openbox.vpn.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Copies bundled binary .srs rule sets from APK assets into filesDir on first launch
 * so sing-box starts instantly offline even when raw.githubusercontent.com is blocked.
 * Supports atomic manual updates from user-configured URLs.
 */
object RuleSetManager {
    private const val ASSETS_DIR = "rule-sets"
    private const val LOCAL_DIR = "sing-box/rule-sets"
    private const val VERSION_FILE = ".bundle_version"
    private const val BUNDLE_VERSION = "1"
    private const val MAX_SRS_BYTES = 10 * 1024 * 1024

    val TAG_TO_FILE = mapOf(
        "geosite-private" to "geosite-private.srs",
        "geosite-ir" to "geosite-ir.srs",
        "geoip-ir" to "geoip-ir.srs",
        "geosite-ads" to "geosite-category-ads-all.srs"
    )

    fun ruleSetDir(context: Context): File =
        File(context.filesDir, LOCAL_DIR).apply { mkdirs() }

    fun ensureBundled(context: Context) {
        val dir = ruleSetDir(context)
        val verFile = File(dir, VERSION_FILE)
        val needsRefresh = !verFile.exists() || runCatching { verFile.readText().trim() }.getOrNull() != BUNDLE_VERSION
        for (fileName in TAG_TO_FILE.values) {
            val dest = File(dir, fileName)
            if (dest.exists() && dest.length() > 3 && !needsRefresh) continue
            runCatching {
                context.assets.open("$ASSETS_DIR/$fileName").use { input ->
                    val tmp = File(dir, "$fileName.tmp")
                    tmp.outputStream().use { out -> input.copyTo(out) }
                    if (isValidSrs(tmp)) {
                        tmp.renameTo(dest)
                    } else {
                        tmp.delete()
                    }
                }
            }
        }
        runCatching { verFile.writeText(BUNDLE_VERSION) }
    }

    fun localPaths(context: Context): Map<String, String> {
        val dir = ruleSetDir(context)
        val map = mutableMapOf<String, String>()
        for ((tag, fileName) in TAG_TO_FILE) {
            val f = File(dir, fileName)
            if (f.exists() && f.length() > 3) {
                map[tag] = f.absolutePath
            }
        }
        return map
    }

    suspend fun updateAll(context: Context, settings: AppSettings): Map<String, Boolean> =
        withContext(Dispatchers.IO) {
            val dir = ruleSetDir(context)
            val urls = mapOf(
                "geosite-private" to settings.geoSitePrivateUrl,
                "geosite-ir" to settings.geoSiteIrUrl,
                "geoip-ir" to settings.geoIpIrUrl,
                "geosite-ads" to settings.geoSiteAdsUrl
            )
            val results = mutableMapOf<String, Boolean>()
            for ((tag, urlStr) in urls) {
                val fileName = TAG_TO_FILE[tag] ?: continue
                val dest = File(dir, fileName)
                val tmp = File(dir, "$fileName.tmp")
                val ok = runCatching {
                    val conn = (URL(urlStr.trim()).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8_000
                        readTimeout = 15_000
                        setRequestProperty("User-Agent", "OpenBox-Android/0.1")
                    }
                    try {
                        check(conn.responseCode in 200..299) { "HTTP ${conn.responseCode}" }
                        val data = conn.inputStream.use { it.readNBytes(MAX_SRS_BYTES + 1) }
                        check(data.size <= MAX_SRS_BYTES) { "Rule set too large" }
                        tmp.writeBytes(data)
                        check(isValidSrs(tmp)) { "Invalid SRS header" }
                        if (!tmp.renameTo(dest)) {
                            tmp.copyTo(dest, overwrite = true)
                            tmp.delete()
                        }
                        true
                    } finally {
                        conn.disconnect()
                    }
                }.getOrElse {
                    tmp.delete()
                    false
                }
                results[tag] = ok
            }
            results
        }

    private fun isValidSrs(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        val header = ByteArray(3)
        file.inputStream().use { if (it.read(header) != 3) return false }
        return header[0] == 'S'.code.toByte() &&
            header[1] == 'R'.code.toByte() &&
            header[2] == 'S'.code.toByte()
    }
}
