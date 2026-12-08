package com.cligga.cliggachat.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Entity representing a trusted device for Trust-on-First-Use (TOFU) authentication.
 *
 * When a device connects for the first time, its public key fingerprint is stored.
 * Subsequent connections verify against this stored fingerprint to detect MITM attacks.
 *
 * @property deviceAddress Unique identifier (Bluetooth MAC or WiFi IP)
 * @property fingerprint SHA-256 hash of the peer's public key
 * @property deviceName Human-readable name of the device
 * @property connectionType "BLUETOOTH" or "WIFI"
 * @property firstSeenTimestamp When this device was first trusted
 * @property lastSeenTimestamp When this device last connected
 */
@Entity(tableName = "trusted_devices")
data class TrustedDeviceEntity(
    @PrimaryKey
    val deviceAddress: String,
    val fingerprint: String,
    val deviceName: String?,
    val connectionType: String, // "BLUETOOTH" or "WIFI"
    val firstSeenTimestamp: Long,
    val lastSeenTimestamp: Long
)
