package io.openbox.vpn.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * Byte-compatible encoder/decoder for the OpenBox ovpn://v1 URI format
 * defined in spec/ovpn-uri.md and tools/openbox-cli/pkg/ovpn/codec.go.
 */
object OvpnUriCodec {
    const val URI_SCHEME = "ovpn"
    const val URI_PREFIX = "ovpn://v1/"
    private const val ENVELOPE_VERSION_V1: Byte = 0x01
    private const val MAX_INFLATED_SIZE = 1 shl 20 // 1 MiB zip-bomb guard

    private const val TAG_CONFIG: Byte = 0x01
    private const val TAG_CA: Byte = 0x02
    private const val TAG_CERT: Byte = 0x03
    private const val TAG_KEY: Byte = 0x04
    private const val TAG_TLS_AUTH: Byte = 0x05
    private const val TAG_TLS_CRYPT: Byte = 0x06
    private const val TAG_TLS_CRYPT_V2: Byte = 0x07
    private const val TAG_SECRET: Byte = 0x08
    private const val TAG_EXTRA_CERTS: Byte = 0x09
    private const val TAG_USERNAME: Byte = 0x10
    private const val TAG_PASSWORD: Byte = 0x11
    private const val TAG_NAME: Byte = 0x12
    private const val TAG_GROUP: Byte = 0x13
    private const val TAG_KEY_DIRECTION: Byte = 0x14

    private const val KEY_SUB_FALLBACK: Byte = 0x00
    private const val KEY_SUB_RSA_PKCS1: Byte = 0x01
    private const val KEY_SUB_PKCS8: Byte = 0x02
    private const val KEY_SUB_EC: Byte = 0x03
    private const val KEY_SUB_ENCRYPTED: Byte = 0x04

    private const val STATIC_KEY_FALLBACK: Byte = 0x00
    private const val STATIC_KEY_V1_RAW: Byte = 0x01

    private const val CRYPT_V2_FALLBACK: Byte = 0x00
    private const val CRYPT_V2_CLIENT: Byte = 0x01
    private const val CRYPT_V2_SERVER: Byte = 0x02

    fun isOvpnUri(input: String): Boolean =
        input.trim().lowercase().startsWith(URI_PREFIX)

    fun encode(cfg: OvpnConfig): String {
        val envelope = marshalEnvelope(cfg)
        val compressed = zlibCompress(envelope)
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(compressed)
        val sb = StringBuilder(URI_PREFIX).append(encoded)
        val cleanName = cfg.name.trim()
        if (cleanName.isNotEmpty()) {
            sb.append('#').append(percentEncode(cleanName))
        }
        return sb.toString()
    }

    fun decode(rawUri: String): OvpnConfig {
        val trimmed = rawUri.trim()
        require(trimmed.lowercase().startsWith(URI_PREFIX)) {
            "Invalid URI: expected prefix '$URI_PREFIX'"
        }
        val rest = trimmed.substring(URI_PREFIX.length)
        val hashIdx = rest.indexOf('#')
        val encodedPart = (if (hashIdx >= 0) rest.substring(0, hashIdx) else rest)
            .replace(" ", "")
            .trimEnd('=')
        val fragName = if (hashIdx >= 0) {
            percentDecode(rest.substring(hashIdx + 1))
        } else {
            ""
        }

        val compressed = try {
            Base64.getUrlDecoder().decode(encodedPart)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid base64url payload", e)
        }

        val payload = zlibDecompress(compressed)
        val cfg = unmarshalEnvelope(payload)
        if (fragName.isNotEmpty()) {
            cfg.name = fragName
        }
        if (cfg.name.isEmpty()) {
            cfg.name = cfg.primaryRemote()
        }
        return cfg
    }

    fun marshalEnvelope(cfg: OvpnConfig): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(ENVELOPE_VERSION_V1.toInt())

        fun writeTlv(tag: Byte, value: ByteArray) {
            if (value.isEmpty()) return
            out.write(tag.toInt())
            val lenBuf = ByteBuffer.allocate(4).putInt(value.size).array()
            out.write(lenBuf)
            out.write(value)
        }

