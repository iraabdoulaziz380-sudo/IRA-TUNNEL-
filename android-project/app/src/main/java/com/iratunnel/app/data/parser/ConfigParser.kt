package com.iratunnel.app.data.parser

import com.iratunnel.app.data.model.ServerProfile
import com.iratunnel.app.data.model.TlsConfig
import com.iratunnel.app.data.model.TransportConfig
import com.iratunnel.app.data.model.VpnProtocol
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Base64

data class ParseBatchResult(
    val profiles: List<ServerProfile>,
    val errors: List<String>
)

object ConfigParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parseBatch(rawInput: String, fileName: String? = null): ParseBatchResult {
        val decoded = CustomFormatCodec.decodeCustomContent(rawInput, fileName)
        val payload = decoded.payloadText.trim()
        val profiles = mutableListOf<ServerProfile>()
        val errors = mutableListOf<String>()

        if (payload.startsWith("{") || payload.startsWith("[")) {
            runCatching {
                parseSingBoxJson(payload, decoded.suggestedName ?: fileName, decoded.formatLabel)
            }.onSuccess { parsed ->
                profiles.addAll(parsed)
            }.onFailure { err ->
                errors.add("JSON sing-box invalide : ${err.message}")
            }
            return ParseBatchResult(profiles, errors)
        }

