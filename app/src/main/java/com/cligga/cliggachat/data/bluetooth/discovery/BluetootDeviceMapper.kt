package com.cligga.cliggachat.data.bluetooth.discovery

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import com.cligga.cliggachat.domain.model.Device
import com.cligga.cliggachat.domain.model.DeviceType

@SuppressLint("MissingPermission")
fun BluetoothDevice.toBluetoothDeviceDomain(): BluetoothDeviceDomain {
    // Convert Android's BluetoothDevice into our app's domain model.
    return BluetoothDeviceDomain(
        name = name, // Device display name.
        address = address // MAC address
    )
}

/**
 * Convert Android's BluetoothDevice to unified domain Device model.
 */
@SuppressLint("MissingPermission")
fun BluetoothDevice.toDomainDevice(): Device {
    return Device(
        name = name,
        address = address,
        type = DeviceType.BLUETOOTH
    )
}

/**
 * Convert data layer BluetoothDeviceDomain to unified domain Device model.
 */
fun BluetoothDeviceDomain.toDomainDevice(): Device {
    return Device(
        name = name,
        address = address,
        type = DeviceType.BLUETOOTH
    )
}