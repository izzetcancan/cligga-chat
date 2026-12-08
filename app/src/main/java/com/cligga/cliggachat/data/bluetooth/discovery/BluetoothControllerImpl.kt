package com.cligga.cliggachat.data.bluetooth.discovery

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@SuppressLint("MissingPermission")
class BluetoothControllerImpl(private val context: Context) : BluetoothController {

    private val bluetoothManager by lazy {
        context.getSystemService(BluetoothManager::class.java)
    }

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        bluetoothManager?.adapter
    }

    private val _scannedDevices = MutableStateFlow<List<BluetoothDeviceDomain>>(emptyList())
    override val scannedDevices: StateFlow<List<BluetoothDeviceDomain>>
        get() = _scannedDevices.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<BluetoothDeviceDomain>>(emptyList())
    override val pairedDevices: StateFlow<List<BluetoothDeviceDomain>>
        get() = _pairedDevices.asStateFlow()

    private var isReceiverRegistered = false

    private val foundDeviceReceiver = FoundDeviceReceiver { device: BluetoothDevice ->
        _scannedDevices.update { devices ->
            val newDevice = device.toBluetoothDeviceDomain()
            if (devices.any { it.address == newDevice.address }) devices else devices + newDevice
        }
    }

    init {
        updatePairedDevices()
    }

    override fun startDiscovery() {
        if (!hasScanPermissionCompat()) {
            Toast.makeText(context, missingScanPermissionLabel(), Toast.LENGTH_SHORT).show()
            return
        }

        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            context.registerReceiver(foundDeviceReceiver, filter)
            isReceiverRegistered = true
        }

        _scannedDevices.value = emptyList()
        updatePairedDevices()

        bluetoothAdapter?.startDiscovery()
    }

    override fun stopDiscovery() {
        if (!hasScanPermissionCompat()) {
            Toast.makeText(context, missingScanPermissionLabel(), Toast.LENGTH_SHORT).show()
            return
        }
        bluetoothAdapter?.cancelDiscovery()
    }

    override fun release() {
        safeUnregister()
    }

    private fun safeUnregister() {
        if (isReceiverRegistered) {
            runCatching { context.unregisterReceiver(foundDeviceReceiver) }
            isReceiverRegistered = false
        }
    }

    private fun updatePairedDevices() {
        if (!hasConnectPermissionCompat()) return

        bluetoothAdapter?.bondedDevices
            ?.map { it.toBluetoothDeviceDomain() }
            ?.also { list -> _pairedDevices.value = list }
    }

    // ---------------- Compat permission checks ----------------

    private fun hasScanPermissionCompat(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun hasConnectPermissionCompat(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasPermission(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }
    }

    private fun missingScanPermissionLabel(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            "Missing: BLUETOOTH_SCAN"
        } else {
            "Missing: ACCESS_FINE_LOCATION"
        }
    }

    private fun hasPermission(permission: String): Boolean {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }
}