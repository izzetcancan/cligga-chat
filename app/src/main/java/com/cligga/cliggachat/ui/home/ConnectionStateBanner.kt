package com.cligga.cliggachat.ui.home

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cligga.cliggachat.domain.model.ConnectionState
import com.cligga.cliggachat.domain.model.ConnectionType

@Composable
fun ConnectionStateBanner(text: String) {
    Surface(
        tonalElevation = 2.dp,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text, modifier = Modifier.padding(12.dp))
    }
}

/**
 * Convert domain ConnectionState to display string.
 */
fun getConnectionStateLabel(state: ConnectionState): String {
    return when (state) {
        ConnectionState.Idle -> "Not Connected"
        ConnectionState.Listening -> "Listening..."
        ConnectionState.Connecting -> "Connecting..."
        is ConnectionState.Connected -> {
            val typeLabel = when (state.connectionType) {
                ConnectionType.BLUETOOTH -> "Bluetooth"
                ConnectionType.WIFI -> "Wi-Fi"
            }
            val peerInfo = state.peerName?.let { "$it (${state.peerAddress})" } 
                ?: state.peerAddress
            "$typeLabel Connected: $peerInfo"
        }
        is ConnectionState.Error -> "Error: ${state.reason}"
    }
}
