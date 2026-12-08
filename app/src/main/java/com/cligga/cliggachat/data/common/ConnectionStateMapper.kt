package com.cligga.cliggachat.data.common

import com.cligga.cliggachat.data.bluetooth.chat.BluetoothChatManager
import com.cligga.cliggachat.data.wifi.chat.WifiChatManager
import com.cligga.cliggachat.domain.model.ConnectionState
import com.cligga.cliggachat.domain.model.ConnectionType

/**
 * Mapper functions to convert from manager-specific connection states to domain ConnectionState.
 */

fun BluetoothChatManager.ConnectionState.toDomain(): ConnectionState {
    return when (this) {
        is BluetoothChatManager.ConnectionState.Idle -> ConnectionState.Idle
        is BluetoothChatManager.ConnectionState.Listening -> ConnectionState.Listening
        is BluetoothChatManager.ConnectionState.Connecting -> ConnectionState.Connecting
        is BluetoothChatManager.ConnectionState.Connected -> ConnectionState.Connected(
            peerAddress = peerAddress,
            peerName = peerName,
            connectionType = ConnectionType.BLUETOOTH
        )
        is BluetoothChatManager.ConnectionState.Error -> ConnectionState.Error(reason)
    }
}

fun WifiChatManager.ConnectionState.toDomain(): ConnectionState {
    return when (this) {
        is WifiChatManager.ConnectionState.Idle -> ConnectionState.Idle
        is WifiChatManager.ConnectionState.Listening -> ConnectionState.Listening
        is WifiChatManager.ConnectionState.Connecting -> ConnectionState.Connecting
        is WifiChatManager.ConnectionState.Connected -> ConnectionState.Connected(
            peerAddress = peerAddress,
            peerName = null,
            connectionType = ConnectionType.WIFI
        )
        is WifiChatManager.ConnectionState.Error -> ConnectionState.Error(reason)
    }
}