        val lines = payload.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }

        if (lines.isEmpty()) {
            errors.add("Aucune ligne de configuration trouvée.")
            return ParseBatchResult(profiles, errors)
        }

        lines.forEachIndexed { index, line ->
            runCatching {
                parseSingleUri(line, decoded.formatLabel)
            }.onSuccess { profile ->
                val finalProfile = if (lines.size == 1 && decoded.suggestedName != null) {
                    profile.copy(name = decoded.suggestedName)
                } else {
                    profile
                }
                profiles.add(finalProfile)
            }.onFailure { err ->
                errors.add("Ligne ${index + 1} : ${err.message}")
            }
        }

        return ParseBatchResult(profiles, errors)
    }

    fun parseSingleUri(uriString: String, sourceFormat: String = "URI"): ServerProfile {
        val trimmed = uriString.trim()
        val lower = trimmed.lowercase()
        val profile = when {
            lower.startsWith("vless://") -> parseVless(trimmed, sourceFormat)
            lower.startsWith("vmess://") -> parseVmess(trimmed, sourceFormat)
            lower.startsWith("trojan://") -> parseTrojan(trimmed, sourceFormat)
            lower.startsWith("ss://") -> parseShadowsocks(trimmed, sourceFormat)
            lower.startsWith("hysteria2://") || lower.startsWith("hy2://") -> parseHysteria2(trimmed, sourceFormat)
            lower.startsWith("tuic://") -> parseTuic(trimmed, sourceFormat)
            else -> throw IllegalArgumentException("Protocole non pris en charge (attendu: vless://, vmess://, trojan://, ss://, hysteria2://, tuic://).")
        }
        validateProfile(profile)
        return profile
    }

    fun validateProfile(profile: ServerProfile) {
        if (profile.protocol == VpnProtocol.SINGBOX_JSON) {
            require(!profile.rawSingBoxJson.isNullOrBlank()) { "Le JSON sing-box est vide." }
            val obj = json.parseToJsonElement(profile.rawSingBoxJson).jsonObject
            require(obj.containsKey("outbounds")) { "Le JSON sing-box doit contenir un bloc 'outbounds'." }
            return
        }
        require(profile.server.isNotBlank()) { "Adresse serveur manquante." }
        require(profile.port in 1..65535) { "Port invalide (${profile.port})." }
        when (profile.protocol) {
            VpnProtocol.VLESS, VpnProtocol.VMESS -> require(profile.uuid.isNotBlank()) { "UUID requis pour ${profile.protocol.displayName}." }
            VpnProtocol.TROJAN -> require(profile.password.isNotBlank()) { "Mot de passe requis pour Trojan." }
            VpnProtocol.SHADOWSOCKS -> {
                require(profile.method.isNotBlank()) { "Méthode de chiffrement Shadowsocks requise." }
                require(profile.password.isNotBlank()) { "Mot de passe Shadowsocks requis." }
            }
            VpnProtocol.HYSTERIA2 -> require(profile.password.isNotBlank()) { "Mot de passe requis pour Hysteria2." }
            VpnProtocol.TUIC -> require(profile.uuid.isNotBlank() && profile.password.isNotBlank()) { "UUID et mot de passe requis pour TUIC." }
            VpnProtocol.SINGBOX_JSON -> Unit
        }
    }

    private fun parseVless(uriStr: String, sourceFormat: String): ServerProfile {
        val uri = URI(uriStr)
        val uuid = uri.userInfo ?: throw IllegalArgumentException("UUID manquant dans le lien VLESS.")
        val host = uri.host ?: throw IllegalArgumentException("Hôte manquant dans le lien VLESS.")
        val port = if (uri.port > 0) uri.port else 443
        val params = parseQueryParams(uri.rawQuery)
        val remark = decodeFragment(uri.rawFragment).ifBlank { "$host:$port" }

        val security = params["security"]?.lowercase() ?: "none"
        val transportType = params["type"]?.lowercase() ?: "tcp"

        return ServerProfile(
            name = remark,
            protocol = VpnProtocol.VLESS,
            server = host,
            port = port,
            countryCode = inferCountryCode(remark, host),
            countryName = inferCountryName(remark, host),
            sourceFormat = sourceFormat,
            uuid = uuid,
            flow = params["flow"].orEmpty(),
            transport = TransportConfig(
                type = transportType,
                path = params["path"].orEmpty(),
                host = params["host"].orEmpty(),
                serviceName = params["serviceName"].orEmpty()
            ),
            tls = TlsConfig(
                enabled = security == "tls" || security == "reality",
                security = security,
                sni = params["sni"].orEmpty().ifBlank { params["peer"].orEmpty() },
                alpn = params["alpn"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                fingerprint = params["fp"].orEmpty(),
                allowInsecure = params["allowInsecure"] == "1" || params["allowInsecure"] == "true",
                realityPublicKey = params["pbk"].orEmpty(),
                realityShortId = params["sid"].orEmpty()
            ),
            originalUri = uriStr
        )
    }

    private fun parseVmess(uriStr: String, sourceFormat: String): ServerProfile {
        val rawBody = uriStr.substringAfter("://").trim()
        // Format v2rayN Base64 JSON
        val decodedJson = decodeBase64Flexible(rawBody)
        if (decodedJson != null && decodedJson.trim().startsWith("{")) {
            val obj = json.parseToJsonElement(decodedJson).jsonObject
            val host = obj.str("add")
            val port = obj["port"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: obj["port"]?.jsonPrimitive?.intOrNull
                ?: throw IllegalArgumentException("Port VMess invalide.")
            val uuid = obj.str("id")
            val remark = obj.str("ps").ifBlank { "$host:$port" }
            val tlsVal = obj.str("tls").lowercase()
            val net = obj.str("net").lowercase().ifBlank { "tcp" }

            return ServerProfile(
                name = remark,
                protocol = VpnProtocol.VMESS,
                server = host,
                port = port,
                countryCode = inferCountryCode(remark, host),
                countryName = inferCountryName(remark, host),
                sourceFormat = sourceFormat,
                uuid = uuid,
                alterId = obj["aid"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                securityCipher = obj.str("scy").ifBlank { "auto" },
                transport = TransportConfig(
                    type = net,
                    path = obj.str("path"),
                    host = obj.str("host"),
                    serviceName = obj.str("path")
                ),
                tls = TlsConfig(
                    enabled = tlsVal == "tls",
                    security = if (tlsVal == "tls") "tls" else "none",
                    sni = obj.str("sni").ifBlank { obj.str("host") },
                    alpn = obj.str("alpn").split(",").map { it.trim() }.filter { it.isNotEmpty() },
                    fingerprint = obj.str("fp"),
                    allowInsecure = obj.str("insecure") == "1"
                ),
                originalUri = uriStr
            )
        }

        // Format URI standard vmess://uuid@host:port?...
        val uri = URI(uriStr)
        val uuid = uri.userInfo ?: throw IllegalArgumentException("UUID VMess manquant.")
        val host = uri.host ?: throw IllegalArgumentException("Hôte VMess manquant.")
        val port = if (uri.port > 0) uri.port else 443
        val params = parseQueryParams(uri.rawQuery)
        val remark = decodeFragment(uri.rawFragment).ifBlank { "$host:$port" }
        val security = params["security"]?.lowercase() ?: "none"

        return ServerProfile(
            name = remark,
            protocol = VpnProtocol.VMESS,
            server = host,
            port = port,
            countryCode = inferCountryCode(remark, host),
            countryName = inferCountryName(remark, host),
            sourceFormat = sourceFormat,
            uuid = uuid,
            securityCipher = params["encryption"] ?: "auto",
            transport = TransportConfig(
                type = params["type"]?.lowercase() ?: "tcp",
                path = params["path"].orEmpty(),
                host = params["host"].orEmpty(),
                serviceName = params["serviceName"].orEmpty()
            ),
            tls = TlsConfig(
                enabled = security == "tls",
                security = security,
                sni = params["sni"].orEmpty(),
                fingerprint = params["fp"].orEmpty()
            ),
            originalUri = uriStr
        )
    }

    private fun parseTrojan(uriStr: String, sourceFormat: String): ServerProfile {
        val uri = URI(uriStr)
        val password = uri.userInfo?.let { urlDecode(it) }
            ?: throw IllegalArgumentException("Mot de passe Trojan manquant.")
        val host = uri.host ?: throw IllegalArgumentException("Hôte Trojan manquant.")
        val port = if (uri.port > 0) uri.port else 443
        val params = parseQueryParams(uri.rawQuery)
        val remark = decodeFragment(uri.rawFragment).ifBlank { "$host:$port" }
        val security = params["security"]?.lowercase() ?: "tls"

        return ServerProfile(
            name = remark,
            protocol = VpnProtocol.TROJAN,
            server = host,
            port = port,
            countryCode = inferCountryCode(remark, host),
            countryName = inferCountryName(remark, host),
            sourceFormat = sourceFormat,
            password = password,
            transport = TransportConfig(
                type = params["type"]?.lowercase() ?: "tcp",
                path = params["path"].orEmpty(),
                host = params["host"].orEmpty(),
                serviceName = params["serviceName"].orEmpty()
            ),
            tls = TlsConfig(
                enabled = security != "none",
                security = security,
                sni = params["sni"].orEmpty().ifBlank { params["peer"].orEmpty() },
                alpn = params["alpn"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                fingerprint = params["fp"].orEmpty(),
                allowInsecure = params["allowInsecure"] == "1" || params["allowInsecure"] == "true"
            ),
            originalUri = uriStr
        )
    }

    private fun parseShadowsocks(uriStr: String, sourceFormat: String): ServerProfile {
        val withoutScheme = uriStr.substringAfter("://")
        val fragmentPart = withoutScheme.substringAfter("#", "")
        val remark = urlDecode(fragmentPart).trim()
        val mainPart = withoutScheme.substringBefore("#").substringBefore("?")

        val method: String
        val password: String
        val host: String
        val port: Int

        if (mainPart.contains("@")) {
            // SIP002 : ss://userinfo@host:port
            val userInfoRaw = mainPart.substringBefore("@")
            val hostPort = mainPart.substringAfter("@")
            val decodedUserInfo = if (userInfoRaw.contains(":")) {
                userInfoRaw
            } else {
                decodeBase64Flexible(userInfoRaw) ?: throw IllegalArgumentException("Identifiants Shadowsocks Base64 invalides.")
            }
            method = decodedUserInfo.substringBefore(":")
            password = decodedUserInfo.substringAfter(":")
            val parsedHostPort = splitHostPort(hostPort)
            host = parsedHostPort.first
            port = parsedHostPort.second
        } else {
            // Legacy : ss://base64(method:password@host:port)
            val decoded = decodeBase64Flexible(mainPart)
                ?: throw IllegalArgumentException("Lien Shadowsocks Base64 invalide.")
            val userInfo = decoded.substringBeforeLast("@")
            val hostPort = decoded.substringAfterLast("@")
            method = userInfo.substringBefore(":")
            password = userInfo.substringAfter(":")
            val parsedHostPort = splitHostPort(hostPort)
            host = parsedHostPort.first
            port = parsedHostPort.second
        }

        val finalName = remark.ifBlank { "$host:$port" }
        return ServerProfile(
            name = finalName,
            protocol = VpnProtocol.SHADOWSOCKS,
            server = host,
            port = port,
            countryCode = inferCountryCode(finalName, host),
            countryName = inferCountryName(finalName, host),
            sourceFormat = sourceFormat,
            method = method,
            password = password,
            originalUri = uriStr
        )
    }

    private fun parseHysteria2(uriStr: String, sourceFormat: String): ServerProfile {
        val normalized = if (uriStr.lowercase().startsWith("hy2://")) {
            "hysteria2://" + uriStr.substringAfter("://")
        } else uriStr
        val uri = URI(normalized)
        val password = uri.userInfo?.let { urlDecode(it) }
            ?: throw IllegalArgumentException("Mot de passe Hysteria2 manquant.")
        val host = uri.host ?: throw IllegalArgumentException("Hôte Hysteria2 manquant.")
        val port = if (uri.port > 0) uri.port else 443
        val params = parseQueryParams(uri.rawQuery)
        val remark = decodeFragment(uri.rawFragment).ifBlank { "$host:$port" }

        return ServerProfile(
            name = remark,
            protocol = VpnProtocol.HYSTERIA2,
            server = host,
            port = port,
            countryCode = inferCountryCode(remark, host),
            countryName = inferCountryName(remark, host),
            sourceFormat = sourceFormat,
            password = password,
            obfsType = params["obfs"].orEmpty(),
            obfsPassword = params["obfs-password"].orEmpty(),
            upMbps = params["upmbps"]?.toIntOrNull(),
            downMbps = params["downmbps"]?.toIntOrNull(),
            tls = TlsConfig(
                enabled = true,
                security = "tls",
                sni = params["sni"].orEmpty(),
                allowInsecure = params["insecure"] == "1" || params["allowInsecure"] == "1"
            ),
            originalUri = uriStr
        )
    }

    private fun parseTuic(uriStr: String, sourceFormat: String): ServerProfile {
        val uri = URI(uriStr)
        val userInfo = uri.userInfo ?: throw IllegalArgumentException("Identifiants TUIC manquants.")
        val uuid = userInfo.substringBefore(":")
        val password = urlDecode(userInfo.substringAfter(":", ""))
        val host = uri.host ?: throw IllegalArgumentException("Hôte TUIC manquant.")
        val port = if (uri.port > 0) uri.port else 443
        val params = parseQueryParams(uri.rawQuery)
        val remark = decodeFragment(uri.rawFragment).ifBlank { "$host:$port" }

        return ServerProfile(
            name = remark,
            protocol = VpnProtocol.TUIC,
            server = host,
            port = port,
            countryCode = inferCountryCode(remark, host),
            countryName = inferCountryName(remark, host),
            sourceFormat = sourceFormat,
            uuid = uuid,
            password = password,
            congestionControl = params["congestion_control"] ?: "bbr",
            udpRelayMode = params["udp_relay_mode"] ?: "native",
            tls = TlsConfig(
                enabled = true,
                security = "tls",
                sni = params["sni"].orEmpty(),
                alpn = params["alpn"]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty(),
                allowInsecure = params["allow_insecure"] == "1" || params["allowInsecure"] == "1"
            ),
            originalUri = uriStr
        )
    }

    private fun parseSingBoxJson(
        rawJson: String,
        suggestedName: String?,
        sourceFormat: String
    ): List<ServerProfile> {
        val root = json.parseToJsonElement(rawJson).jsonObject
        val outbounds = root["outbounds"]?.jsonArray
            ?: throw IllegalArgumentException("Champ 'outbounds' requis dans le JSON sing-box.")
        val proxyOutbound = outbounds.firstOrNull { element ->
            val type = element.jsonObject["type"]?.jsonPrimitive?.contentOrNull?.lowercase()
            type in setOf("vless", "vmess", "trojan", "shadowsocks", "hysteria2", "tuic")
        }?.jsonObject ?: throw IllegalArgumentException("Aucun outbound VPN compatible trouvé (vless, vmess, trojan, shadowsocks, hysteria2, tuic).")

        val typeStr = proxyOutbound.str("type").lowercase()
        val protocol = when (typeStr) {
            "vless" -> VpnProtocol.VLESS
            "vmess" -> VpnProtocol.VMESS
            "trojan" -> VpnProtocol.TROJAN
            "shadowsocks" -> VpnProtocol.SHADOWSOCKS
            "hysteria2" -> VpnProtocol.HYSTERIA2
            "tuic" -> VpnProtocol.TUIC
            else -> VpnProtocol.SINGBOX_JSON
        }
        val server = proxyOutbound.str("server")
        val port = proxyOutbound["server_port"]?.jsonPrimitive?.intOrNull ?: 443
        val tagName = suggestedName?.takeIf { it.isNotBlank() }
            ?: proxyOutbound.str("tag").takeIf { it.isNotBlank() && it != "proxy" }
            ?: "$server:$port"

        return listOf(
            ServerProfile(
                name = tagName,
                protocol = VpnProtocol.SINGBOX_JSON,
                server = server,
                port = port,
                countryCode = inferCountryCode(tagName, server),
                countryName = inferCountryName(tagName, server) ?: protocol.displayName,
                sourceFormat = sourceFormat,
                rawSingBoxJson = rawJson
            )
        )
    }

    fun exportToUri(profile: ServerProfile): String {
        if (profile.originalUri.isNotBlank()) return profile.originalUri
        return when (profile.protocol) {
            VpnProtocol.VLESS -> {
                val q = buildList {
                    add("encryption=none")
                    if (profile.flow.isNotBlank()) add("flow=${profile.flow}")
                    add("type=${profile.transport.type}")
                    if (profile.transport.path.isNotBlank()) add("path=${urlEncode(profile.transport.path)}")
                    if (profile.transport.host.isNotBlank()) add("host=${urlEncode(profile.transport.host)}")
                    if (profile.transport.serviceName.isNotBlank()) add("serviceName=${urlEncode(profile.transport.serviceName)}")
                    add("security=${profile.tls.security}")
                    if (profile.tls.sni.isNotBlank()) add("sni=${profile.tls.sni}")
                    if (profile.tls.fingerprint.isNotBlank()) add("fp=${profile.tls.fingerprint}")
                    if (profile.tls.realityPublicKey.isNotBlank()) add("pbk=${profile.tls.realityPublicKey}")
                    if (profile.tls.realityShortId.isNotBlank()) add("sid=${profile.tls.realityShortId}")
                }.joinToString("&")
                "vless://${profile.uuid}@${profile.server}:${profile.port}?$q#${urlEncode(profile.name)}"
            }
            VpnProtocol.TROJAN -> {
                val q = buildList {
                    add("type=${profile.transport.type}")
                    if (profile.tls.sni.isNotBlank()) add("sni=${profile.tls.sni}")
                    if (profile.transport.path.isNotBlank()) add("path=${urlEncode(profile.transport.path)}")
                    if (profile.transport.host.isNotBlank()) add("host=${urlEncode(profile.transport.host)}")
                }.joinToString("&")
                "trojan://${urlEncode(profile.password)}@${profile.server}:${profile.port}?$q#${urlEncode(profile.name)}"
            }
            VpnProtocol.SHADOWSOCKS -> {
                val creds = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    "${profile.method}:${profile.password}".toByteArray(StandardCharsets.UTF_8)
                )
                "ss://$creds@${profile.server}:${profile.port}#${urlEncode(profile.name)}"
            }
            VpnProtocol.VMESS -> {
                val jsonBody = """{"v":"2","ps":"${profile.name}","add":"${profile.server}","port":"${profile.port}","id":"${profile.uuid}","aid":"${profile.alterId}","scy":"${profile.securityCipher}","net":"${profile.transport.type}","host":"${profile.transport.host}","path":"${profile.transport.path}","tls":"${if (profile.tls.enabled) "tls" else ""}","sni":"${profile.tls.sni}"}"""
                val b64 = Base64.getEncoder().encodeToString(jsonBody.toByteArray(StandardCharsets.UTF_8))
                "vmess://$b64"
            }
            VpnProtocol.HYSTERIA2 -> {
                val q = buildList {
                    if (profile.tls.sni.isNotBlank()) add("sni=${profile.tls.sni}")
                    if (profile.obfsType.isNotBlank()) add("obfs=${profile.obfsType}")
                    if (profile.obfsPassword.isNotBlank()) add("obfs-password=${urlEncode(profile.obfsPassword)}")
                    if (profile.tls.allowInsecure) add("insecure=1")
                }.joinToString("&")
                "hysteria2://${urlEncode(profile.password)}@${profile.server}:${profile.port}?$q#${urlEncode(profile.name)}"
            }
            VpnProtocol.TUIC -> {
                val q = buildList {
                    add("congestion_control=${profile.congestionControl}")
                    add("udp_relay_mode=${profile.udpRelayMode}")
                    if (profile.tls.sni.isNotBlank()) add("sni=${profile.tls.sni}")
                }.joinToString("&")
                "tuic://${profile.uuid}:${urlEncode(profile.password)}@${profile.server}:${profile.port}?$q#${urlEncode(profile.name)}"
            }
            VpnProtocol.SINGBOX_JSON -> profile.rawSingBoxJson.orEmpty()
        }
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&")
            .mapNotNull { pair ->
                val idx = pair.indexOf('=')
                if (idx <= 0) null
                else urlDecode(pair.substring(0, idx)) to urlDecode(pair.substring(idx + 1))
            }.toMap()
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int> {
        return if (hostPort.startsWith("[")) {
            val endBracket = hostPort.indexOf(']')
            val h = hostPort.substring(1, endBracket)
            val p = hostPort.substring(endBracket + 2).toIntOrNull() ?: 443
            h to p
        } else {
            val idx = hostPort.lastIndexOf(':')
            val h = hostPort.substring(0, idx)
            val p = hostPort.substring(idx + 1).toIntOrNull() ?: 443
            h to p
        }
    }

    private fun decodeBase64Flexible(input: String): String? {
        val clean = input.replace("\r", "").replace("\n", "").trim()
        val padded = when (clean.length % 4) {
            2 -> "$clean=="
            3 -> "$clean="
            else -> clean
        }
        return runCatching {
            String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8)
        }.getOrNull() ?: runCatching {
            String(Base64.getUrlDecoder().decode(padded), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    private fun decodeFragment(rawFragment: String?): String {
        if (rawFragment.isNullOrBlank()) return ""
        return urlDecode(rawFragment)
    }

    private fun urlDecode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun urlEncode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun JsonObject.str(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull.orEmpty()

    private val countryKeywords = listOf(
        Triple(listOf("FR", "FRANCE", "PARIS", "MARSEILLE", "🇫🇷"), "FR", "France"),
        Triple(listOf("DE", "GERMANY", "ALLEMAGNE", "FRANKFURT", "BERLIN", "🇩🇪"), "DE", "Allemagne"),
        Triple(listOf("US", "USA", "UNITED STATES", "NEW YORK", "MIAMI", "LOS ANGELES", "🇺🇸"), "US", "États-Unis"),
        Triple(listOf("UK", "GB", "LONDON", "ROYAUME-UNI", "🇬🇧"), "GB", "Royaume-Uni"),
        Triple(listOf("NL", "NETHERLANDS", "AMSTERDAM", "🇳🇱"), "NL", "Pays-Bas"),
        Triple(listOf("CA", "CANADA", "TORONTO", "MONTREAL", "🇨🇦"), "CA", "Canada"),
        Triple(listOf("SG", "SINGAPORE", "🇸🇬"), "SG", "Singapour"),
        Triple(listOf("JP", "JAPAN", "TOKYO", "🇯🇵"), "JP", "Japon"),
        Triple(listOf("CH", "SWITZERLAND", "ZURICH", "🇨🇭"), "CH", "Suisse"),
        Triple(listOf("CI", "ABIDJAN", "COTE D'IVOIRE", "🇨🇮"), "CI", "Côte d'Ivoire"),
        Triple(listOf("SN", "DAKAR", "SENEGAL", "🇸🇳"), "SN", "Sénégal"),
        Triple(listOf("MA", "MAROC", "CASABLANCA", "🇲🇦"), "MA", "Maroc")
    )

    fun inferCountryCode(name: String, host: String): String? {
        val haystack = "${name.uppercase()} ${host.uppercase()}"
        return countryKeywords.firstOrNull { (keys, _, _) ->
            keys.any { k -> haystack.contains(k) }
        }?.second
    }

    fun inferCountryName(name: String, host: String): String? {
        val haystack = "${name.uppercase()} ${host.uppercase()}"
        return countryKeywords.firstOrNull { (keys, _, _) ->
            keys.any { k -> haystack.contains(k) }
        }?.third
    }
}