        val dir = OvpnParser.normalizeNewlines(cfg.directives).trim()
        if (dir.isNotEmpty()) writeTlv(TAG_CONFIG, dir.toByteArray(StandardCharsets.UTF_8))
        packCertBlocks(cfg.ca).forEach { writeTlv(TAG_CA, it) }
        packCertBlocks(cfg.cert).forEach { writeTlv(TAG_CERT, it) }
        packCertBlocks(cfg.extraCerts).forEach { writeTlv(TAG_EXTRA_CERTS, it) }
        if (cfg.key.isNotBlank()) writeTlv(TAG_KEY, packKeyBlock(cfg.key))
        if (cfg.tlsAuth.isNotBlank()) writeTlv(TAG_TLS_AUTH, packStaticKeyV1(cfg.tlsAuth))
        if (cfg.tlsCrypt.isNotBlank()) writeTlv(TAG_TLS_CRYPT, packStaticKeyV1(cfg.tlsCrypt))
        if (cfg.tlsCryptV2.isNotBlank()) writeTlv(TAG_TLS_CRYPT_V2, packCryptV2(cfg.tlsCryptV2))
        if (cfg.secret.isNotBlank()) writeTlv(TAG_SECRET, packStaticKeyV1(cfg.secret))
        if (cfg.username.isNotEmpty()) writeTlv(TAG_USERNAME, cfg.username.toByteArray(StandardCharsets.UTF_8))
        if (cfg.password.isNotEmpty()) writeTlv(TAG_PASSWORD, cfg.password.toByteArray(StandardCharsets.UTF_8))
        if (cfg.name.isNotBlank()) writeTlv(TAG_NAME, cfg.name.trim().toByteArray(StandardCharsets.UTF_8))
        if (cfg.group.isNotBlank()) writeTlv(TAG_GROUP, cfg.group.trim().toByteArray(StandardCharsets.UTF_8))
        if (cfg.keyDirection.isNotBlank()) writeTlv(TAG_KEY_DIRECTION, cfg.keyDirection.trim().toByteArray(StandardCharsets.UTF_8))

