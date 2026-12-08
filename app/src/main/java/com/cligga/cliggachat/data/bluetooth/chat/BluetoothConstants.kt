package com.cligga.cliggachat.data.bluetooth.chat

import java.util.UUID

object BluetoothConstants {
    // Stable UUID shared by both devices for RFCOMM chat
    val CHAT_UUID: UUID = UUID.fromString("7d2d3d5a-2a1b-4e7f-bc5d-7f2c3d1b9a10")
    const val SERVICE_NAME = "CliggaChatEncrypted"
}