package com.example.vpnclient.vpn

import kotlinx.coroutines.flow.MutableStateFlow

object VpnState {
    enum class Status { Disconnected, Connecting, Connected }

    val status = MutableStateFlow(Status.Disconnected)
    val error = MutableStateFlow("")
}
