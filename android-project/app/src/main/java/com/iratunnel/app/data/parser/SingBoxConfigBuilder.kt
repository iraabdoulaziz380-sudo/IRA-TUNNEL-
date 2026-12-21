package com.iratunnel.app.data.parser

import com.iratunnel.app.data.model.AppSettings
import com.iratunnel.app.data.model.ServerProfile
import com.iratunnel.app.data.model.VpnProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

object SingBoxConfigBuilder {

    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    /**
     * Génère la configuration JSON sing-box complète (v1.12+/v1.14.x) à injecter
     * dans libbox CommandServer.startOrReloadService().
     */
    fun buildConfig(profile: ServerProfile, settings: AppSettings): String {
        if (profile.protocol == VpnProtocol.SINGBOX_JSON && !profile.rawSingBoxJson.isNullOrBlank()) {
            return normalizeImportedSingBoxJson(profile.rawSingBoxJson, settings)
        }

        val root = buildJsonObject {
            putJsonObject("log") {
                put("level", "info")
                put("timestamp", true)
            }
            putJsonObject("dns") {
                putJsonArray("servers") {
                    add(buildJsonObject {
                        put("tag", "proxy-dns")
                        put("type", if (settings.dohServer.startsWith("https://")) "https" else "tls")
                        val cleanUrl = settings.dohServer
                            .removePrefix("https://")
                            .removePrefix("tls://")
                        val hostOnly = cleanUrl.substringBefore("/")
                        val pathOnly = "/" + cleanUrl.substringAfter("/", "dns-query")
                        put("server", hostOnly)
                        if (settings.dohServer.startsWith("https://")) {
                            put("path", pathOnly)
                        }
                        put("detour", "proxy")
                    })
                    add(buildJsonObject {
                        put("tag", "local-dns")
                        put("type", "local")
                    })
                }
                putJsonArray("rules") {
                    add(buildJsonObject {
                        put("outbound", "any")
                        put("server", "local-dns")
                    })
                }
                put("final", "proxy-dns")
                put("strategy", if (settings.ipv6Enabled) "prefer_ipv4" else "ipv4_only")
            }
            putJsonArray("inbounds") {
                add(buildTunInbound(settings))
            }
            putJsonArray("outbounds") {
                add(buildProxyOutbound(profile))
                add(buildJsonObject {
                    put("type", "direct")
                    put("tag", "direct")
                })
            }
            putJsonObject("route") {
                putJsonArray("rules") {
                    add(buildJsonObject {
                        put("action", "sniff")
                    })
                    add(buildJsonObject {
                        put("protocol", "dns")
                        put("action", "hijack-dns")
                    })
                    add(buildJsonObject {
                        put("ip_is_private", true)
                        put("outbound", "direct")
                    })
                }
                put("auto_detect_interface", true)
                put("default_domain_resolver", "local-dns")
                put("final", "proxy")
            }
        }
        return prettyJson.encodeToString(JsonObject.serializer(), root)
    }

    private fun buildTunInbound(settings: AppSettings): JsonObject = buildJsonObject {
        put("type", "tun")
        put("tag", "tun-in")
        putJsonArray("address") {
            add(JsonPrimitive("172.19.0.1/30"))
            if (settings.ipv6Enabled) {
                add(JsonPrimitive("fdfe:dcba:9876::1/126"))
            }
        }
        put("mtu", settings.mtu.coerceIn(1280, 9000))
        put("auto_route", true)
        put("strict_route", settings.dnsLeakProtection)
        put("stack", "mixed")
    }

