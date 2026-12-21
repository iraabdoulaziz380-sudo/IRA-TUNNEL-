package com.iratunnel.app.data.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class VpnProtocol(val displayName: String) {
    VLESS("VLESS"),
    VMESS("VMess"),
    TROJAN("Trojan"),
    SHADOWSOCKS("Shadowsocks"),
    HYSTERIA2("Hysteria2"),
    TUIC("TUIC"),
    SINGBOX_JSON("sing-box JSON")
}

@Serializable
data class TransportConfig(
    val type: String = "tcp", // tcp, ws, grpc, http, httpupgrade
    val path: String = "",
    val host: String = "",
    val serviceName: String = ""
)

@Serializable
data class TlsConfig(
    val enabled: Boolean = false,
    val security: String = "none", // none, tls, reality
    val sni: String = "",
    val alpn: List<String> = emptyList(),
    val fingerprint: String = "",
    val allowInsecure: Boolean = false,
    val realityPublicKey: String = "",
    val realityShortId: String = ""
)

@Serializable
data class ServerProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: VpnProtocol,
    val server: String,
    val port: Int,
    val countryCode: String? = null,
    val countryName: String? = null,
    val isFavorite: Boolean = false,
    val lastLatencyMs: Long? = null,
    val sourceFormat: String = "URI",
    val createdAt: Long = System.currentTimeMillis(),

    // Credentials (jamais journalisés en clair)
    val uuid: String = "",
    val password: String = "",
    val method: String = "", // Shadowsocks cipher
    val alterId: Int = 0,
    val securityCipher: String = "auto", // VMess security
    val flow: String = "", // VLESS flow (ex: xtls-rprx-vision)

    // Transport & TLS
    val transport: TransportConfig = TransportConfig(),
    val tls: TlsConfig = TlsConfig(),

    // Hysteria2 / TUIC
    val obfsType: String = "",
    val obfsPassword: String = "",
    val upMbps: Int? = null,
    val downMbps: Int? = null,
    val congestionControl: String = "bbr",
    val udpRelayMode: String = "native",

    // JSON brut si importé en format sing-box complet
    val rawSingBoxJson: String? = null,
    val originalUri: String = ""
)

enum class TunnelState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    DISCONNECTING,
    ERROR
}

data class TunnelStats(
    val state: TunnelState = TunnelState.DISCONNECTED,
    val connectedSinceMillis: Long? = null,
    val uplinkBytesPerSec: Long = 0L,
    val downlinkBytesPerSec: Long = 0L,
    val uplinkTotalBytes: Long = 0L,
    val downlinkTotalBytes: Long = 0L,
    val publicIp: String? = null,
    val errorMessage: String? = null
)

@Serializable
data class ConnectionLogEntry(
    val id: String = UUID.randomUUID().toString(),
    val serverName: String,
    val protocol: String,
    val connectedAt: Long,
    val disconnectedAt: Long? = null,
    val status: String,
    val errorMessage: String? = null
)

@Serializable
data class AppSettings(
    val darkTheme: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val autoReconnect: Boolean = true,
    val dnsLeakProtection: Boolean = true,
    val dohServer: String = "https://1.1.1.1/dns-query",
    val ipv6Enabled: Boolean = false,
    val mtu: Int = 1500,
    val splitTunnelEnabled: Boolean = false,
    val splitTunnelMode: String = "exclude", // "exclude" ou "include"
    val splitTunnelPackages: Set<String> = emptySet()
)
