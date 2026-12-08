package com.cligga.cliggachat.data.bluetooth.discovery

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast

class FoundDeviceReceiver(
    private val onDeviceFound: (BluetoothDevice) -> Unit
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {

            BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                Toast.makeText(context, "Discovery Started", Toast.LENGTH_SHORT).show()
            }

            BluetoothDevice.ACTION_FOUND -> {
                val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                }
                device?.let(onDeviceFound)
            }

            BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                Toast.makeText(context, "Discovery Finished", Toast.LENGTH_SHORT).show()
            }
        }
    }
}