package com.example.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.DeveloperBoard
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.screens.CallsScreen
import com.example.ui.screens.ConnectionScreen
import com.example.ui.screens.Esp32SetupScreen
import com.example.ui.screens.SettingsScreen

const val ROUTE_CONNECTION = "connection"
const val ROUTE_CALLS = "calls"
const val ROUTE_ESP32 = "esp32"
const val ROUTE_SETTINGS = "settings"

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val DESTINATIONS = listOf(
    NavDestination(ROUTE_CONNECTION, R.string.nav_connection, Icons.Filled.Bluetooth, Icons.Outlined.Bluetooth),
    NavDestination(ROUTE_CALLS, R.string.nav_calls, Icons.Filled.Call, Icons.Outlined.Call),
    NavDestination(ROUTE_ESP32, R.string.nav_esp32, Icons.Filled.DeveloperBoard, Icons.Outlined.DeveloperBoard),
    NavDestination(ROUTE_SETTINGS, R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KlicLinkApp(
    viewModel: MainViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_CONNECTION
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsChanged()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onPermissionsChanged()
                viewModel.refreshBluetoothState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.syncMessage) {
        val msg = state.syncMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSyncMessage()
        }
    }

    LaunchedEffect(state.remoteStatusMessage) {
        val msg = state.remoteStatusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearRemoteStatusMessage()
        }
    }

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 840.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        val titleText = when (currentRoute) {
                            ROUTE_CALLS -> stringResource(R.string.nav_calls)
                            ROUTE_ESP32 -> stringResource(R.string.nav_esp32)
                            ROUTE_SETTINGS -> stringResource(R.string.nav_settings)
                            else -> stringResource(R.string.app_name)
                        }
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar {
                        DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        DESTINATIONS.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val label = stringResource(dest.labelRes)
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = label
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_${dest.route}")
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_CONNECTION,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_CONNECTION) {
                        ConnectionScreen(
                            state = state,
                            onRequestPermissions = {
                                permissionLauncher.launch(viewModel.requiredPermissionsList())
                            },
                            onStartScan = viewModel::startScan,
                            onStopScan = viewModel::stopScan,
                            onConnect = viewModel::connectToDevice,
                            onDisconnect = viewModel::disconnect,
                            onSyncNow = viewModel::syncNow,
                            onSendTestPacket = viewModel::sendTestPacket,
                            onSyncClock = viewModel::syncClock,
                            onBluetoothEnableReturn = viewModel::refreshBluetoothState
                        )
                    }
                    composable(ROUTE_CALLS) {
                        CallsScreen(
                            state = state,
                            onRefreshCalls = viewModel::refreshCalls,
                            onSyncAll = viewModel::syncNow,
                            onSendSingleCall = viewModel::sendSingleCall,
                            onRequestPermissions = {
                                permissionLauncher.launch(viewModel.requiredPermissionsList())
                            }
                        )
                    }
                    composable(ROUTE_ESP32) {
                        Esp32SetupScreen(
                            state = state,
                            onSaveManualIp = viewModel::setManualEspIp,
                            onScanWifi = viewModel::scanEspWifi,
                            onSaveWifi = viewModel::saveEspWifi,
                            onSaveResetConfig = viewModel::saveEspResetConfig,
                            onFactoryReset = viewModel::triggerEspFactoryReset,
                            onRefreshViaHttp = viewModel::refreshEspSettingsViaHttp
                        )
                    }
                    composable(ROUTE_SETTINGS) {
                        SettingsScreen(
                            state = state,
                            onSetAutoSync = viewModel::setAutoSync,
                            onSetAutoReconnect = viewModel::setAutoReconnect,
                            onSetBackgroundService = viewModel::setBackgroundService,
                            onSetDirectionFilters = viewModel::setDirectionFilters,
                            onSyncClock = viewModel::syncClock,
                            onScanWifi = viewModel::scanEspWifi,
                            onSaveWifi = viewModel::saveEspWifi,
                            onSaveResetConfig = viewModel::saveEspResetConfig,
                            onFactoryReset = viewModel::triggerEspFactoryReset,
                            onRequestPermissions = {
                                permissionLauncher.launch(viewModel.requiredPermissionsList())
                            }
                        )
                    }
                }
            }
        }
    }
}
