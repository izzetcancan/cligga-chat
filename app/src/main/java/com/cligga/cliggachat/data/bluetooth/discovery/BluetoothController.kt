package com.cligga.cliggachat.data.bluetooth.discovery

import kotlinx.coroutines.flow.StateFlow

interface BluetoothController {

    // Flow of scanned devices.
    val scannedDevices: StateFlow<List<BluetoothDevice>>

    // Flow of paired devices.
    val pairedDevices: StateFlow<List<BluetoothDevice>>

    // Start scanning for nearby bluetooth devices.
    fun startDiscovery()

    // Stop scanning for bluetooth devices.
    fun stopDiscovery()

    // Release resource when done.
    fun release()
}