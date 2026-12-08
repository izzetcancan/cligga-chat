package com.cligga.cliggachat.ui.home

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.cligga.cliggachat.ui.debug.DebugLogScreen
import com.cligga.cliggachat.ui.theme.CliggaChatTheme
import dagger.hilt.android.AndroidEntryPoint
import androidx.activity.compose.rememberLauncherForActivityResult
import com.cligga.cliggachat.common.helper.PermissionManager
import timber.log.Timber
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var permissionManager: PermissionManager
    
    // Use viewModels delegate for proper lifecycle management
    private val homeViewModel: HomeViewModel by viewModels()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            // We don't hard-block UI; discovery/connect will just no-op if missing.
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!permissionManager.hasAllPermissions()) {
            permissionLauncher.launch(permissionManager.allP2PPermissions())
        }

        setContent {
            CliggaChatTheme {
                MainTabs()
            }
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        // Only disconnect when Activity is actually finishing (not config change)
        if (isFinishing) {
            Timber.i("MainActivity finishing, disconnecting...")
            homeViewModel.disconnect()
        }
    }
}

@Composable
private fun MainTabs() {
    val tabState = remember { mutableIntStateOf(0) }
    val titles = listOf("Devices", "Chat", "Debug")

    // Launcher for the Discoverability Intent
    val discoverabilityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = {
            // Optionally handle the result here (e.g., check if the user granted visibility)
        }
    )

    // Function to request device discoverability
    val requestDiscoverability: () -> Unit = {
        val discoverableIntent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            // Set visibility duration to 5 minutes (300 seconds)
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
        }
        discoverabilityLauncher.launch(discoverableIntent)
    }

    Scaffold(
        topBar = {
            PrimaryTabRow(selectedTabIndex = tabState.intValue) {
                titles.forEachIndexed { i, title ->
                    Tab(
                        selected = tabState.intValue == i,
                        onClick = { tabState.intValue = i },
                        text = { Text(title) }
                    )
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier.padding(paddingValues)
        ) {
            when (tabState.intValue) {
                0 -> DeviceScreen(onRequestDiscoverability = requestDiscoverability)
                1 -> ChatScreen()
                2 -> DebugLogScreen()
            }
        }
    }
}