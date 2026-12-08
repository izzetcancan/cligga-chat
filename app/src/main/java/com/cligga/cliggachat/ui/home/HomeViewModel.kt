package com.cligga.cliggachat.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cligga.cliggachat.domain.model.ConnectionState
import com.cligga.cliggachat.domain.model.Device
import com.cligga.cliggachat.domain.model.Message
import com.cligga.cliggachat.domain.repository.ChatRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val repository: ChatRepository
) : ViewModel() {

    // ============ Messages ============

    val messages: StateFlow<List<Message>> =
        repository.observeMessages()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ============ Bluetooth ============

    val scannedDevices: StateFlow<List<Device>> =
        repository.observeBluetoothDevices()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pairedDevices: StateFlow<List<Device>> =
        repository.observePairedBluetoothDevices()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ============ WiFi ============

    val wifiDevices: StateFlow<List<Device>> =
        repository.observeWifiDevices()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ============ Connection State ============

    val connectionState: StateFlow<ConnectionState> =
        repository.observeConnectionState()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ConnectionState.Idle)

    // ============ Actions ============

    fun startDiscovery() = repository.startBluetoothDiscovery()

    fun stopDiscovery() = repository.stopBluetoothDiscovery()

    fun startServer() = repository.startServer()

    fun connectTo(deviceAddress: String) {
        repository.connectToBluetooth(deviceAddress)
    }

    fun startWifiDiscovery() = repository.startWifiDiscovery()

    fun stopWifiDiscovery() = repository.stopWifiDiscovery()

    fun connectToWifi(deviceAddress: String) {
        repository.connectToWifi(deviceAddress)
    }

    fun sendMessage(text: String) {
        viewModelScope.launch {
            repository.sendMessage(text)
        }
    }

    fun disconnect() {
        repository.disconnect()
    }

    /**
     * One-button Bluetooth flow (discoverable prompt is triggered by UI):
     * - startServer() -> advertise/listen
     * - startDiscovery() -> scan
     *
     * UI should call onRequestDiscoverability() before this.
     */
    fun quickScanAndHost() {
        // Order: host first, then scan
        repository.startServer()
        repository.startBluetoothDiscovery()
    }

    override fun onCleared() {
        repository.release()
        super.onCleared()
    }
}