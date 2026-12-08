package com.cligga.cliggachat.domain.model

/**
 * Unified domain model representing a discoverable device.
 *
 * This model abstracts both Bluetooth and WiFi P2P devices into a single representation,
 * allowing the UI and business logic to work with devices regardless of their underlying technology.
 *
 * @property name Human-readable device name (may be null if device doesn't broadcast a name)
 * @property address Unique device identifier (Bluetooth MAC address or WiFi P2P device address)
 * @property type The type of device (Bluetooth or WiFi)
 */
data class Device(
    val name: String?,
    val address: String,
    val type: DeviceType
)

/**
 * Enum representing the type of peer-to-peer connection technology.
 */
enum class DeviceType {
    /** Bluetooth Classic device */
    BLUETOOTH,
    
    /** WiFi Direct (P2P) device */
    WIFI
}
