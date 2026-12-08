package com.cligga.cliggachat.data.repository

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import com.cligga.cliggachat.data.bluetooth.chat.BluetoothChatManager
import com.cligga.cliggachat.data.common.toDomain
import com.cligga.cliggachat.data.wifi.discovery.WifiController
import com.cligga.cliggachat.data.wifi.discovery.toDomainDevice
import com.cligga.cliggachat.data.local.MessageDao
import com.cligga.cliggachat.data.local.toDomain
import com.cligga.cliggachat.data.bluetooth.discovery.BluetoothController
import com.cligga.cliggachat.data.bluetooth.discovery.toDomainDevice
import com.cligga.cliggachat.data.wifi.chat.WifiChatManager
import com.cligga.cliggachat.domain.model.ConnectionState
import com.cligga.cliggachat.domain.model.Device
import com.cligga.cliggachat.domain.model.Message
import com.cligga.cliggachat.domain.repository.ChatRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Implementation of ChatRepository that orchestrates all data sources.
 * Consolidates business logic previously scattered across ViewModel and managers.
 */
class ChatRepositoryImpl @Inject constructor(
    private val messageDao: MessageDao,
    private val bluetoothController: BluetoothController,
    private val bluetoothChatManager: BluetoothChatManager,
    private val wifiController: WifiController,
    private val wifiChatManager: WifiChatManager
) : ChatRepository {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    // Track previous WiFi chat state to detect transitions
    private var previousWifiState: WifiChatManager.ConnectionState = WifiChatManager.ConnectionState.Idle
    
    // Flag to prevent connection orchestration until cleanup is complete
    @Volatile
    private var cleanupComplete = false
    
    // Flag to prevent state monitoring from interfering with manual disconnect
    @Volatile
    private var manualDisconnectInProgress = false

    init {
        // Single coroutine: cleanup first, then start orchestration
        scope.launch {
            try {
                // Clean up any stale connections/groups from previous sessions
                Timber.i("Starting cleanup of stale connections...")
                safeDisconnectAll()
                
                // Wait for async group removal to complete
                delay(2000)
                Timber.i("Cleanup complete, ready for new connections")
                cleanupComplete = true
                
                // Now start WiFi connection orchestration (after cleanup)
                launch {
                    try {
                        wifiController.connectionInfo.collect { info ->
                            try {
                                if (info != null && cleanupComplete && !manualDisconnectInProgress) {
                                    val currentState = wifiChatManager.state.value
                                    
                                    // Only start connection if we're in Idle or Error state
                                    if (currentState is WifiChatManager.ConnectionState.Idle ||
                                        currentState is WifiChatManager.ConnectionState.Error) {
                                        
                                        Timber.i("P2P group formed, initiating TCP connection (isOwner=${info.isGroupOwner})")
                                        
                                        // Delay to let P2P group stabilize
                                        delay(1000)
                                        
                                        // Double-check state hasn't changed during delay
                                        if (manualDisconnectInProgress) {
                                            Timber.i("Manual disconnect in progress, aborting TCP connection")
                                            return@collect
                                        }
                                        
                                        if (info.isGroupOwner) {
                                            wifiChatManager.startServer()
                                        } else {
                                            wifiChatManager.connect(info.groupOwnerAddress)
                                        }
                                    } else {
                                        Timber.i("Ignoring P2P info, already in state: $currentState")
                                    }
                                }
                            } catch (e: Exception) {
                                Timber.e(e, "Error in connection orchestration")
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "Connection orchestration collector failed")
                    }
                }
                
                // Monitor WiFi chat state - when connection fails or is lost, clear P2P group
                launch {
                    try {
                        wifiChatManager.state.collect { currentState ->
                            try {
                                // Update previous state first for accurate tracking
                                val previous = previousWifiState
                                previousWifiState = currentState
                                
                                // Skip processing if manual disconnect is in progress
                                if (manualDisconnectInProgress) {
                                    return@collect
                                }
                                
                                val wasConnected = previous is WifiChatManager.ConnectionState.Connected
                                val wasConnecting = previous is WifiChatManager.ConnectionState.Connecting ||
                                                    previous is WifiChatManager.ConnectionState.Listening
                                val isNowError = currentState is WifiChatManager.ConnectionState.Error
                                val isNowIdle = currentState is WifiChatManager.ConnectionState.Idle
                                
                                // Clear P2P group when:
                                // 1. Established connection is lost (Connected → Idle/Error)
                                // 2. Connection attempt failed (Connecting/Listening → Error/Idle)
                                val shouldClearP2P = (wasConnected && (isNowIdle || isNowError)) ||
                                                     (wasConnecting && (isNowIdle || isNowError))
                                
                                if (shouldClearP2P) {
                                    Timber.i("WiFi connection failed/lost (was: $previous, now: $currentState), clearing P2P group and resetting state")
                                    try {
                                        // Clear P2P group
                                        wifiController.disconnect()
                                        
                                        // If state is Error, reset it to Idle so user can try again
                                        if (isNowError) {
                                            wifiChatManager.disconnect()
                                        }
                                    } catch (e: Exception) {
                                        Timber.e(e, "Error clearing P2P group")
                                    }
                                }
                            } catch (e: Exception) {
                                Timber.e(e, "Error in state monitoring")
                            }
                        }
                    } catch (e: Exception) {
                        Timber.e(e, "State monitoring collector failed")
                    }
                }
            } catch (e: Exception) {
                Timber.e(e, "Fatal error in repository init")
                cleanupComplete = true // Allow connections even if cleanup failed
            }
        }
    }
    
    /**
     * Safely disconnect all connections without throwing exceptions
     */
    private fun safeDisconnectAll() {
        try {
            wifiChatManager.disconnect()
        } catch (e: Exception) {
            Timber.e(e, "Error disconnecting WiFi chat")
        }
        try {
            bluetoothChatManager.disconnect()
        } catch (e: Exception) {
            Timber.e(e, "Error disconnecting Bluetooth")
        }
        try {
            wifiController.disconnect()
        } catch (e: Exception) {
            Timber.e(e, "Error disconnecting WiFi P2P")
        }
    }

    // ============ Messages ============

    override fun observeMessages(): Flow<List<Message>> {
        return messageDao.getAllMessages().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    override suspend fun sendMessage(text: String) {
        // Determine which connection is active and send through it
        val btState = bluetoothChatManager.state.value
        val wifiState = wifiChatManager.state.value

        when {
            btState is BluetoothChatManager.ConnectionState.Connected -> {
                bluetoothChatManager.sendMessage(text)
            }
            wifiState is WifiChatManager.ConnectionState.Connected -> {
                wifiChatManager.sendMessage(text)
            }
            else -> {
                // No active connection, ignore or throw error
            }
        }
    }

    // ============ Bluetooth ============

    override fun observeBluetoothDevices(): Flow<List<Device>> {
        return bluetoothController.scannedDevices.map { devices ->
            devices.map { it.toDomainDevice() }
        }
    }

    override fun observePairedBluetoothDevices(): Flow<List<Device>> {
        return bluetoothController.pairedDevices.map { devices ->
            devices.map { it.toDomainDevice() }
        }
    }

    override fun startBluetoothDiscovery() {
        bluetoothController.startDiscovery()
    }

    override fun stopBluetoothDiscovery() {
        bluetoothController.stopDiscovery()
    }

    override fun connectToBluetooth(deviceAddress: String) {
        @Suppress("DEPRECATION")
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return
        val device: BluetoothDevice = adapter.getRemoteDevice(deviceAddress)
        bluetoothChatManager.connect(device)
    }

    // ============ WiFi ============

    override fun observeWifiDevices(): Flow<List<Device>> {
        return wifiController.discoveredDevices.map { devices ->
            devices.map { it.toDomainDevice() }
        }
    }

    override fun startWifiDiscovery() {
        wifiController.startDiscovery()
    }

    override fun stopWifiDiscovery() {
        wifiController.stopDiscovery()
    }

    override fun connectToWifi(deviceAddress: String) {
        wifiController.connect(deviceAddress)
    }

    // ============ Connection State ============

    override fun observeConnectionState(): Flow<ConnectionState> {
        // Combine both Bluetooth and WiFi connection states
        // Prioritize Connected states, then other active states
        return combine(
            bluetoothChatManager.state,
            wifiChatManager.state
        ) { btState, wifiState ->
            when {
                // Prioritize Connected states
                btState is BluetoothChatManager.ConnectionState.Connected -> btState.toDomain()
                wifiState is WifiChatManager.ConnectionState.Connected -> wifiState.toDomain()
                
                // Then other active states
                btState !is BluetoothChatManager.ConnectionState.Idle -> btState.toDomain()
                wifiState !is WifiChatManager.ConnectionState.Idle -> wifiState.toDomain()
                
                // Default to Idle
                else -> ConnectionState.Idle
            }
        }
    }

    override fun startServer() {
        bluetoothChatManager.startServer()
    }

    override fun disconnect() {
        // Set flag to prevent state monitoring from interfering
        manualDisconnectInProgress = true
        Timber.i("Manual disconnect initiated")
        
        safeDisconnectAll()
        
        // Clear flag after a delay to ensure all state changes are processed
        scope.launch {
            delay(500)
            manualDisconnectInProgress = false
            Timber.i("Manual disconnect complete, ready for new connections")
        }
    }

    override fun release() {
        disconnect()
        bluetoothController.release()
        bluetoothChatManager.release()
        wifiController.release()
        wifiChatManager.release()
    }
}
