package com.example.vpnclient.vpn

import com.example.vpnclient.model.ParsedProfile
import com.example.vpnclient.model.Protocol
import org.json.JSONArray
import org.json.JSONObject

object ConfigBuilder {

    fun build(p: ParsedProfile): String {
        if (p.protocol == Protocol.RAW_JSON) return p.raw

        val root = JSONObject()
        root.put("log", JSONObject().put("level", "warn"))
        root.put("dns", dns())
        root.put("inbounds", JSONArray().put(tun()))

        val outbounds = JSONArray()
        if (p.protocol == Protocol.WIREGUARD) {
            root.put("endpoints", JSONArray().put(wireguard(p.raw)))
        } else {
            outbounds.put(outbound(p))
        }
        outbounds.put(JSONObject().put("type", "direct").put("tag", "direct"))
        root.put("outbounds", outbounds)
        root.put("route", route())
        return root.toString()
    }

    private fun dns(): JSONObject = JSONObject()
        .put(
            "servers", JSONArray()
                .put(
                    JSONObject().put("type", "https").put("tag", "dns-remote")
                        .put("server", "1.1.1.1").put("detour", "proxy")
                )
                .put(
                    JSONObject().put("type", "udp").put("tag", "dns-direct")
                        .put("server", "77.88.8.8")
                )
        )
        .put("final", "dns-remote")

    private fun tun(): JSONObject = JSONObject()
        .put("type", "tun")
        .put("tag", "tun-in")
        .put("address", JSONArray().put("172.19.0.1/30").put("fdfe:dcba:9876::1/126"))
        .put("mtu", 9000)
        .put("auto_route", true)

    private fun route(): JSONObject = JSONObject()
        .put("auto_detect_interface", true)
        .put("default_domain_resolver", "dns-direct")
        .put("final", "proxy")
        .put(
            "rules", JSONArray()
                .put(JSONObject().put("action", "sniff"))
                .put(JSONObject().put("protocol", "dns").put("action", "hijack-dns"))
                .put(JSONObject().put("ip_is_private", true).put("outbound", "direct"))
        )

    private fun outbound(p: ParsedProfile): JSONObject {
        val q = p.params
        val o = JSONObject()
            .put("tag", "proxy")
            .put("server", p.server)
            .put("server_port", p.port)

        when (p.protocol) {
            Protocol.VLESS -> {
                o.put("type", "vless").put("uuid", q["uuid"])
                q["flow"]?.takeIf { it.isNotBlank() }?.let { o.put("flow", it) }
                o.put("packet_encoding", "xudp")
                tls(q, false)?.let { o.put("tls", it) }
                transport(q)?.let { o.put("transport", it) }
            }

            Protocol.TROJAN -> {
                o.put("type", "trojan").put("password", q["password"])
                tls(q, true)?.let { o.put("tls", it) }
                transport(q)?.let { o.put("transport", it) }
            }

            Protocol.VMESS -> {
                val v = q.toMutableMap()
                v["security"] = if (q["tls"] == "tls") "tls" else "none"
                v["type"] = q["net"] ?: "tcp"
                if (v["type"] == "grpc") v["serviceName"] = q["path"] ?: ""
                o.put("type", "vmess")
                    .put("uuid", q["uuid"])
                    .put("security", q["scy"]?.takeIf { it.isNotBlank() } ?: "auto")
                    .put("alter_id", q["aid"]?.toIntOrNull() ?: 0)
                tls(v, false)?.let { o.put("tls", it) }
                transport(v)?.let { o.put("transport", it) }
            }

            Protocol.SHADOWSOCKS -> {
                o.put("type", "shadowsocks")
                    .put("method", q["method"])
                    .put("password", q["password"])
            }

            else -> throw IllegalArgumentException("Протокол не поддерживается")
        }
        return o
    }

    private fun tls(q: Map<String, String>, defaultTls: Boolean): JSONObject? {
        val sec = q["security"] ?: if (defaultTls) "tls" else "none"
        if (sec != "tls" && sec != "reality") return null

        val t = JSONObject().put("enabled", true)
        (q["sni"] ?: q["peer"])?.takeIf { it.isNotBlank() }?.let { t.put("server_name", it) }
        q["alpn"]?.takeIf { it.isNotBlank() }?.let { t.put("alpn", JSONArray(it.split(","))) }

        val insecure = q["allowInsecure"] in listOf("1", "true") || q["insecure"] in listOf("1", "true")
        if (insecure) t.put("insecure", true)

        val fp = q["fp"]?.takeIf { it.isNotBlank() }
        if (sec == "reality") {
            t.put("utls", JSONObject().put("enabled", true).put("fingerprint", fp ?: "chrome"))
            t.put(
                "reality", JSONObject()
                    .put("enabled", true)
                    .put("public_key", q["pbk"] ?: "")
                    .put("short_id", q["sid"] ?: "")
            )
        } else if (fp != null) {
            t.put("utls", JSONObject().put("enabled", true).put("fingerprint", fp))
        }
        return t
    }

    private fun transport(q: Map<String, String>): JSONObject? {
        val host = q["host"]?.takeIf { it.isNotBlank() }
        val path = q["path"]?.takeIf { it.isNotBlank() }
        return when (q["type"] ?: "tcp") {
            "ws" -> {
                val t = JSONObject().put("type", "ws").put("path", path ?: "/")
                if (host != null) t.put("headers", JSONObject().put("Host", host))
                t
            }

            "grpc" -> JSONObject().put("type", "grpc").put("service_name", q["serviceName"] ?: "")

            "http", "h2" -> {
                val t = JSONObject().put("type", "http").put("path", path ?: "/")
                if (host != null) t.put("host", JSONArray().put(host))
                t
            }

            "httpupgrade" -> {
                val t = JSONObject().put("type", "httpupgrade").put("path", path ?: "/")
                if (host != null) t.put("host", host)
                t
            }

            "xhttp", "splithttp" ->
                throw IllegalArgumentException("Транспорт XHTTP это ядро не поддерживает")

            else -> null
        }
    }

    private fun wireguard(conf: String): JSONObject {
        var section = ""
        var peerCount = 0
        val iface = mutableMapOf<String, String>()
        val peer = mutableMapOf<String, String>()

        conf.lines().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            if (line.startsWith("[")) {
                section = line.lowercase()
                if (section == "[peer]") peerCount++
                return@forEach
            }
            val i = line.indexOf('=')
            if (i < 0) return@forEach
            val k = line.substring(0, i).trim().lowercase()
            val v = line.substring(i + 1).trim()
            if (section == "[interface]") iface[k] = v
            else if (section == "[peer]" && peerCount == 1) peer[k] = v
        }

        val endpoint = peer["endpoint"] ?: throw IllegalArgumentException("В конфиге нет Endpoint")
        val host = endpoint.substringBeforeLast(":").trim('[', ']')
        val port = endpoint.substringAfterLast(":").toInt()
        val addresses = (iface["address"] ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }

        val peerObj = JSONObject()
            .put("address", host)
            .put("port", port)
            .put("public_key", peer["publickey"])
            .put("allowed_ips", JSONArray(listOf("0.0.0.0/0", "::/0")))
        peer["presharedkey"]?.let { peerObj.put("pre_shared_key", it) }

        return JSONObject()
            .put("type", "wireguard")
            .put("tag", "proxy")
            .put("address", JSONArray(addresses))
            .put("private_key", iface["privatekey"])
            .put("mtu", iface["mtu"]?.toIntOrNull() ?: 1280)
            .put("peers", JSONArray().put(peerObj))
    }
}