    private fun buildProxyOutbound(profile: ServerProfile): JsonObject = buildJsonObject {
        put("tag", "proxy")
        put("server", profile.server)
        put("server_port", profile.port)

        when (profile.protocol) {
            VpnProtocol.VLESS -> {
                put("type", "vless")
                put("uuid", profile.uuid)
                if (profile.flow.isNotBlank()) put("flow", profile.flow)
                putTransportIfNeeded(profile)
                putTlsIfEnabled(profile)
            }
            VpnProtocol.VMESS -> {
                put("type", "vmess")
                put("uuid", profile.uuid)
                put("security", profile.securityCipher.ifBlank { "auto" })
                put("alter_id", profile.alterId)
                putTransportIfNeeded(profile)
                putTlsIfEnabled(profile)
            }
            VpnProtocol.TROJAN -> {
                put("type", "trojan")
                put("password", profile.password)
                putTransportIfNeeded(profile)
                putTlsIfEnabled(profile, forceTls = true)
            }
            VpnProtocol.SHADOWSOCKS -> {
                put("type", "shadowsocks")
                put("method", profile.method)
                put("password", profile.password)
            }
            VpnProtocol.HYSTERIA2 -> {
                put("type", "hysteria2")
                put("password", profile.password)
                profile.upMbps?.let { put("up_mbps", it) }
                profile.downMbps?.let { put("down_mbps", it) }
                if (profile.obfsType.isNotBlank()) {
                    putJsonObject("obfs") {
                        put("type", profile.obfsType)
                        put("password", profile.obfsPassword)
                    }
                }
                putTlsIfEnabled(profile, forceTls = true)
            }
            VpnProtocol.TUIC -> {
                put("type", "tuic")
                put("uuid", profile.uuid)
                put("password", profile.password)
                put("congestion_control", profile.congestionControl.ifBlank { "bbr" })
                put("udp_relay_mode", profile.udpRelayMode.ifBlank { "native" })
                putTlsIfEnabled(profile, forceTls = true)
            }
            VpnProtocol.SINGBOX_JSON -> Unit
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putTransportIfNeeded(profile: ServerProfile) {
        val type = profile.transport.type.lowercase()
        if (type == "tcp" || type.isBlank()) return
        putJsonObject("transport") {
            put("type", type)
            when (type) {
                "ws" -> {
                    if (profile.transport.path.isNotBlank()) put("path", profile.transport.path)
                    if (profile.transport.host.isNotBlank()) {
                        putJsonObject("headers") {
                            put("Host", profile.transport.host)
                        }
                    }
                }
                "grpc" -> {
                    if (profile.transport.serviceName.isNotBlank()) {
                        put("service_name", profile.transport.serviceName)
                    }
                }
                "http", "httpupgrade" -> {
                    if (profile.transport.host.isNotBlank()) {
                        if (type == "httpupgrade") {
                            put("host", profile.transport.host)
                        } else {
                            putJsonArray("host") { add(JsonPrimitive(profile.transport.host)) }
                        }
                    }
                    if (profile.transport.path.isNotBlank()) put("path", profile.transport.path)
                }
            }
        }
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putTlsIfEnabled(
        profile: ServerProfile,
        forceTls: Boolean = false
    ) {
        val tls = profile.tls
        if (!tls.enabled && !forceTls && tls.security != "tls" && tls.security != "reality") return
        putJsonObject("tls") {
            put("enabled", true)
            if (tls.sni.isNotBlank()) put("server_name", tls.sni)
            if (tls.allowInsecure) put("insecure", true)
            if (tls.alpn.isNotEmpty()) {
                putJsonArray("alpn") {
                    tls.alpn.forEach { add(JsonPrimitive(it)) }
                }
            }
            if (tls.fingerprint.isNotBlank()) {
                putJsonObject("utls") {
                    put("enabled", true)
                    put("fingerprint", tls.fingerprint)
                }
            }
            if (tls.security == "reality" || tls.realityPublicKey.isNotBlank()) {
                putJsonObject("reality") {
                    put("enabled", true)
                    put("public_key", tls.realityPublicKey)
                    if (tls.realityShortId.isNotBlank()) put("short_id", tls.realityShortId)
                }
            }
        }
    }

    private fun normalizeImportedSingBoxJson(raw: String, settings: AppSettings): String {
        val parsed = prettyJson.parseToJsonElement(raw).jsonObject.toMutableMap()
        if (!parsed.containsKey("inbounds")) {
            parsed["inbounds"] = JsonArray(listOf(buildTunInbound(settings)))
        }
        return prettyJson.encodeToString(JsonObject.serializer(), JsonObject(parsed))
    }
}

object SecretRedactor {
    private val secretPatterns = listOf(
        Regex("""("uuid"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE),
        Regex("""("password"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE),
        Regex("""("private_key"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE),
        Regex("""("public_key"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE),
        Regex("""("short_id"\s*:\s*")[^"]+(")""", RegexOption.IGNORE_CASE),
        Regex("""(vless|vmess|trojan|ss|hysteria2|hy2|tuic)://[^\s"']+""", RegexOption.IGNORE_CASE)
    )

    fun redact(text: String): String {
        var sanitized = text
        for (i in 0 until secretPatterns.size - 1) {
            sanitized = secretPatterns[i].replace(sanitized) { m ->
                "${m.groupValues[1]}[MASQUÉ]${m.groupValues[2]}"
            }
        }
        sanitized = secretPatterns.last().replace(sanitized) { m ->
            "${m.groupValues[1]}://[URI_MASQUÉE]"
        }
        return sanitized
    }
}
