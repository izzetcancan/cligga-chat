package com.cligga.cliggachat.common.helper

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Permission manager for handling Bluetooth and WiFi P2P permissions.
 * Injected as a singleton to provide consistent permission checking across the app.
 */
@Singleton
class PermissionManager @Inject constructor(
    @param:ApplicationContext private val context: Context
) {

    //runtime permission for bluetooth
    fun bluetoothPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH
            )
        }
    }

    //runtime permission for wifi
    fun wifiPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.NEARBY_WIFI_DEVICES
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }
    }

    //combines all permissions for bluetooth and wifi
    fun allP2PPermissions(): Array<String> {
        return (bluetoothPermissions().toSet() + wifiPermissions().toSet())
            .toTypedArray()
    }

    //checks if a specific permission is granted
    fun isGranted(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            permission
        ) == PackageManager.PERMISSION_GRANTED
    }

    //checks if all P2P permissions are granted
    fun hasAllPermissions(): Boolean {
        return allP2PPermissions().all { perm -> isGranted(perm) }
    }

    //requests all P2P permissions
    fun requestAll(activity: Activity, requestCode: Int) {
        ActivityCompat.requestPermissions(
            activity,
            allP2PPermissions(),
            requestCode
        )
    }
}
