package com.example.vpnclient.parser

import android.net.Uri
import android.util.Base64
import com.example.vpnclient.model.ParsedProfile
import com.example.vpnclient.model.Protocol
import org.json.JSONObject

object LinkParser {

    fun parse(input: String): ParsedProfile? {
        val raw = input.trim()
        return try {
            when {
                raw.startsWith("vless://") -> parseUriLink(raw, Protocol.VLESS)
                raw.startsWith("trojan://") -> parseUriLink(raw, Protocol.TROJAN)
                raw.startsWith("vmess://") -> parseVmess(raw)
                raw.startsWith("ss://") -> parseShadowsocks(raw)
                raw.startsWith("{") -> ParsedProfile("Custom JSON", Protocol.RAW_JSON, "", 0, emptyMap(), raw)
                raw.contains("[Interface]") && raw.contains("[Peer]") -> parseWireGuard(raw)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun parseMany(text: String): List<ParsedProfile> {
        val body = text.trim()
        val decoded = if (!body.contains("://") && !body.startsWith("{") && !body.contains("[Interface]")) {
            runCatching { String(b64(body)) }.getOrDefault(body)
        } else body
        if (decoded.contains("[Interface]")) {
            return listOfNotNull(parse(decoded))
        }
        return decoded.lines().mapNotNull { line ->
            line.takeIf { it.isNotBlank() }?.let(::parse)
        }
    }

    private fun parseUriLink(raw: String, protocol: Protocol): ParsedProfile {
        val uri = Uri.parse(raw)
        val params = mutableMapOf<String, String>()
        uri.queryParameterNames.forEach { k ->
            uri.getQueryParameter(k)?.let { params[k] = it }
        }
        val id = uri.userInfo ?: error("no user info")
        if (protocol == Protocol.VLESS) params["uuid"] = id else params["password"] = id
        return ParsedProfile(
            name = uri.fragment ?: "${protocol.name} ${uri.host}",
            protocol = protocol,
            server = uri.host ?: error("no host"),
            port = if (uri.port > 0) uri.port else 443,
            params = params,
            raw = raw
        )
    }

    private fun parseVmess(raw: String): ParsedProfile {
        val json = JSONObject(String(b64(raw.removePrefix("vmess://"))))
        val params = mutableMapOf<String, String>()
        json.keys().forEach { k -> params[k] = json.optString(k) }
        params["uuid"] = json.getString("id")
        return ParsedProfile(
            name = json.optString("ps").ifBlank { "VMess ${json.getString("add")}" },
            protocol = Protocol.VMESS,
            server = json.getString("add"),
            port = json.getString("port").toInt(),
            params = params,
            raw = raw
        )
    }

    private fun parseShadowsocks(raw: String): ParsedProfile {
        val uri = Uri.parse(raw)
        val name = uri.fragment
        val method: String
        val password: String
        val host: String
        val port: Int

        if (uri.host != null && uri.userInfo != null) {
            val info = uri.userInfo!!
            val creds = if (info.contains(":")) info else String(b64(info))
            method = creds.substringBefore(":")
            password = creds.substringAfter(":")
            host = uri.host!!
            port = uri.port
        } else {
            val body = raw.removePrefix("ss://").substringBefore("#")
            val decoded = String(b64(body))
            val creds = decoded.substringBeforeLast("@")
            val addr = decoded.substringAfterLast("@")
            method = creds.substringBefore(":")
            password = creds.substringAfter(":")
            host = addr.substringBeforeLast(":")
            port = addr.substringAfterLast(":").toInt()
        }
        return ParsedProfile(
            name = name ?: "SS $host",
            protocol = Protocol.SHADOWSOCKS,
            server = host,
            port = port,
            params = mapOf("method" to method, "password" to password),
            raw = raw
        )
    }

    private fun parseWireGuard(raw: String): ParsedProfile {
        val endpoint = Regex("(?im)^\\s*Endpoint\\s*=\\s*(.+)$")
            .find(raw)?.groupValues?.get(1)?.trim()
            ?: error("no endpoint")
        return ParsedProfile(
            name = "WireGuard ${endpoint.substringBeforeLast(":")}",
            protocol = Protocol.WIREGUARD,
            server = endpoint.substringBeforeLast(":"),
            port = endpoint.substringAfterLast(":").toInt(),
            params = emptyMap(),
            raw = raw
        )
    }

    private fun b64(s: String): ByteArray {
        val n = s.trim().replace('-', '+').replace('_', '/')
        val padded = n + "=".repeat((4 - n.length % 4) % 4)
        return Base64.decode(padded, Base64.DEFAULT)
    }
}
