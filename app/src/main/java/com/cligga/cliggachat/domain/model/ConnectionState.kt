package com.cligga.cliggachat.domain.model

/**
 * Sealed class representing the current state of a peer-to-peer connection.
 *
 * This unified state model consolidates connection states from both Bluetooth and WiFi
 * chat managers, providing a single source of truth for the UI layer.
 */
sealed class ConnectionState {
    /** No active connection or connection attempt */
    data object Idle : ConnectionState()
    
    /** Waiting for incoming connections (server mode) */
    data object Listening : ConnectionState()
    
    /** Attempting to connect to a peer (client mode) */
    data object Connecting : ConnectionState()
    
    /**
     * Successfully connected to a peer device.
     *
     * @property peerName Human-readable name of the connected peer (may be null)
     * @property peerAddress Unique identifier of the connected peer
     * @property connectionType The type of connection (Bluetooth or WiFi)
     */
    data class Connected(
        val peerName: String?,
        val peerAddress: String,
        val connectionType: ConnectionType
    ) : ConnectionState()
    
    /**
     * Connection error occurred.
     *
     * @property reason Human-readable description of the error
     */
    data class Error(val reason: String) : ConnectionState()
}

/**
 * Enum representing the type of peer-to-peer connection.
 */
enum class ConnectionType {
    /** Bluetooth Classic RFCOMM connection */
    BLUETOOTH,
    
    /** WiFi Direct TCP/IP connection */
    WIFI
}
