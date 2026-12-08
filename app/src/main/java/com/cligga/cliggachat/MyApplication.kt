package com.cligga.cliggachat

import android.app.Application
import com.cligga.cliggachat.data.debug.InAppLoggingTree
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

/**
 * Application class for Hilt dependency injection.
 */
@HiltAndroidApp
class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()

        // Plant Timber tree that captures logs and displays in-app
        Timber.plant(InAppLoggingTree())

    }
}