        return out.toByteArray()
    }

    fun unmarshalEnvelope(payload: ByteArray): OvpnConfig {
        require(payload.isNotEmpty()) { "Empty envelope" }
        require(payload[0] == ENVELOPE_VERSION_V1) {
            "Unsupported envelope version: 0x%02x".format(payload[0])
        }

        val cfg = OvpnConfig()
        val caBlocks = mutableListOf<String>()
        val certBlocks = mutableListOf<String>()
        val extraCertBlocks = mutableListOf<String>()

        var pos = 1
        while (pos < payload.size) {
            require(pos + 5 <= payload.size) { "Truncated TLV header" }
            val tag = payload[pos]
            val length = ByteBuffer.wrap(payload, pos + 1, 4).int
            pos += 5
            require(length >= 0 && pos + length <= payload.size) {
                "Truncated TLV value for tag 0x%02x".format(tag)
            }
            val value = payload.copyOfRange(pos, pos + length)
            pos += length

            when (tag) {
                TAG_CONFIG -> cfg.directives = String(value, StandardCharsets.UTF_8)
                TAG_CA -> caBlocks.add(unpackCertBlock(value))
                TAG_CERT -> certBlocks.add(unpackCertBlock(value))
                TAG_EXTRA_CERTS -> extraCertBlocks.add(unpackCertBlock(value))
                TAG_KEY -> cfg.key = unpackKeyBlock(value)
                TAG_TLS_AUTH -> cfg.tlsAuth = unpackStaticKeyV1(value)
                TAG_TLS_CRYPT -> cfg.tlsCrypt = unpackStaticKeyV1(value)
                TAG_TLS_CRYPT_V2 -> cfg.tlsCryptV2 = unpackCryptV2(value)
                TAG_SECRET -> cfg.secret = unpackStaticKeyV1(value)
                TAG_USERNAME -> cfg.username = String(value, StandardCharsets.UTF_8)
                TAG_PASSWORD -> cfg.password = String(value, StandardCharsets.UTF_8)
                TAG_NAME -> cfg.name = String(value, StandardCharsets.UTF_8)
                TAG_GROUP -> cfg.group = String(value, StandardCharsets.UTF_8)
                TAG_KEY_DIRECTION -> cfg.keyDirection = String(value, StandardCharsets.UTF_8)
                else -> Unit // Skip unknown tags for forward compatibility
            }
        }

        cfg.ca = caBlocks.joinToString("\n")
        cfg.cert = certBlocks.joinToString("\n")
        cfg.extraCerts = extraCertBlocks.joinToString("\n")
        OvpnParser.parseDirectivesInto(cfg)
        return cfg
    }

    private fun packCertBlocks(raw: String): List<ByteArray> {
        val trimmed = OvpnParser.normalizeNewlines(raw).trim()
        if (trimmed.isEmpty()) return emptyList()
        val blocks = parsePemBlocks(trimmed)
        if (blocks.isEmpty()) {
            return listOf(byteArrayOf(0x00) + trimmed.toByteArray(StandardCharsets.UTF_8))
        }
        val out = mutableListOf<ByteArray>()
        for (b in blocks) {
            if (b.type == "CERTIFICATE" && !b.hasHeaders && b.bytes.isNotEmpty() && b.bytes[0] == 0x30.toByte()) {
                out.add(b.bytes)
            } else {
                return listOf(byteArrayOf(0x00) + trimmed.toByteArray(StandardCharsets.UTF_8))
            }
        }
        return out
    }

    private fun unpackCertBlock(value: ByteArray): String {
        if (value.isEmpty()) return ""
        if (value[0] == 0x00.toByte()) {
            return String(value, 1, value.size - 1, StandardCharsets.UTF_8)
        }
        return formatPem("CERTIFICATE", value)
    }

    private fun packKeyBlock(raw: String): ByteArray {
        val trimmed = OvpnParser.normalizeNewlines(raw).trim()
        val blocks = parsePemBlocks(trimmed)
        if (blocks.size == 1 && !blocks[0].hasHeaders && blocks[0].trailingText.isBlank()) {
            val sub = when (blocks[0].type) {
                "RSA PRIVATE KEY" -> KEY_SUB_RSA_PKCS1
                "PRIVATE KEY" -> KEY_SUB_PKCS8
                "EC PRIVATE KEY" -> KEY_SUB_EC
                "ENCRYPTED PRIVATE KEY" -> KEY_SUB_ENCRYPTED
                else -> null
            }
            if (sub != null) {
                return byteArrayOf(sub) + blocks[0].bytes
            }
        }
        return byteArrayOf(KEY_SUB_FALLBACK) + trimmed.toByteArray(StandardCharsets.UTF_8)
    }

    private fun unpackKeyBlock(value: ByteArray): String {
        require(value.isNotEmpty()) { "Empty key TLV" }
        val body = value.copyOfRange(1, value.size)
        return when (value[0]) {
            KEY_SUB_FALLBACK -> String(body, StandardCharsets.UTF_8)
            KEY_SUB_RSA_PKCS1 -> formatPem("RSA PRIVATE KEY", body)
            KEY_SUB_PKCS8 -> formatPem("PRIVATE KEY", body)
            KEY_SUB_EC -> formatPem("EC PRIVATE KEY", body)
            KEY_SUB_ENCRYPTED -> formatPem("ENCRYPTED PRIVATE KEY", body)
            else -> throw IllegalArgumentException("Unknown key subtype: 0x%02x".format(value[0]))
        }
    }

    private fun packStaticKeyV1(raw: String): ByteArray {
        val trimmed = OvpnParser.normalizeNewlines(raw).trim()
        var inBody = false
        var hasBegin = false
        var hasEnd = false
        val hexBuf = StringBuilder()

        for (line in trimmed.split('\n')) {
            val l = line.trim()
            if (l.isEmpty() || l.startsWith("#")) continue
            when {
                l.equals("-----BEGIN OpenVPN Static key V1-----", ignoreCase = true) -> {
                    inBody = true
                    hasBegin = true
                }
                l.equals("-----END OpenVPN Static key V1-----", ignoreCase = true) -> {
                    inBody = false
                    hasEnd = true
                }
                inBody -> hexBuf.append(l)
            }
        }

        if (hasBegin && hasEnd && hexBuf.length == 512) {
            val decoded = hexDecodeOrNull(hexBuf.toString())
            if (decoded != null && decoded.size == 256) {
                return byteArrayOf(STATIC_KEY_V1_RAW) + decoded
            }
        }
        return byteArrayOf(STATIC_KEY_FALLBACK) + trimmed.toByteArray(StandardCharsets.UTF_8)
    }

    private fun unpackStaticKeyV1(value: ByteArray): String {
        require(value.isNotEmpty()) { "Empty static key TLV" }
        val body = value.copyOfRange(1, value.size)
        return when (value[0]) {
            STATIC_KEY_FALLBACK -> String(body, StandardCharsets.UTF_8)
            STATIC_KEY_V1_RAW -> {
                require(body.size == 256) { "Invalid static key length: ${body.size}" }
                val hexStr = body.joinToString("") { "%02x".format(it) }
                val sb = StringBuilder("-----BEGIN OpenVPN Static key V1-----\n")
                var i = 0
                while (i < hexStr.length) {
                    sb.append(hexStr, i, i + 32).append('\n')
                    i += 32
                }
                sb.append("-----END OpenVPN Static key V1-----")
                sb.toString()
            }
            else -> throw IllegalArgumentException("Unknown static key subtype: 0x%02x".format(value[0]))
        }
    }

    private fun packCryptV2(raw: String): ByteArray {
        val trimmed = OvpnParser.normalizeNewlines(raw).trim()
        val blocks = parsePemBlocks(trimmed)
        if (blocks.size == 1 && !blocks[0].hasHeaders && blocks[0].trailingText.isBlank()) {
            when (blocks[0].type.lowercase()) {
                "openvpn tls-crypt-v2 client key" -> return byteArrayOf(CRYPT_V2_CLIENT) + blocks[0].bytes
                "openvpn tls-crypt-v2 server key" -> return byteArrayOf(CRYPT_V2_SERVER) + blocks[0].bytes
            }
        }
        return byteArrayOf(CRYPT_V2_FALLBACK) + trimmed.toByteArray(StandardCharsets.UTF_8)
    }

    private fun unpackCryptV2(value: ByteArray): String {
        require(value.isNotEmpty()) { "Empty tls-crypt-v2 TLV" }
        val body = value.copyOfRange(1, value.size)
        return when (value[0]) {
            CRYPT_V2_FALLBACK -> String(body, StandardCharsets.UTF_8)
            CRYPT_V2_CLIENT -> formatPem("OpenVPN tls-crypt-v2 client key", body)
            CRYPT_V2_SERVER -> formatPem("OpenVPN tls-crypt-v2 server key", body)
            else -> throw IllegalArgumentException("Unknown tls-crypt-v2 subtype: 0x%02x".format(value[0]))
        }
    }

    private data class PemBlock(
        val type: String,
        val bytes: ByteArray,
        val hasHeaders: Boolean,
        val trailingText: String
    )

    private fun parsePemBlocks(text: String): List<PemBlock> {
        val regex = Regex(
            """-----BEGIN ([^-]+)-----\s*(.*?)\s*-----END \1-----""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        val matches = regex.findAll(text).toList()
        if (matches.isEmpty()) return emptyList()
        val lastEnd = matches.last().range.last + 1
        val trailing = if (lastEnd < text.length) text.substring(lastEnd) else ""
        return matches.mapIndexed { idx, m ->
            val type = m.groupValues[1].trim()
            val bodyRaw = m.groupValues[2]
            val hasHeaders = bodyRaw.contains(':')
            val b64 = bodyRaw.replace(Regex("""\s+"""), "")
            val bytes = try {
                if (!hasHeaders) Base64.getDecoder().decode(b64) else ByteArray(0)
            } catch (_: IllegalArgumentException) {
                return emptyList()
            }
            PemBlock(
                type = type,
                bytes = bytes,
                hasHeaders = hasHeaders,
                trailingText = if (idx == matches.lastIndex) trailing else ""
            )
        }
    }

    private fun formatPem(type: String, der: ByteArray): String {
        val b64 = Base64.getEncoder().encodeToString(der)
        val sb = StringBuilder("-----BEGIN ").append(type).append("-----\n")
        var i = 0
        while (i < b64.length) {
            val end = minOf(i + 64, b64.length)
            sb.append(b64, i, end).append('\n')
            i = end
        }
        sb.append("-----END ").append(type).append("-----")
        return sb.toString()
    }

    private fun hexDecodeOrNull(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: return null
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun zlibCompress(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buf = ByteArray(4096)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun zlibDecompress(input: ByteArray): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(input)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            var total = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n > 0) {
                    total += n
                    require(total <= MAX_INFLATED_SIZE) {
                        "Decompressed payload exceeds maximum allowed size ($MAX_INFLATED_SIZE bytes)"
                    }
                    out.write(buf, 0, n)
                } else if (inflater.needsInput() || inflater.needsDictionary()) {
                    throw IllegalArgumentException("Truncated or invalid zlib stream")
                }
            }
            return out.toByteArray()
        } finally {
            inflater.end()
        }
    }

    /** RFC 3986 percent-encoding matching Go's url.PathEscape (space -> %20). */
    private fun percentEncode(s: String): String {
        val bytes = s.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (raw in bytes) {
            val b = raw.toInt() and 0xFF
            val unreserved = (b in 'A'.code..'Z'.code) ||
                (b in 'a'.code..'z'.code) ||
                (b in '0'.code..'9'.code) ||
                b == '-'.code || b == '_'.code || b == '.'.code || b == '~'.code
            if (unreserved) {
                sb.append(b.toChar())
            } else {
                sb.append('%').append("%02X".format(b))
            }
        }
        return sb.toString()
    }

    private fun percentDecode(s: String): String {
        val out = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val hi = s[i + 1].digitToIntOrNull(16)
                val lo = s[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    out.write((hi shl 4) or lo)
                    i += 3
                    continue
                }
            }
            out.write(c.code)
            i++
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }
}
