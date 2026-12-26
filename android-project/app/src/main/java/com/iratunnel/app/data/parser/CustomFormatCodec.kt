package com.iratunnel.app.data.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.Base64

/**
 * Format interne documenté pour les extensions personnalisées IRA TUNNEL :
 * .BASS, .VIVA, .PROPUL, .IRA VIP, .IRA VIP ++, .PINHOU, .OK, .BOSS
 *
 * Un fichier portant l'une de ces extensions n'est JAMAIS accepté sur la seule
 * base de son nom : son contenu doit être décodé et contenir une vraie
 * configuration (VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC ou sing-box JSON)
 * via l'un des trois encodages reconnus :
 * 1) Enveloppe JSON signée par en-tête "IRATUNNEL-V1" (en clair ou encodée en Base64)
 * 2) Contenu Base64 décodable en URI(s) VPN ou JSON sing-box
 * 3) Texte brut UTF-8 contenant une ou plusieurs URI VPN ou un JSON sing-box valide.
 */
object CustomFormatCodec {

    val SUPPORTED_EXTENSIONS = listOf(
        "BASS",
        "VIVA",
        "PROPUL",
        "IRA VIP",
        "IRA VIP ++",
        "PINHOU",
        "OK",
        "BOSS"
    )

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    @Serializable
    data class IraEnvelope(
        val format: String = "IRATUNNEL-V1",
        val extensionTag: String = "IRA VIP",
        val version: Int = 1,
        val name: String = "",
        val payload: String
    )

    fun extractExtensionLabel(fileName: String): String? {
        val upper = fileName.trim().uppercase()
        return SUPPORTED_EXTENSIONS
            .sortedByDescending { it.length }
            .firstOrNull { upper.endsWith(".$it") }
    }

    fun encodeEnvelope(
        extensionTag: String,
        name: String,
        rawPayload: String,
        encodeBase64: Boolean = false
    ): String {
        val normalizedTag = extensionTag.trim().uppercase().let {
            if (it in SUPPORTED_EXTENSIONS) it else "IRA VIP"
        }
        val envelope = IraEnvelope(
            format = "IRATUNNEL-V1",
            extensionTag = normalizedTag,
            version = 1,
            name = name,
            payload = rawPayload
        )
        val rawJson = json.encodeToString(envelope)
        return if (encodeBase64) {
            Base64.getEncoder().encodeToString(rawJson.toByteArray(StandardCharsets.UTF_8))
        } else {
            rawJson
        }
    }

    /**
     * Décode le contenu brut d'un fichier personnalisé vers un payload exploitable
     * (URI(s) ou JSON sing-box), ou lève une IllegalArgumentException si invalide.
     */
    fun decodeCustomContent(rawContent: String, fileName: String? = null): DecodedCustomPayload {
        val trimmed = rawContent.trim()
        require(trimmed.isNotEmpty()) { "Le fichier de configuration est vide." }

        val detectedExt = fileName?.let { extractExtensionLabel(it) }

        // Cas 1 : JSON direct IRATUNNEL-V1, sing-box ou V2Ray/Xray (objet ou tableau)
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            if (trimmed.startsWith("{")) {
                val envelope = runCatching { json.decodeFromString<IraEnvelope>(trimmed) }.getOrNull()
                if (envelope != null && envelope.format == "IRATUNNEL-V1") {
                    require(envelope.payload.isNotBlank()) {
                        "L'enveloppe ${envelope.extensionTag} ne contient aucune charge utile VPN."
                    }
                    return DecodedCustomPayload(
                        payloadText = unwrapNestedPayload(envelope.payload),
                        formatLabel = detectedExt ?: envelope.extensionTag,
                        suggestedName = envelope.name.takeIf { it.isNotBlank() }
                    )
                }
            }
            // Sinon, JSON sing-box ou V2Ray/Xray brut
            return DecodedCustomPayload(
                payloadText = trimmed,
                formatLabel = detectedExt ?: "SINGBOX-JSON",
                suggestedName = null
            )
        }

        // Cas 2 : URI en clair
        if (looksLikeProtocolText(trimmed)) {
            return DecodedCustomPayload(
                payloadText = trimmed,
                formatLabel = detectedExt ?: "URI",
                suggestedName = null
            )
        }

        // Cas 3 : Base64 (enveloppe IRATUNNEL-V1 ou URI/JSON encodé)
        val decodedB64 = tryDecodeBase64(trimmed)
        if (decodedB64 != null) {
            val inner = decodedB64.trim()
            if (inner.startsWith("{")) {
                val envelope = runCatching { json.decodeFromString<IraEnvelope>(inner) }.getOrNull()
                if (envelope != null && envelope.format == "IRATUNNEL-V1") {
                    require(envelope.payload.isNotBlank()) {
                        "L'enveloppe Base64 ${envelope.extensionTag} est vide."
                    }
                    return DecodedCustomPayload(
                        payloadText = unwrapNestedPayload(envelope.payload),
                        formatLabel = detectedExt ?: envelope.extensionTag,
                        suggestedName = envelope.name.takeIf { it.isNotBlank() }
                    )
                }
            }
            if (looksLikeProtocolText(inner) || inner.startsWith("{") || inner.startsWith("[")) {
                return DecodedCustomPayload(
                    payloadText = inner,
                    formatLabel = detectedExt ?: "BASE64",
                    suggestedName = null
                )
            }
        }

        throw IllegalArgumentException(
            "Contenu non reconnu${detectedExt?.let { " pour le format .$it" } ?: ""}. " +
                "Aucune configuration VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC, sing-box JSON ou V2Ray/Xray JSON valide détectée."
        )
    }

    private fun unwrapNestedPayload(payload: String): String {
        val clean = payload.trim()
        if (looksLikeProtocolText(clean) || clean.startsWith("{") || clean.startsWith("[")) return clean
        return tryDecodeBase64(clean)?.trim() ?: clean
    }

    private fun looksLikeProtocolText(text: String): Boolean {
        val lower = text.lowercase()
        return listOf("vless://", "vmess://", "trojan://", "ss://", "hysteria2://", "hy2://", "tuic://")
            .any { lower.contains(it) }
    }

    private fun tryDecodeBase64(input: String): String? {
        val normalized = input.replace("\r", "").replace("\n", "").trim()
        if (normalized.length < 8) return null
        val padded = when (normalized.length % 4) {
            2 -> "$normalized=="
            3 -> "$normalized="
            else -> normalized
        }
        return runCatching {
            String(Base64.getDecoder().decode(padded), StandardCharsets.UTF_8)
        }.getOrNull() ?: runCatching {
            String(Base64.getUrlDecoder().decode(padded), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    data class DecodedCustomPayload(
        val payloadText: String,
        val formatLabel: String,
        val suggestedName: String?
    )
}
