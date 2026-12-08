package com.cligga.cliggachat.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * DAO for managing trusted devices in the TOFU authentication system.
 */
@Dao
interface TrustedDeviceDao {
    
    /**
     * Get a trusted device by its address.
     * Returns null if device is not trusted yet.
     */
    @Query("SELECT * FROM trusted_devices WHERE deviceAddress = :address LIMIT 1")
    suspend fun getTrustedDevice(address: String): TrustedDeviceEntity?
    
    /**
     * Insert or update a trusted device.
     * On conflict (same address), replace with new data.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrustedDevice(device: TrustedDeviceEntity)
    
    /**
     * Update the last seen timestamp for a device.
     */
    @Query("UPDATE trusted_devices SET lastSeenTimestamp = :timestamp WHERE deviceAddress = :address")
    suspend fun updateLastSeen(address: String, timestamp: Long)
    
    /**
     * Get all trusted devices (for management UI).
     */
    @Query("SELECT * FROM trusted_devices ORDER BY lastSeenTimestamp DESC")
    fun getAllTrustedDevices(): Flow<List<TrustedDeviceEntity>>
    
    /**
     * Delete a trusted device (revoke trust).
     */
    @Query("DELETE FROM trusted_devices WHERE deviceAddress = :address")
    suspend fun deleteTrustedDevice(address: String)
    
    /**
     * Delete all trusted devices.
     */
    @Query("DELETE FROM trusted_devices")
    suspend fun deleteAllTrustedDevices()
    
    /**
     * Delete all WiFi trusted devices (for clearing ephemeral P2P IPs on disconnect).
     */
    @Query("DELETE FROM trusted_devices WHERE connectionType = 'WIFI'")
    suspend fun deleteAllWifiTrustedDevices()
    
    /**
     * Delete all Bluetooth trusted devices (for clearing ephemeral ECDH keys on disconnect).
     */
    @Query("DELETE FROM trusted_devices WHERE connectionType = 'BLUETOOTH'")
    suspend fun deleteAllBluetoothTrustedDevices()
}
