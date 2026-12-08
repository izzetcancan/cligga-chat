package com.cligga.cliggachat.data.wifi.discovery

import android.net.wifi.p2p.WifiP2pDevice
import com.cligga.cliggachat.domain.model.Device
import com.cligga.cliggachat.domain.model.DeviceType

fun WifiP2pDevice.toP2pDeviceDomain(): WifiDevice {
    return WifiDevice(
        name = deviceName ?: "",
        address = deviceAddress,
        status = status
    )
}

/**
 * Convert Android's WifiP2pDevice to unified domain Device model.
 */
fun WifiP2pDevice.toDomainDevice(): Device {
    return Device(
        name = deviceName,
        address = deviceAddress,
        type = DeviceType.WIFI
    )
}

/**
 * Maps a data layer WifiDevice to a unified domain Device model.
 */
fun WifiDevice.toDomainDevice(): Device {
    return Device(
        name = name,
        address = address,
        type = DeviceType.WIFI
    )
}
