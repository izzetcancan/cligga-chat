package com.cligga.cliggachat.data.wifi.discovery

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager

@SuppressLint("MissingPermission")
class WifiReceiver(
    private val manager: WifiP2pManager,
    private val channel: WifiP2pManager.Channel,
    private val onPeersAvailable: (Collection<WifiP2pDevice>) -> Unit,
    private val onConnectionAvailable: (WifiP2pInfo) -> Unit
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent) {
        when (intent.action) {
            WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                // state log here
            }

            WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                manager.requestPeers(channel) { peerList ->
                    onPeersAvailable(peerList.deviceList)
                }
            }

            WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                // Use the modern approach: check WifiP2pInfo directly instead of NetworkInfo
                manager.requestConnectionInfo(channel) { info ->
                    if (info?.groupFormed == true) {
                        onConnectionAvailable(info)
                    }
                }
            }
        }
    }
}