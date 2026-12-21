package com.iratunnel.app

import com.iratunnel.app.data.model.AppSettings
import com.iratunnel.app.data.model.VpnProtocol
import com.iratunnel.app.data.parser.ConfigParser
import com.iratunnel.app.data.parser.CustomFormatCodec
import com.iratunnel.app.data.parser.SecretRedactor
import com.iratunnel.app.data.parser.SingBoxConfigBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ConfigParserTest {

    @Test
    fun parseVlessRealityUri() {
        val uri = "vless://11111111-2222-3333-4444-555555555555@fr.example.com:443?encryption=none&flow=xtls-rprx-vision&security=reality&sni=www.cloudflare.com&fp=chrome&pbk=pubKey123&sid=ab12&type=tcp#France%20Node"
        val profile = ConfigParser.parseSingleUri(uri)
        assertEquals(VpnProtocol.VLESS, profile.protocol)
        assertEquals("fr.example.com", profile.server)
        assertEquals(443, profile.port)
        assertEquals("France Node", profile.name)
        assertEquals("reality", profile.tls.security)
        assertEquals("pubKey123", profile.tls.realityPublicKey)
    }

    @Test
    fun parseVmessBase64Uri() {
        val rawJson = """{"v":"2","ps":"DE-VMess","add":"de.example.com","port":"8443","id":"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee","aid":"0","scy":"auto","net":"ws","host":"cdn.example.com","path":"/ws","tls":"tls","sni":"cdn.example.com"}"""
        val b64 = Base64.getEncoder().encodeToString(rawJson.toByteArray())
        val profile = ConfigParser.parseSingleUri("vmess://$b64")
        assertEquals(VpnProtocol.VMESS, profile.protocol)
        assertEquals("de.example.com", profile.server)
        assertEquals(8443, profile.port)
        assertEquals("ws", profile.transport.type)
        assertTrue(profile.tls.enabled)
    }

    @Test
    fun parseTrojanAndShadowsocks() {
        val trojan = ConfigParser.parseSingleUri("trojan://secretPass@uk.example.com:443?sni=uk.example.com#UK-Trojan")
        assertEquals(VpnProtocol.TROJAN, trojan.protocol)
        assertEquals("secretPass", trojan.password)

        val ssCreds = Base64.getUrlEncoder().withoutPadding().encodeToString("aes-256-gcm:ssPass".toByteArray())
        val ss = ConfigParser.parseSingleUri("ss://$ssCreds@nl.example.com:8388#NL-SS")
        assertEquals(VpnProtocol.SHADOWSOCKS, ss.protocol)
        assertEquals("aes-256-gcm", ss.method)
        assertEquals("ssPass", ss.password)
    }

    @Test
    fun validateCustomExtensionsRejectEmptyPayload() {
        var threw = false
        try {
            ConfigParser.parseBatch("ceci n est pas un tunnel vpn", "faux.BASS")
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)

        val encoded = CustomFormatCodec.encodeEnvelope(
            extensionTag = "IRA VIP ++",
            name = "VIP Node",
            rawPayload = "trojan://pass123@us.example.com:443?sni=us.example.com#US",
            encodeBase64 = true
        )
        val parsed = ConfigParser.parseBatch(encoded, "serveur.IRA VIP ++")
        assertEquals(1, parsed.profiles.size)
        assertEquals("VIP Node", parsed.profiles.first().name)
    }

    @Test
    fun redactorMasksSecretsFromSingBoxConfig() {
        val profile = ConfigParser.parseSingleUri("vless://11111111-2222-3333-4444-555555555555@fr.example.com:443?security=tls&sni=fr.example.com#FR")
        val config = SingBoxConfigBuilder.buildConfig(profile, AppSettings())
        val redacted = SecretRedactor.redact(config)
        assertFalse(redacted.contains("11111111-2222-3333-4444-555555555555"))
        assertTrue(redacted.contains("[MASQUÉ]"))
    }
}
