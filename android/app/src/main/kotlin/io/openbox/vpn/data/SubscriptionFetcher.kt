package io.openbox.vpn.data

import com.google.gson.Gson
import io.openbox.vpn.core.OvpnParser
import io.openbox.vpn.core.OvpnUriCodec
import io.openbox.vpn.core.SidecarProfileCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

data class FetchedSubscription(
    val name: String?,
    val profiles: List<OpenBoxProfile>
)

private data class SubscriptionJsonDto(
    val version: Int = 1,
    val name: String? = null,
    val profiles: List<SubscriptionProfileDto> = emptyList()
)

private data class SubscriptionProfileDto(
    val name: String? = null,
    val group: String? = null,
    val uri: String? = null,
    val ovpn: String? = null
)

/**
 * Fetches OpenBox subscriptions in any of the 3 formats defined in spec/ovpn-uri.md:
 * 1) JSON v1
 * 2) Plaintext list of ovpn://v1/... URIs
 * 3) Base64-encoded list of ovpn://v1/... URIs
 */
object SubscriptionFetcher {
    private val gson = Gson()
    private const val MAX_BODY_BYTES = 2 * 1024 * 1024

    suspend fun fetch(sub: SubscriptionItem): FetchedSubscription = withContext(Dispatchers.IO) {
        val url = URL(sub.url.trim())
        require(url.protocol == "https" || url.protocol == "http") {
            "Subscription URL must use https:// or http://"
        }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("User-Agent", "OpenBox-Android/0.1")
        }
        try {
            val code = conn.responseCode
            require(code in 200..299) { "HTTP $code from subscription server" }
            val bytes = conn.inputStream.use { it.readNBytes(MAX_BODY_BYTES + 1) }
            require(bytes.size <= MAX_BODY_BYTES) { "Subscription response exceeds 2 MiB limit" }
            val body = String(bytes, StandardCharsets.UTF_8).trim()
            parseBody(body, sub)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseBody(body: String, sub: SubscriptionItem): FetchedSubscription {
        if (body.startsWith("{")) {
            val dto = gson.fromJson(body, SubscriptionJsonDto::class.java)
            val parsed = dto.profiles.mapNotNull { entry ->
                val rawUri = entry.uri?.trim()
                if (!rawUri.isNullOrBlank() && SidecarProfileCodec.isSidecarInput(rawUri)) {
                    val sc = runCatching { SidecarProfileCodec.parse(rawUri, entry.name.orEmpty().ifBlank { "Imported" }) }.getOrNull()
                        ?: return@mapNotNull null
                    val finalName = entry.name?.takeIf { it.isNotBlank() } ?: sc.name
                    val finalGroup = entry.group?.takeIf { it.isNotBlank() } ?: sc.group.ifBlank { dto.name ?: sub.name }
                    val finalUri = SidecarProfileCodec.updateMeta(sc.canonicalUri, finalName, finalGroup)
                    return@mapNotNull OpenBoxProfile(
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
                val canonicalUri = OvpnUriCodec.encode(cfg)
                val first = cfg.remotes.firstOrNull()
                OpenBoxProfile(
                    id = UUID.randomUUID().toString(),
                    name = cfg.name.ifBlank { cfg.primaryRemote() },
                    group = cfg.group,
                    server = first?.host ?: "",
                    port = first?.port ?: 1194,
                    proto = first?.proto ?: cfg.proto,
                    ovpnUri = canonicalUri,
                    subscriptionId = sub.id
                )
            }
            return FetchedSubscription(dto.name, parsed)
        }

        val text = if (
            body.contains("ovpn://", ignoreCase = true) ||
            SidecarProfileCodec.ALL_PREFIXES.any { body.contains(it, ignoreCase = true) }
        ) {
            body
        } else {
            val compact = body.replace(Regex("""\s+"""), "")
            val decoded = runCatching { Base64.getDecoder().decode(compact) }
                .getOrElse { Base64.getUrlDecoder().decode(compact.trimEnd('=')) }
            String(decoded, StandardCharsets.UTF_8)
        }

        val profiles = text.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && (OvpnUriCodec.isOvpnUri(it) || SidecarProfileCodec.isSidecarInput(it)) }
            .map { uri ->
                if (SidecarProfileCodec.isSidecarInput(uri)) {
                    val sc = SidecarProfileCodec.parse(uri, sub.name)
                    OpenBoxProfile(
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
                    val first = cfg.remotes.firstOrNull()
                    OpenBoxProfile(
                        id = UUID.randomUUID().toString(),
                        name = cfg.name.ifBlank { cfg.primaryRemote() },
                        group = cfg.group,
                        server = first?.host ?: "",
                        port = first?.port ?: 1194,
                        proto = first?.proto ?: cfg.proto,
                        ovpnUri = OvpnUriCodec.encode(cfg),
                        subscriptionId = sub.id
                    )
                }
            }
        return FetchedSubscription(null, profiles)
    }
}
