package com.cligga.cliggachat.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.cligga.cliggachat.domain.model.ConnectionState
import com.cligga.cliggachat.domain.model.Device
import com.cligga.cliggachat.domain.model.DeviceType

@Composable
fun DeviceScreen(
    onRequestDiscoverability: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    // Device lists
    val scannedBt by viewModel.scannedDevices.collectAsState()
    val pairedBt by viewModel.pairedDevices.collectAsState()
    val scannedWifi by viewModel.wifiDevices.collectAsState()

    // Connection state
    val connectionState by viewModel.connectionState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {

        // ================= BLUETOOTH SECTION =================
        Text("Bluetooth", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {

            /**
             * One button:
             * 1) Request discoverable (system UI)
             * 2) Start server (listen + advertise)
             * 3) Start discovery scan
             */
            Button(
                onClick = {
                    onRequestDiscoverability()
                    viewModel.quickScanAndHost()
                }
            ) { Text("Scan") }

            OutlinedButton(onClick = { viewModel.stopDiscovery() }) { Text("Stop") }

            OutlinedButton(
                onClick = { viewModel.disconnect() },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("Disconnect") }
        }

        Spacer(Modifier.height(8.dp))
        ConnectionStateBanner(getConnectionStateLabel(connectionState))
        Spacer(Modifier.height(8.dp))

        Text("Paired Devices", style = MaterialTheme.typography.titleMedium)
        DeviceList(pairedBt) { viewModel.connectTo(it.address) }

        Text("Scanned Devices", style = MaterialTheme.typography.titleMedium)
        DeviceList(scannedBt) { viewModel.connectTo(it.address) }

        HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

        // ================= WI-FI DIRECT SECTION =================
        Text("Wi-Fi Direct", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { viewModel.startWifiDiscovery() }) { Text("Scan") }
            OutlinedButton(onClick = { viewModel.stopWifiDiscovery() }) { Text("Stop") }
            OutlinedButton(
                onClick = { viewModel.disconnect() },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text("Disconnect")
            }
        }

        Spacer(Modifier.height(8.dp))
        ConnectionStateBanner(getConnectionStateLabel(connectionState))
        Spacer(Modifier.height(8.dp))

        Text("Discovered Wi-Fi", style = MaterialTheme.typography.titleMedium)
        DeviceList(scannedWifi) { viewModel.connectToWifi(it.address) }
    }
}

@Composable
private fun DeviceList(
    devices: List<Device>,
    onClick: (Device) -> Unit
) {
    if (devices.isEmpty()) {
        Text(
            "No devices",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        return
    }

    Column {
        devices.forEach { device ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clickable { onClick(device) }
            ) {
                Column(Modifier.padding(12.dp)) {
                    val typeLabel = when (device.type) {
                        DeviceType.BLUETOOTH -> "BT"
                        DeviceType.WIFI -> "WiFi"
                    }
                    Text(device.name ?: "Unnamed $typeLabel Device")
                    Text(device.address, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}