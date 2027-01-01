package io.openbox.vpn.core

enum class EngineCategory(val id: String, val label: String) {
    OPENVPN("openvpn", "OpenVPN"),
    GOOGLE("google", "Google"),
    DNS("dns", "DNS");

    companion object {
        fun fromId(id: String?): EngineCategory? =
            entries.firstOrNull { it.id == id }
    }
}

enum class EngineType(
    val id: String,
    val label: String,
    val shortBadge: String,
    val supportsUdp: Boolean,
    val category: EngineCategory
) {
    OPENVPN("openvpn", "OpenVPN", "OVPN", true, EngineCategory.OPENVPN),
    SKIRK("skirk", "Skirk", "SKIRK", false, EngineCategory.GOOGLE),
    GOOSE_RELAY("goose", "GooseRelay", "GOOSE", false, EngineCategory.GOOGLE),
    FLOW_DRIVER("flow", "FlowDriver", "FLOW", false, EngineCategory.GOOGLE),
    MASTER_DNS("masterdns", "MasterDNS", "MDNS", false, EngineCategory.DNS),
    COTTEN_DNS("cottendns", "CottonDNS", "CDNS", false, EngineCategory.DNS),
    SOAR("soar", "Soar", "SOAR", false, EngineCategory.DNS),
    DNSTT("dnstt", "DNSTT", "DNSTT", false, EngineCategory.DNS),
    NOIZ_DNS("noizdns", "NoizDNS", "NOIZ", false, EngineCategory.DNS),
    VAY_DNS("vaydns", "VayDNS", "VAY", false, EngineCategory.DNS),
    SLIPSTREAM("slipstream", "Slipstream", "SLIP", false, EngineCategory.DNS);

    val isDnsEngine: Boolean get() = category == EngineCategory.DNS

    val binaryBaseName: String?
        get() = when (this) {
            OPENVPN -> null
            SKIRK -> "skirk"
            GOOSE_RELAY -> "gooserelay"
            FLOW_DRIVER -> "flowdriver"
            MASTER_DNS -> "masterdns"
            COTTEN_DNS -> "cottendns"
            SOAR -> "soar"
            // noizdns-client is a drop-in replacement for plain dnstt when -noiz is omitted.
            DNSTT, NOIZ_DNS -> "noizdns"
            VAY_DNS -> "vaydns"
            SLIPSTREAM -> "slipstream"
        }

    companion object {
        fun fromId(id: String?): EngineType =
            entries.firstOrNull { it.id == id } ?: OPENVPN
    }
}
