package io.openbox.vpn.core

/**
 * Parser and renderer for standard .ovpn configuration files.
 * Byte-compatible normalization with tools/openbox-cli/pkg/ovpn/parser.go.
 */
object OvpnParser {

    fun normalizeNewlines(s: String): String =
        s.replace("\r\n", "\n").replace("\r", "\n")

    fun parse(raw: String): OvpnConfig {
        val cfg = OvpnConfig()
        val directiveLines = mutableListOf<String>()
        var activeTag = ""
        val blockBuf = mutableListOf<String>()

        fun flushBlock(tag: String, body: String) {
            val trimmed = body.trim()
            if (trimmed.isEmpty()) return
            when (tag) {
                "ca" -> cfg.ca = trimmed
                "cert" -> cfg.cert = trimmed
                "key" -> cfg.key = trimmed
                "extra-certs" -> cfg.extraCerts = trimmed
                "tls-auth" -> cfg.tlsAuth = trimmed
                "tls-crypt" -> cfg.tlsCrypt = trimmed
                "tls-crypt-v2" -> cfg.tlsCryptV2 = trimmed
                "secret" -> cfg.secret = trimmed
                else -> {
                    directiveLines.add("<$tag>")
                    directiveLines.add(trimmed)
                    directiveLines.add("</$tag>")
                }
            }
        }

        for (line in normalizeNewlines(raw).split('\n')) {
            val trimmed = line.trim()
            if (activeTag.isNotEmpty()) {
                if (trimmed.equals("</$activeTag>", ignoreCase = true)) {
                    flushBlock(activeTag, blockBuf.joinToString("\n"))
                    activeTag = ""
                    blockBuf.clear()
                } else {
                    blockBuf.add(trimmed)
                }
                continue
            }

            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue
            }

            if (trimmed.startsWith("<") && trimmed.endsWith(">") && !trimmed.startsWith("</")) {
                val tag = trimmed.substring(1, trimmed.length - 1).trim().lowercase()
                if (tag.isNotEmpty()) {
                    activeTag = tag
                    blockBuf.clear()
                    continue
                }
            }

            val fields = tokenizeDirective(trimmed)
            if (fields.isEmpty()) continue
            val cmd = fields[0].lowercase()
            if (cmd == "key-direction" && fields.size >= 2) {
                cfg.keyDirection = fields[1]
                continue
            }
            if (cmd == "tls-auth" && fields.size >= 3 && (fields[1] == "[inline]" || fields[1] == "inline")) {
                cfg.keyDirection = fields[2]
                continue
            }
            directiveLines.add(trimmed)
        }

        require(activeTag.isEmpty()) { "Unclosed inline block <$activeTag>" }

