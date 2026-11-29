package com.example.vpnclient.model

enum class Protocol { VLESS, VMESS, TROJAN, SHADOWSOCKS, WIREGUARD, RAW_JSON }

data class ParsedProfile(
    val name: String,
    val protocol: Protocol,
    val server: String,
    val port: Int,
    val params: Map<String, String>,
    val raw: String
)
