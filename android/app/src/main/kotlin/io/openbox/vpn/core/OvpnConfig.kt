package io.openbox.vpn.core

/**
 * Represents a single OpenVPN remote endpoint.
 */
data class RemoteEndpoint(
    val host: String,
    val port: Int = 1194,
    val proto: String = "udp"
)

/**
 * Structured representation of an OpenVPN configuration shared across
 * .ovpn parsing, ovpn://v1 URI encoding/decoding, and sing-box 1.14 JSON generation.
 * Matches tools/openbox-cli/pkg/ovpn/types.go.
 */
data class OvpnConfig(
    var name: String = "",
    var group: String = "",
    var directives: String = "",
    var remotes: List<RemoteEndpoint> = emptyList(),
    var proto: String = "udp",
    var keyDirection: String = "",
    var username: String = "",
    var password: String = "",
    var ca: String = "",
    var cert: String = "",
    var key: String = "",
    var extraCerts: String = "",
    var tlsAuth: String = "",
    var tlsCrypt: String = "",
    var tlsCryptV2: String = "",
    var secret: String = "",
    var cipher: String = "",
    var dataCiphers: List<String> = emptyList(),
    var dataCiphersFallback: String = "",
    var auth: String = "",
    var tlsVersionMin: String = "",
    var tlsVersionMax: String = "",
    var remoteCertTls: String = "",
    var verifyX509Name: String = "",
    var verifyX509Type: String = "",
    var mssFix: Int = 0,
    var mssFixDisabled: Boolean = false,
    var fragment: Int = 0,
    var compLzo: String = "",
    var compress: String = "",
    var allowCompression: String = "",
    var authUserPass: Boolean = false,
    var remoteRandom: Boolean = false
) {
    fun primaryRemote(): String {
        val r = remotes.firstOrNull() ?: return ""
        return if (r.host.contains(":") && !r.host.startsWith("[")) {
            "[${r.host}]:${r.port}"
        } else {
            "${r.host}:${r.port}"
        }
    }
}
