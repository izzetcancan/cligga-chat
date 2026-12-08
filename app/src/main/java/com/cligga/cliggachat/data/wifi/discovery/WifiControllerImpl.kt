package com.cligga.cliggachat.data.wifi.discovery

import android.annotation.SuppressLint
import android.content.Context
import android.content.IntentFilter
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.widget.Toast
import com.cligga.cliggachat.common.helper.PermissionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import timber.log.Timber

@SuppressLint("MissingPermission")
class WifiControllerImpl(
    private val context: Context,
    private val permissionManager: PermissionManager,
    private val wifiP2pManager: WifiP2pManager =
        context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager,
    private val channel: WifiP2pManager.Channel =
        wifiP2pManager.initialize(context, context.mainLooper, null),
    private val intentFilter: IntentFilter = IntentFilter().apply {
        addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
        addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
    }
) : WifiController {

    private val _discoveredDevices = MutableStateFlow<List<WifiDevice>>(emptyList())
    override val discoveredDevices: StateFlow<List<WifiDevice>> = _discoveredDevices.asStateFlow()

    private val _connectionInfo = MutableStateFlow<WifiConnectionInfo?>(null)
    override val connectionInfo: StateFlow<WifiConnectionInfo?> = _connectionInfo.asStateFlow()

    private val wifiP2pReceiver = WifiReceiver(
        manager = wifiP2pManager,
        channel = channel,
        onPeersAvailable = { devices ->
            _discoveredDevices.update { devices.map { it.toP2pDeviceDomain() } }
        },
        onConnectionAvailable = { info -> onConnectionInfoAvailable(info) }
    )

    private var receiverRegistered = false

    override fun startDiscovery() {
        if (!permissionManager.hasAllPermissions()) {
            Timber.e("WiFi Discovery failed: Missing permissions")
            return
        }
        
        // Check if WiFi is enabled
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wifiManager.isWifiEnabled) {
            Timber.e("WiFi Discovery failed: WiFi is disabled. Please enable WiFi.")
            return
        }
        
        // Check if location is enabled (required for WiFi P2P discovery on Android 6+)
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val isLocationEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        if (!isLocationEnabled) {
            Timber.e("WiFi Discovery failed: Location services are disabled. Please enable location.")
            return
        }
        
        
        Timber.i("Starting WiFi P2P discovery...")
        registerReceiverIfNeeded()

        wifiP2pManager.stopPeerDiscovery(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { 
                Timber.i("Previous discovery stopped, starting new discovery")
                startDiscoveryInternal() 
            }
            override fun onFailure(reason: Int) { 
                Timber.w("Stop discovery failed (reason: $reason), starting new discovery anyway")
                startDiscoveryInternal() 
            }
        })
    }

    private fun startDiscoveryInternal() {
        wifiP2pManager.discoverPeers(channel, object : WifiP2pManager.ActionListener {
            override fun onSuccess() { 
                Timber.i("WiFi P2P Discovery started successfully") 
            }
            override fun onFailure(reason: Int) { 
                val errorMsg = when (reason) {
                    WifiP2pManager.ERROR -> "ERROR: Generic error"
                    WifiP2pManager.P2P_UNSUPPORTED -> "P2P_UNSUPPORTED: WiFi Direct not supported or WiFi/Location disabled"
                    WifiP2pManager.BUSY -> "BUSY: System is busy, try again"
                    else -> "Unknown error code: $reason"
                }
                Timber.e("WiFi P2P Discovery failed: $errorMsg")
                Timber.e("Troubleshooting: 1) Enable WiFi  2) Enable Location  3) Check permissions")
            }
        })
    }

    override fun stopDiscovery() {
        wifiP2pManager.stopPeerDiscovery(channel, null)
    }

    // --- NUCLEAR CONNECTION LOGIC ---
    override fun connect(deviceAddress: String) {
        if (!permissionManager.hasAllPermissions()) return

        val config = WifiP2pConfig().apply {
            this.deviceAddress = deviceAddress
            // Wps.PBC is the standard "Push Button" style connection (automatic)
            wps.setup = android.net.wifi.WpsInfo.PBC
        }

        wifiP2pManager.connect(channel, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                Timber.i("P2P Connect initiated successfully")
                Toast.makeText(context, "Inviting peer...", Toast.LENGTH_SHORT).show()
            }

            override fun onFailure(reason: Int) {
                Timber.e("P2P Connect failed: $reason")
                Toast.makeText(context, "Connect failed: $reason", Toast.LENGTH_SHORT).show()
            }
        })
    }
    
    override fun disconnect() {
        try {
            _connectionInfo.value = null
            removeOldGroup()
        } catch (e: Exception) {
            Timber.e(e, "Error during WiFi P2P disconnect")
        }
    }

    private fun removeOldGroup() {
        try {
            wifiP2pManager.requestGroupInfo(channel) { group ->
                if (group != null) {
                    try {
                        wifiP2pManager.removeGroup(channel, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() { Timber.i("Old P2P Group removed") }
                            override fun onFailure(reason: Int) { Timber.e("Failed to remove group: $reason") }
                        })
                    } catch (e: Exception) {
                        Timber.e(e, "Exception removing P2P group")
                    }
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Error requesting group info")
        }
    }

    private fun onConnectionInfoAvailable(info: WifiP2pInfo) {
        try {
            if (info.groupFormed && info.isGroupOwner) {
                _connectionInfo.value = WifiConnectionInfo(true, info.groupOwnerAddress?.hostAddress ?: "")
            } else if (info.groupFormed) {
                _connectionInfo.value = WifiConnectionInfo(false, info.groupOwnerAddress?.hostAddress ?: "")
            } else {
                _connectionInfo.value = null
            }
        } catch (e: Exception) {
            Timber.e(e, "Error processing connection info")
            _connectionInfo.value = null
        }
    }

    override fun release() {
        try {
            disconnect()
            unregisterReceiverIfNeeded()
        } catch (e: Exception) {
            Timber.e(e, "Error releasing WiFi controller")
        }
    }

    private fun registerReceiverIfNeeded() {
        if (receiverRegistered) return
        try {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Context.RECEIVER_NOT_EXPORTED
            } else 0
            context.registerReceiver(wifiP2pReceiver, intentFilter, flags)
            receiverRegistered = true
        } catch (e: Exception) { Timber.e(e, "Receiver registration error") }
    }

    private fun unregisterReceiverIfNeeded() {
        if (!receiverRegistered) return
        try { context.unregisterReceiver(wifiP2pReceiver) }
        catch (_: Exception) {}
        finally { receiverRegistered = false }
    }
}
