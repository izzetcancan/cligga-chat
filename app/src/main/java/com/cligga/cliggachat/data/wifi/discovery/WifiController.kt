package com.cligga.cliggachat.data.wifi.discovery

import kotlinx.coroutines.flow.StateFlow

interface WifiController {
    val discoveredDevices: StateFlow<List<WifiDevice>>
    // Add this new flow to expose connection info (IP Address)
    val connectionInfo: StateFlow<WifiConnectionInfo?>

    fun startDiscovery()
    fun stopDiscovery()
    fun connect(deviceAddress: String)
    fun disconnect()
    fun release()
}

// Simple data class to hold the connection details
data class WifiConnectionInfo(
    val isGroupOwner: Boolean,
    val groupOwnerAddress: String
)