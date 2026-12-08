package com.cligga.cliggachat.data.bluetooth.discovery

// Typealias for domain usage.
typealias BluetoothDeviceDomain = BluetoothDevice

// App-specific bluetooth device data class.
data class BluetoothDevice(
    val name: String?, // Device name.
    val address: String // Unique MAC address.
)
