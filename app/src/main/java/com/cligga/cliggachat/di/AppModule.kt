package com.cligga.cliggachat.di

import android.content.Context
import androidx.room.Room
import com.cligga.cliggachat.data.bluetooth.chat.BluetoothChatManager
import com.cligga.cliggachat.data.bluetooth.discovery.BluetoothController
import com.cligga.cliggachat.data.bluetooth.discovery.BluetoothControllerImpl
import com.cligga.cliggachat.data.crypto.CryptoService
import com.cligga.cliggachat.data.local.AppDatabase
import com.cligga.cliggachat.data.wifi.discovery.WifiController
import com.cligga.cliggachat.data.wifi.discovery.WifiControllerImpl
import com.cligga.cliggachat.data.repository.ChatRepositoryImpl
import com.cligga.cliggachat.data.wifi.chat.WifiChatManager
import com.cligga.cliggachat.domain.repository.ChatRepository
import com.cligga.cliggachat.common.helper.AuthManager
import com.cligga.cliggachat.common.helper.PermissionManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideAppDatabase(@ApplicationContext context: Context): AppDatabase {
        return Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            "cligga_chat_db"
        )
            .fallbackToDestructiveMigration(dropAllTables = true) // For development - recreates DB on schema changes
            .build()
    }

    @Provides
    fun provideMessageDao(db: AppDatabase) = db.messageDao()

    @Provides
    @Singleton
    fun provideCryptoService(): CryptoService = CryptoService()

    @Provides
    @Singleton
    fun provideBluetoothController(@ApplicationContext context: Context): BluetoothController {
        return BluetoothControllerImpl(context)
    }

    @Provides
    @Singleton
    fun provideAuthManager(@ApplicationContext context: Context): AuthManager {
        return AuthManager(context)
    }


    @Provides
    @Singleton
    fun provideBluetoothChatManager(
        @ApplicationContext context: Context,
        crypto: CryptoService,
        db: AppDatabase
    ): BluetoothChatManager {
        return BluetoothChatManager(
            context = context,
            crypto = crypto,
            messageDao = db.messageDao(),
            trustedDeviceDao = db.trustedDeviceDao()
        )
    }

    @Provides
    @Singleton
    fun provideWifiController(
        @ApplicationContext context: Context,
        permissionManager: PermissionManager
    ): WifiController {
        return WifiControllerImpl(context, permissionManager)
    }

    @Provides
    @Singleton
    fun provideWifiChatManager(
        crypto: CryptoService,
        db: AppDatabase
    ): WifiChatManager {
        return WifiChatManager(
            crypto = crypto,
            messageDao = db.messageDao(),
            trustedDeviceDao = db.trustedDeviceDao()
        )
    }

    @Provides
    @Singleton
    fun provideChatRepository(
        messageDao: com.cligga.cliggachat.data.local.MessageDao,
        bluetoothController: BluetoothController,
        bluetoothChatManager: BluetoothChatManager,
        wifiController: WifiController,
        wifiChatManager: WifiChatManager
    ): ChatRepository {
        return ChatRepositoryImpl(
            messageDao = messageDao,
            bluetoothController = bluetoothController,
            bluetoothChatManager = bluetoothChatManager,
            wifiController = wifiController,
            wifiChatManager = wifiChatManager
        )

    }

    @Provides
    @Singleton
    fun providePermissionManager(@ApplicationContext context: Context): PermissionManager {
        return PermissionManager(context)
    }
}