        cfg.directives = directiveLines.joinToString("\n")
        parseDirectivesInto(cfg)
        return cfg
    }

    fun parseDirectivesInto(cfg: OvpnConfig) {
        val remotes = mutableListOf<RemoteEndpoint>()
        var proto = ""
        var cipher = ""
        var dataCiphers: List<String> = emptyList()
        var dataCiphersFallback = ""
        var auth = ""
        var tlsVersionMin = ""
        var tlsVersionMax = ""
        var remoteCertTls = ""
        var verifyX509Name = ""
        var verifyX509Type = ""
        var mssFix = 0
        var mssFixDisabled = false
        var fragment = 0
        var compLzo = ""
        var compress = ""
        var allowCompression = ""
        var authUserPass = false
        var remoteRandom = false

        for (line in normalizeNewlines(cfg.directives).split('\n')) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue
            val fields = tokenizeDirective(trimmed)
            if (fields.isEmpty()) continue
            val cmd = fields[0].lowercase()
            val args = fields.drop(1)

            when (cmd) {
                "remote" -> if (args.isNotEmpty()) {
                    val host = args[0]
                    var port = 1194
                    var epProto = ""
                    if (args.size >= 2) {
                        val maybePort = args[1].toIntOrNull()
                        if (maybePort != null && maybePort in 1..65535) {
                            port = maybePort
                        } else {
                            epProto = normalizeProto(args[1])
                        }
                    }
                    if (args.size >= 3) {
                        epProto = normalizeProto(args[2])
                    }
                    remotes.add(RemoteEndpoint(host, port, epProto))
                }
                "proto" -> if (args.isNotEmpty()) proto = normalizeProto(args[0])
                "remote-random" -> remoteRandom = true
                "cipher" -> if (args.isNotEmpty()) cipher = args[0]
                "data-ciphers", "ncp-ciphers" -> if (args.isNotEmpty()) {
                    dataCiphers = args[0].split(':').map { it.trim() }.filter { it.isNotEmpty() }
                }
                "data-ciphers-fallback" -> if (args.isNotEmpty()) dataCiphersFallback = args[0]
                "auth" -> if (args.isNotEmpty()) auth = args[0]
                "auth-user-pass" -> authUserPass = true
                "key-direction" -> if (args.isNotEmpty()) cfg.keyDirection = args[0]
                "tls-version-min" -> if (args.isNotEmpty()) tlsVersionMin = args[0]
                "tls-version-max" -> if (args.isNotEmpty()) tlsVersionMax = args[0]
                "remote-cert-tls" -> if (args.isNotEmpty()) remoteCertTls = args[0].lowercase()
                "verify-x509-name" -> {
                    if (args.isNotEmpty()) verifyX509Name = args[0]
                    if (args.size >= 2) verifyX509Type = args[1].lowercase()
                }
                "mssfix" -> if (args.isNotEmpty()) {
                    if (args[0] == "0") {
                        mssFixDisabled = true
                    } else {
                        val n = args[0].toIntOrNull()
                        if (n != null && n > 0) mssFix = n
                    }
                }
                "fragment" -> if (args.isNotEmpty()) {
                    val n = args[0].toIntOrNull()
                    if (n != null && n > 0) fragment = n
                }
                "comp-lzo" -> compLzo = args.firstOrNull()?.lowercase() ?: "adaptive"
                "compress" -> compress = args.firstOrNull()?.lowercase() ?: "stub-v2"
                "allow-compression" -> if (args.isNotEmpty()) allowCompression = args[0].lowercase()
            }
        }

        val resolvedProto = if (proto.isNotEmpty()) normalizeProto(proto) else ""
        cfg.remotes = remotes.map { r ->
            val p = when {
                r.proto.isNotEmpty() -> normalizeProto(r.proto)
                resolvedProto.isNotEmpty() -> resolvedProto
                else -> "udp"
            }
            r.copy(proto = p)
        }
        cfg.proto = if (resolvedProto.isNotEmpty()) resolvedProto else (cfg.remotes.firstOrNull()?.proto ?: "udp")
        cfg.cipher = cipher
        cfg.dataCiphers = dataCiphers
        cfg.dataCiphersFallback = dataCiphersFallback
        cfg.auth = auth
        cfg.tlsVersionMin = tlsVersionMin
        cfg.tlsVersionMax = tlsVersionMax
        cfg.remoteCertTls = remoteCertTls
        cfg.verifyX509Name = verifyX509Name
        cfg.verifyX509Type = verifyX509Type
        cfg.mssFix = mssFix
        cfg.mssFixDisabled = mssFixDisabled
        cfg.fragment = fragment
        cfg.compLzo = compLzo
        cfg.compress = compress
        cfg.allowCompression = allowCompression
        cfg.authUserPass = authUserPass
        cfg.remoteRandom = remoteRandom
    }

    fun render(cfg: OvpnConfig): String {
        val sb = StringBuilder()
        val dir = normalizeNewlines(cfg.directives).trim()
        if (dir.isNotEmpty()) {
            sb.append(dir).append('\n')
        }
        if (cfg.keyDirection.isNotEmpty() && cfg.tlsAuth.isNotEmpty()) {
            sb.append("key-direction ").append(cfg.keyDirection).append('\n')
        }

        fun writeInline(tag: String, value: String) {
            val v = value.trim()
            if (v.isEmpty()) return
            sb.append('\n')
                .append('<').append(tag).append(">\n")
                .append(v)
                .append("\n</").append(tag).append(">\n")
        }

        writeInline("ca", cfg.ca)
        writeInline("cert", cfg.cert)
        writeInline("key", cfg.key)
        writeInline("extra-certs", cfg.extraCerts)
        writeInline("tls-auth", cfg.tlsAuth)
        writeInline("tls-crypt", cfg.tlsCrypt)
        writeInline("tls-crypt-v2", cfg.tlsCryptV2)
        writeInline("secret", cfg.secret)
        return sb.toString()
    }

    internal fun normalizeProto(p: String): String {
        val lower = p.trim().lowercase()
        return when {
            lower.startsWith("tcp") -> "tcp"
            lower.startsWith("udp") -> "udp"
            lower.isEmpty() -> "udp"
            else -> lower
        }
    }

    private fun tokenizeDirective(line: String): List<String> {
        val tokens = mutableListOf<String>()
        val cur = StringBuilder()
        var quote = '\u0000'
        var escaped = false
        var inToken = false

        for (c in line) {
            if (escaped) {
                cur.append(c)
                escaped = false
                inToken = true
                continue
            }
            if (c == '\\' && quote != '\'') {
                escaped = true
                inToken = true
                continue
            }
            if (quote != '\u0000') {
                if (c == quote) {
                    quote = '\u0000'
                } else {
                    cur.append(c)
                }
                continue
            }
            if (c == '"' || c == '\'') {
                quote = c
                inToken = true
                continue
            }
            if (c == '#' || c == ';') break
            if (c == ' ' || c == '\t') {
                if (inToken) {
                    tokens.add(cur.toString())
                    cur.setLength(0)
                    inToken = false
                }
                continue
            }
            cur.append(c)
            inToken = true
        }
        if (inToken) {
            tokens.add(cur.toString())
        }
        return tokens
    }
}
