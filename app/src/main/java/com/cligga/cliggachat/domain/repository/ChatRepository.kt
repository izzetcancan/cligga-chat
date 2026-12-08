package com.cligga.cliggachat.domain.repository

import com.cligga.cliggachat.domain.model.ConnectionState
import com.cligga.cliggachat.domain.model.Device
import com.cligga.cliggachat.domain.model.Message
import kotlinx.coroutines.flow.Flow

/**
 * Repository interface for all chat-related operations.
 *
 * This repository serves as the single source of truth for the presentation layer,
 * consolidating access to messages, device discovery, and connection management
 * for both Bluetooth and WiFi P2P connections.
 *
 * ## Architecture
 * - **Domain Layer**: This interface defines the contract
 * - **Data Layer**: `ChatRepositoryImpl` provides the implementation
 * - **Presentation Layer**: ViewModels depend on this interface
 *
 * ## Thread Safety
 * All methods are safe to call from any thread. Flow emissions occur on the IO dispatcher.
 *
 * ## Usage Example
 * ```kotlin
 * @HiltViewModel
 * class MyViewModel @Inject constructor(
 *     private val repository: ChatRepository
 * ) : ViewModel() {
 *     val messages = repository.observeMessages()
 *         .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), emptyList())
 * }
 * ```
 */
interface ChatRepository {
    
    // ============ Messages ============
    
    /**
     * Observes all chat messages from the local database.
     *
     * Messages are ordered by timestamp (oldest first) and include both sent and received messages
     * from all peer devices across both Bluetooth and WiFi connections.
     *
     * @return Flow emitting the current list of messages whenever the database changes
     */
    fun observeMessages(): Flow<List<Message>>
    
    /**
     * Sends a text message through the currently active connection.
     *
     * The message will be sent via Bluetooth if a Bluetooth connection is active,
     * or via WiFi if a WiFi connection is active. If no connection is active,
     * the message is silently ignored.
     *
     * The message is automatically persisted to the local database with `isFromMe = true`.
     *
     * Errors are logged but not propagated to the caller.
     *
     * @param text The message content to send (blank messages are ignored)
     */
    suspend fun sendMessage(text: String)
    
    // ============ Bluetooth ============
    
    /**
     * Observes Bluetooth devices discovered during active scanning.
     *
     * The list updates in real-time as devices are found during discovery.
     * The list is cleared when discovery stops.
     *
     * @return Flow emitting the current list of scanned Bluetooth devices
     */
    fun observeBluetoothDevices(): Flow<List<Device>>
    
    /**
     * Observes Bluetooth devices that are already paired with this device.
     *
     * This list is relatively static and only changes when devices are paired/unpaired
     * in system settings.
     *
     * @return Flow emitting the current list of paired Bluetooth devices
     */
    fun observePairedBluetoothDevices(): Flow<List<Device>>
    
    /**
     * Starts Bluetooth device discovery.
     *
     * Requires `BLUETOOTH_SCAN` permission (API 31+) or `BLUETOOTH` permission (API < 31).
     * If permissions are not granted, this method does nothing.
     *
     * Discovery automatically stops after ~12 seconds or when [stopBluetoothDiscovery] is called.
     */
    fun startBluetoothDiscovery()
    
    /**
     * Stops ongoing Bluetooth device discovery.
     *
     * Safe to call even if discovery is not active.
     */
    fun stopBluetoothDiscovery()
    
    /**
     * Initiates a Bluetooth RFCOMM connection to the specified device.
     *
     * The connection is encrypted using ECDH key exchange + AES-GCM.
     * Connection state updates can be observed via [observeConnectionState].
     *
     * @param deviceAddress The Bluetooth MAC address of the target device (e.g., "00:11:22:33:44:55")
     */
    fun connectToBluetooth(deviceAddress: String)
    
    // ============ WiFi ============
    
    /**
     * Observes WiFi Direct (P2P) devices discovered during active scanning.
     *
     * The list updates in real-time as devices are found during discovery.
     *
     * @return Flow emitting the current list of discovered WiFi P2P devices
     */
    fun observeWifiDevices(): Flow<List<Device>>
    
    /**
     * Starts WiFi Direct (P2P) device discovery.
     *
     * Requires `NEARBY_WIFI_DEVICES` permission (API 33+) or `ACCESS_FINE_LOCATION` permission (API < 33).
     * If permissions are not granted, this method does nothing.
     */
    fun startWifiDiscovery()
    
    /**
     * Stops ongoing WiFi Direct device discovery.
     *
     * Safe to call even if discovery is not active.
     */
    fun stopWifiDiscovery()
    
    /**
     * Initiates a WiFi Direct (P2P) connection to the specified device.
     *
     * This triggers the P2P group formation. Once the group is formed, the repository
     * automatically starts the appropriate chat mode (server if group owner, client otherwise).
     *
     * The connection is encrypted using ECDH key exchange + AES-GCM.
     * Connection state updates can be observed via [observeConnectionState].
     *
     * @param deviceAddress The WiFi P2P device address of the target device
     */
    fun connectToWifi(deviceAddress: String)
    
    // ============ Connection State ============
    
    /**
     * Observes the combined connection state from both Bluetooth and WiFi.
     *
     * This Flow intelligently combines states from both connection types:
     * - Prioritizes `Connected` states over other states
     * - Shows active states (Listening, Connecting, Error) when no connection exists
     * - Returns `Idle` when both connections are idle
     *
     * @return Flow emitting the current unified connection state
     */
    fun observeConnectionState(): Flow<ConnectionState>
    
    /**
     * Starts Bluetooth server mode to listen for incoming connections.
     *
     * The device becomes discoverable and waits for a peer to initiate a connection.
     * Only one server can be active at a time.
     */
    fun startServer()
    
    /**
     * Disconnects from all active connections (Bluetooth and WiFi).
     *
     * Safe to call even if no connections are active.
     * Connection state will transition to `Idle`.
     */
    fun disconnect()
    
    /**
     * Releases all resources held by controllers and managers.
     *
     * This should be called when the repository is no longer needed (e.g., app shutdown).
     * After calling this method, the repository should not be used again.
     *
     * This method:
     * - Disconnects all active connections
     * - Cancels all coroutine scopes
     * - Unregisters all broadcast receivers
     */
    fun release()
}
